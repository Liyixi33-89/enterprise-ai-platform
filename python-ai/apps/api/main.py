"""FastAPI 应用：路由、鉴权、SSE、错误映射。

本文件只做传输层编排；业务逻辑位于 ai_platform.modules。
"""

from __future__ import annotations

import json
import uuid
from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from typing import Annotated, Any

from fastapi import Depends, FastAPI, Query, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse, StreamingResponse

from ai_platform.core.config import Settings, get_settings
from ai_platform.core.errors import PlatformError
from ai_platform.core.execution import CommandEnvelope
from ai_platform.core.identity import TrustedPrincipal
from ai_platform.core.service_identity import ServiceIdentity
from ai_platform.infrastructure.db.evaluation_repository import (
    build_evaluation_result_store,
)
from ai_platform.infrastructure.db.execution_repository import build_execution_repository
from ai_platform.infrastructure.db.memory_repository import build_memory_store
from ai_platform.infrastructure.db.reconciliation_repository import build_reconciliation_reader
from ai_platform.infrastructure.db.session import create_db_engine, init_schema
from ai_platform.infrastructure.db.tool_execution_repository import build_tool_execution_ledger
from ai_platform.modules.agent.runtime import AgentPolicy, AgentRuntime
from ai_platform.modules.execution.events import ExecutionEventStream, to_sse_frame
from ai_platform.modules.execution.service import ExecutionCommandService
from ai_platform.modules.governance.service import GovernanceService, redact
from ai_platform.modules.memory.store import ShortTermMemory
from ai_platform.modules.model.gateway import ModelGateway
from ai_platform.modules.model.provider_test import ProviderTestService
from ai_platform.modules.prompt.registry import PromptRegistry
from ai_platform.modules.prompt.service import PromptRenderService
from ai_platform.modules.rag.engine import (
    ChunkStrategy,
    Document,
    Embedder,
    InMemoryVectorStore,
    RagEngine,
)
from ai_platform.modules.rag.memory_repository import InMemoryRetrievalRepository
from ai_platform.modules.rag.pipeline import RetrievalCandidate, RetrievalPipeline
from ai_platform.modules.rag.retrieval_service import RetrievalRequest, RetrievalService
from ai_platform.modules.reconciliation.service import ReconciliationService
from ai_platform.modules.tool.approval import ApprovalTicket
from ai_platform.modules.tool.execution import ToolExecutionGateway
from ai_platform.modules.tool.registry import build_default_registry
from ai_platform.modules.workflow.engine import WorkflowEngine
from apps.api import schemas
from apps.api.dependencies import (
    get_agent_runtime,
    get_app_settings,
    get_definition_validator,
    get_evaluation_results,
    get_execution_commands,
    get_execution_events,
    get_gateway,
    get_governance,
    get_memory,
    get_principal,
    get_prompt_render,
    get_prompts,
    get_provider_test,
    get_rag,
    get_reconciliation,
    get_retrieval_service,
    get_service_identity,
    get_tools,
    get_workflow_engine,
)


@asynccontextmanager
async def lifespan(app: FastAPI) -> AsyncIterator[None]:
    settings = get_settings()
    app.state.settings = settings

    engine = create_db_engine(settings)
    init_schema(engine, settings)
    app.state.db_engine = engine
    app.state.reconciliation = ReconciliationService(build_reconciliation_reader(engine))
    execution_repo = build_execution_repository(engine)
    app.state.execution_commands = ExecutionCommandService(execution_repo)
    app.state.execution_events = ExecutionEventStream(execution_repo)

    app.state.governance = GovernanceService()
    # Memory 持久化（M6.2；PRD-09）：按 (tenant,user) 隔离 + 真实删除（memory_record 表）
    app.state.memory = build_memory_store(engine)
    app.state.gateway = ModelGateway(
        settings,
        on_usage=_build_usage_recorder(engine),
    )
    app.state.provider_test = ProviderTestService(app.state.gateway)
    app.state.tools = build_default_registry()
    app.state.prompts = PromptRegistry()
    app.state.prompt_render = PromptRenderService(app.state.gateway)
    app.state.short_memory = ShortTermMemory()
    app.state.rag = RagEngine(
        InMemoryVectorStore(),
        Embedder(dimensions=settings.rag_embedding_dimensions),
        min_score=settings.rag_min_score,
    )
    app.state.retrieval_service = RetrievalService(
        InMemoryRetrievalRepository(),
        RetrievalPipeline(
            top_k=settings.rag_top_k_default,
            min_score=settings.rag_min_score,
        ),
    )

    def _definition_validator(body: dict[str, Any]) -> dict[str, Any]:
        from ai_platform.modules.workflow.validation_service import validate_definition

        raw_manifest = body.get("manifest")
        manifest: dict[str, Any] = raw_manifest if isinstance(raw_manifest, dict) else {}
        return validate_definition(
            manifest=manifest,
            schema_version=str(body.get("schemaVersion") or "1.0"),
            declared_hash=str(body.get("hash") or ""),
            resource_type=str(body.get("resourceType") or "WORKFLOW"),
        )

    app.state.definition_validator = _definition_validator
    # 评测结果仓储（M7.1；CONTRACT-014：Python 执行域产出 evaluation_result，幂等）
    app.state.evaluation_results = build_evaluation_result_store(engine)
    app.state.agent_runtime = AgentRuntime(
        app.state.gateway,
        app.state.tools,
        AgentPolicy(
            max_iterations=settings.agent_max_iterations,
            max_tool_calls=settings.agent_max_tool_calls,
            max_duration_seconds=settings.agent_max_duration_seconds,
        ),
        tool_executor=ToolExecutionGateway(
            app.state.tools,
            build_tool_execution_ledger(engine),
        ),
    )
    app.state.workflow_engine = _build_workflow_engine(app)
    try:
        yield
    finally:
        engine.dispose()


def _build_usage_recorder(engine: Any) -> Any:
    """构造 Raw Usage 落库回调（M7.1；CONTRACT-009：逐 attempt 记录，不按 run 汇总）。

    每次模型调用产出一条 ``engine_usage_event``（``(tenant, call_id, attempt_no)`` 唯一）。
    ⚠️ 无法落库时不吞异常（usage 是计费事实来源，静默丢失会导致账实不符）。
    """
    from ai_platform.infrastructure.db.session import session_factory
    from ai_platform.infrastructure.db.usage_event_repository import (
        SqlAlchemyUsageEventStore,
    )

    store = SqlAlchemyUsageEventStore(session_factory(engine))

    def _record(record: Any) -> None:
        execution_id = record.execution_id
        if execution_id is None:
            # 无 execution 关联（如独立模型测试）不写事实表（避免伪造执行归属）
            return
        store.record(
            tenant_id=int(record.tenant_id),
            execution_id=int(execution_id),
            call_id=str(record.call_id or f"call:{record.model}"),
            attempt_no=int(record.attempt_no or 1),
            model_version_id=0,
            usage_source=str(record.usage_source or "PROVIDER_REPORTED"),
            input_tokens=int(record.input_tokens),
            output_tokens=int(record.output_tokens),
            provider_usage_json={
                "model": record.model,
                "kind": str(record.kind),
                "latencyMs": int(record.latency_ms),
                "cost": float(record.cost),
            },
        )

    return _record


def _to_approval_ticket(dto: schemas.ApprovalTicketIn | None) -> ApprovalTicket | None:
    """把请求 DTO 转成领域 ApprovalTicket（None 透传，由 registry 拒绝）。"""
    if dto is None:
        return None
    return ApprovalTicket(
        approval_id=dto.approval_id,
        tenant_id=dto.tenant_id,
        user_id=dto.user_id,
        tool_version_id=dto.tool_version_id,
        action=dto.action,
        args_hash=dto.args_hash,
        nonce=dto.nonce,
        expiry=dto.expiry,
        signature=dto.signature,
    )


def create_app() -> FastAPI:
    settings = get_settings()
    app = FastAPI(
        title="Enterprise AI Agent / RAG Platform",
        version="0.1.0",
        description="统一模型接入、知识库、RAG、Agent、Workflow、记忆、评估与治理。",
        lifespan=lifespan,
    )

    if settings.cors_allow_origins:
        app.add_middleware(
            CORSMiddleware,
            allow_origins=settings.cors_allow_origins,
            allow_credentials=False,
            allow_methods=["GET", "POST", "DELETE"],
            allow_headers=["Authorization", "X-Identity-Assertion", "Content-Type", "X-Trace-Id"],
        )

    @app.exception_handler(PlatformError)
    async def handle_platform_error(_: Request, exc: PlatformError) -> JSONResponse:
        return JSONResponse(
            status_code=exc.status_code,
            content={
                "error": {
                    "code": exc.detail.code,
                    "message": redact(exc.detail.message),
                    "details": exc.detail.details,
                }
            },
        )

    prefix = settings.api_prefix

    # ------------------------------------------------------------------ ops
    @app.get("/health/live", tags=["ops"])
    async def live() -> dict[str, str]:
        return {"status": "UP"}

    @app.get("/health/ready", tags=["ops"])
    async def ready(
        cfg: Annotated[Settings, Depends(get_app_settings)],
        gateway: Annotated[ModelGateway, Depends(get_gateway)],
    ) -> schemas.HealthOut:
        return schemas.HealthOut(status="UP", models=len(gateway.list_models()))

    # ------------------------------------------------------------------ chat
    @app.post(f"{prefix}/chat", tags=["chat"], response_model=schemas.ChatOut)
    async def chat(
        body: schemas.ChatIn,
        who: Annotated[TrustedPrincipal, Depends(get_principal)],
        runtime: Annotated[AgentRuntime, Depends(get_agent_runtime)],
        governance: Annotated[GovernanceService, Depends(get_governance)],
        prompts: Annotated[PromptRegistry, Depends(get_prompts)],
    ) -> schemas.ChatOut:
        governance.check_and_consume(who.tenant_id)
        governance.audit(who, "chat", f"conversation:{body.conversation_id or 'new'}")
        system_prompt = _default_system_prompt(prompts, who.tenant_id)
        run = await runtime.run(
            who,
            run_id=uuid.uuid4().hex,
            system_prompt=system_prompt,
            user_input=body.message,
            model=body.model,
        )
        return schemas.ChatOut(
            run_id=run.run_id,
            status=run.status.value,
            answer=redact(run.answer) if run.answer else None,
            steps=[
                {
                    "index": s.index,
                    "kind": s.kind.value,
                    "detail": s.detail,
                    "elapsedMs": s.elapsed_ms,
                }
                for s in run.steps
            ],
            error=run.error,
        )

    @app.get(f"{prefix}/chat/stream", tags=["chat"])
    async def chat_stream(
        who: Annotated[TrustedPrincipal, Depends(get_principal)],
        runtime: Annotated[AgentRuntime, Depends(get_agent_runtime)],
        governance: Annotated[GovernanceService, Depends(get_governance)],
        prompts: Annotated[PromptRegistry, Depends(get_prompts)],
        message: Annotated[str, Query(min_length=1, max_length=4000)],
    ) -> StreamingResponse:
        """SSE：先发 message_start，再发 run_status，最后 message_end。

        注意：这里不是 token 级流式（需模型流式能力），
        但事件契约与后续实现一致，前端可先接入。
        """
        run_id = uuid.uuid4().hex

        async def event_source() -> AsyncIterator[str]:
            yield _sse(1, "message_start", {"runId": run_id, "traceId": who.trace_id})
            # 响应头一旦发出就不能再返回 JSON 错误，因此异常必须在流内转为 error 事件。
            try:
                governance.check_and_consume(who.tenant_id)
                run = await runtime.run(
                    who,
                    run_id=run_id,
                    system_prompt=_default_system_prompt(prompts, who.tenant_id),
                    user_input=message,
                )
            except PlatformError as exc:
                yield _sse(
                    2,
                    "error",
                    {"runId": run_id, "code": exc.detail.code,
                     "message": redact(exc.detail.message), "traceId": who.trace_id},
                )
                yield _sse(
                    3,
                    "message_end",
                    {"runId": run_id, "answer": None, "error": exc.detail.code},
                )
                return
            yield _sse(
                2,
                "run_status",
                {
                    "runId": run_id,
                    "status": run.status.value,
                    "traceId": who.trace_id,
                },
            )
            yield _sse(
                3,
                "message_end",
                {"runId": run_id, "answer": redact(run.answer) if run.answer else None,
                 "error": run.error},
            )

        return StreamingResponse(
            event_source(),
            media_type="text/event-stream",
            headers={"Cache-Control": "no-store", "X-Accel-Buffering": "no"},
        )

    # ------------------------------------------------------------------- rag
    @app.post(f"{prefix}/rag/query", tags=["rag"], response_model=schemas.RagQueryOut)
    async def rag_query(
        body: schemas.RagQueryIn,
        who: Annotated[TrustedPrincipal, Depends(get_principal)],
        rag: Annotated[RagEngine, Depends(get_rag)],
    ) -> schemas.RagQueryOut:
        result = await rag.retrieve(who, body.query, top_k=body.top_k)
        return schemas.RagQueryOut(
            query=result.query,
            evidences=[
                schemas.EvidenceOut(
                    evidence_id=e.evidence_id,
                    chunk_id=e.chunk_id,
                    document_id=e.document_id,
                    title=e.title,
                    content=redact(e.content),
                    score=e.score,
                )
                for e in result.evidences
            ],
            context=redact(result.context),
            truncated=result.truncated,
        )

    @app.post(f"{prefix}/rag/documents", tags=["rag"], response_model=schemas.DocumentOut)
    async def rag_ingest(
        body: schemas.DocumentIn,
        who: Annotated[TrustedPrincipal, Depends(get_principal)],
        rag: Annotated[RagEngine, Depends(get_rag)],
    ) -> schemas.DocumentOut:
        strategy = ChunkStrategy(body.strategy)
        count = await rag.ingest(
            Document(
                document_id=body.document_key,
                tenant_id=who.tenant_id,
                title=body.title,
                content=body.content,
                acl_subjects=frozenset(body.acl_subjects),
            ),
            strategy=strategy,
        )
        return schemas.DocumentOut(document_key=body.document_key, chunks=count)

    @app.delete(f"{prefix}/rag/documents/{{document_key}}", tags=["rag"])
    async def rag_delete(
        document_key: str,
        who: Annotated[TrustedPrincipal, Depends(get_principal)],
        rag: Annotated[RagEngine, Depends(get_rag)],
    ) -> dict[str, int]:
        return {"deleted": rag.delete_document(who.tenant_id, document_key)}

    # --------------------------------------------------------------- prompts
    @app.post(f"{prefix}/prompts", tags=["prompt"], status_code=201)
    async def create_prompt(
        body: schemas.PromptCreateIn,
        who: Annotated[TrustedPrincipal, Depends(get_principal)],
        prompts: Annotated[PromptRegistry, Depends(get_prompts)],
    ) -> dict[str, str]:
        prompts.create(who.tenant_id, body.prompt_key, body.name)
        return {"promptKey": body.prompt_key}

    @app.post(f"{prefix}/prompts/{{prompt_key}}/versions", tags=["prompt"], status_code=201)
    async def add_prompt_version(
        prompt_key: str,
        body: schemas.PromptVersionIn,
        who: Annotated[TrustedPrincipal, Depends(get_principal)],
        prompts: Annotated[PromptRegistry, Depends(get_prompts)],
    ) -> dict[str, Any]:
        version = prompts.add_version(who.tenant_id, prompt_key, body.template)
        return {"version": version.version, "variables": list(version.variables)}

    @app.post(f"{prefix}/prompts/{{prompt_key}}/publish", tags=["prompt"])
    async def publish_prompt(
        prompt_key: str,
        version: Annotated[int, Query(ge=1)],
        who: Annotated[TrustedPrincipal, Depends(get_principal)],
        prompts: Annotated[PromptRegistry, Depends(get_prompts)],
    ) -> dict[str, Any]:
        published = prompts.publish(who.tenant_id, prompt_key, version)
        return {"version": published.version, "status": published.status.value}

    @app.post(f"{prefix}/prompts/{{prompt_key}}/render", tags=["prompt"])
    async def render_prompt(
        prompt_key: str,
        body: schemas.PromptRenderIn,
        who: Annotated[TrustedPrincipal, Depends(get_principal)],
        prompts: Annotated[PromptRegistry, Depends(get_prompts)],
    ) -> schemas.PromptRenderOut:
        rendered = prompts.render_version(who.tenant_id, prompt_key, body.version, body.values)
        return schemas.PromptRenderOut(version=body.version, rendered=rendered)

    # ----------------------------------------------------------------- tools
    @app.get(f"{prefix}/tools", tags=["tool"])
    async def list_tools(
        who: Annotated[TrustedPrincipal, Depends(get_principal)],
        tools: Annotated[Any, Depends(get_tools)],
    ) -> list[dict[str, Any]]:
        return list(tools.catalog())

    @app.post(f"{prefix}/tools/{{tool_name}}/execute", tags=["tool"])
    async def execute_tool(
        tool_name: str,
        body: schemas.ToolExecuteIn,
        who: Annotated[TrustedPrincipal, Depends(get_principal)],
        tools: Annotated[Any, Depends(get_tools)],
        governance: Annotated[GovernanceService, Depends(get_governance)],
    ) -> dict[str, Any]:
        governance.audit(who, "tool.execute", tool_name)
        ticket = _to_approval_ticket(body.approval_ticket)
        result = await tools.execute(tool_name, who, body.arguments, approval_ticket=ticket)
        return {"tool": tool_name, "result": result}

    # -------------------------------------------------------------- workflow
    @app.post(f"{prefix}/workflows/run", tags=["workflow"])
    async def run_workflow(
        body: schemas.WorkflowRunIn,
        who: Annotated[TrustedPrincipal, Depends(get_principal)],
        engine: Annotated[WorkflowEngine, Depends(get_workflow_engine)],
    ) -> dict[str, Any]:
        from ai_platform.modules.workflow.engine import (
            NodeKind,
            WorkflowDefinition,
            WorkflowEdge,
            WorkflowNode,
        )

        definition = WorkflowDefinition(
            nodes=(
                WorkflowNode(node_id="start", kind=NodeKind.START),
                WorkflowNode(node_id="end", kind=NodeKind.END),
            ),
            edges=(WorkflowEdge(source="start", target="end"),),
        )
        instance = await engine.run(who, body.instance_id, definition, body.inputs)
        return {
            "instanceId": instance.instance_id,
            "status": instance.status.value,
            "nodes": [
                {"nodeId": n.node_id, "status": n.status.value, "error": n.error}
                for n in instance.nodes
            ],
        }

    # --------------------------------------------------------------- memory
    @app.post(f"{prefix}/memory", tags=["memory"], status_code=201)
    async def save_memory(
        body: schemas.MemoryIn,
        who: Annotated[TrustedPrincipal, Depends(get_principal)],
        memory: Annotated[Any, Depends(get_memory)],
    ) -> dict[str, str]:
        record = memory.save(who, body.memory_id, body.content)
        return {"memoryId": record.memory_id, "createdAt": record.created_at}

    @app.get(f"{prefix}/memory", tags=["memory"])
    async def list_memory(
        who: Annotated[TrustedPrincipal, Depends(get_principal)],
        memory: Annotated[Any, Depends(get_memory)],
    ) -> list[dict[str, str]]:
        return [
            {"memoryId": r.memory_id, "content": redact(r.content), "createdAt": r.created_at}
            for r in memory.list_for(who)
        ]

    @app.delete(f"{prefix}/memory/{{memory_id}}", tags=["memory"])
    async def delete_memory(
        memory_id: str,
        who: Annotated[TrustedPrincipal, Depends(get_principal)],
        memory: Annotated[Any, Depends(get_memory)],
    ) -> dict[str, bool]:
        return {"deleted": memory.delete(who, memory_id)}

    # ------------------------------------------------------------------ internal（Java 调用）
    @app.post("/internal/v1/definitions/validate", tags=["definition"])
    async def validate_definition(
        body: dict[str, Any],
        identity: Annotated[ServiceIdentity, Depends(get_service_identity)],
        validator: Annotated[Any, Depends(get_definition_validator)],
    ) -> dict[str, Any]:
        """配置定义完整校验（CONTRACT-007 §5.5 / ADR-205；M6.1）。

        - **无副作用**：不调用模型/工具；
        - 返回三态 validationStatus（PASS/FAIL/INDETERMINATE）+ valid + contentHash + 回执；
        - Workflow 走完整图校验（START/END/重复/边引用/无环/孤立/可达/终止/条件/预算/变量支配）。
        """
        del identity
        result: dict[str, Any] = validator(body)
        return result

    @app.post("/internal/v1/evaluations/run", tags=["evaluation"])
    async def run_evaluation(
        body: dict[str, Any],
        identity: Annotated[ServiceIdentity, Depends(get_service_identity)],
        results: Annotated[Any, Depends(get_evaluation_results)],
    ) -> dict[str, Any]:
        """评测执行（CONTRACT-014 §6/§7/§8；M7.1）：样本 → 指标 → evaluation_result（幂等）。

        请求：``evaluationJobId`` / ``executionId`` / ``metricVersion`` / ``samples[]``。
        返回：``results[]``（含 caseId/metric/value）+ ``summary`` 聚合均值。
        """
        from ai_platform.modules.evaluation.service import (
            evaluate_batch,
            summarize,
        )

        job_id = _parse_positive_int(str(body.get("evaluationJobId") or ""), "evaluationJobId")
        execution_id = _parse_positive_int(str(body.get("executionId") or ""), "executionId")
        metric_version = str(body.get("metricVersion") or "1.0")
        samples = body.get("samples")
        if not isinstance(samples, list):
            raise ValueError("samples must be an array")
        computed = evaluate_batch(samples, metric_version=metric_version)
        tenant_id = identity.tenant_id
        out: list[dict[str, Any]] = []
        for item in computed:
            fact, _created = results.record(
                tenant_id=tenant_id,
                execution_id=execution_id,
                platform_job_id=job_id,
                case_id=item.case_id,
                metric=item.metric,
                metric_version=item.metric_version,
                value=item.value,
                output_ref=item.output_ref,
            )
            out.append({
                "caseId": fact.case_id,
                "metric": fact.metric,
                "metricVersion": fact.metric_version,
                "value": fact.value,
            })
        return {
            "evaluationJobId": str(job_id),
            "executionId": str(execution_id),
            "results": out,
            "summary": summarize(computed),
        }

    @app.get("/internal/v1/evaluations/{job_id}/results", tags=["evaluation"])
    async def get_evaluation_results(
        job_id: str,
        identity: Annotated[ServiceIdentity, Depends(get_service_identity)],
        results: Annotated[Any, Depends(get_evaluation_results)],
    ) -> dict[str, Any]:
        """查询评测结果（按 job 幂等读取 + 聚合 summary）。"""
        parsed = _parse_positive_int(job_id, "evaluationJobId")
        facts = results.list_by_job(identity.tenant_id, parsed)
        return {
            "evaluationJobId": job_id,
            "results": [
                {
                    "caseId": f.case_id,
                    "metric": f.metric,
                    "metricVersion": f.metric_version,
                    "value": f.value,
                    "outputRef": f.output_ref,
                }
                for f in facts
            ],
            "summary": results.summarize(identity.tenant_id, parsed),
        }

    @app.post("/internal/v1/executions", tags=["execution"], status_code=202)
    async def create_execution(
        body: dict[str, Any],
        identity: Annotated[ServiceIdentity, Depends(get_service_identity)],
        service: Annotated[Any, Depends(get_execution_commands)],
    ) -> dict[str, Any]:
        """接收 ExecuteRun 命令（幂等：commandId/runId；CONTRACT-008 §3.5/§11.2）。

        ⚠️ 租户来自已验证的服务身份断言（不接受客户端自报 tenantId）。
        接受命令只表示「已受理并创建/复用 execution」，不表示执行成功（事实由事件回报）。
        """
        envelope = _command_envelope(body, identity)
        result = await _run_in_thread(service.handle, envelope)
        return _as_dict(result)

    @app.post("/internal/v1/executions/{run_id}/cancel", tags=["execution"], status_code=202)
    async def cancel_execution(
        run_id: str,
        body: dict[str, Any],
        identity: Annotated[ServiceIdentity, Depends(get_service_identity)],
        service: Annotated[Any, Depends(get_execution_commands)],
    ) -> dict[str, Any]:
        """接收 CancelRun 命令：只记录取消意图，不直接置终态（CONTRACT-008 §7.6）。"""
        payload = body.get("payload") if isinstance(body.get("payload"), dict) else body
        payload = dict(payload or {})
        payload.setdefault("runId", run_id)
        envelope = _command_envelope(body, identity, payload_override=payload)
        result = await _run_in_thread(service.handle, envelope)
        return _as_dict(result)

    @app.post("/internal/v1/executions/{run_id}/resume", tags=["execution"], status_code=202)
    async def resume_execution(
        run_id: str,
        body: dict[str, Any],
        identity: Annotated[ServiceIdentity, Depends(get_service_identity)],
        service: Annotated[Any, Depends(get_execution_commands)],
    ) -> dict[str, Any]:
        """接收 ResumeRun 命令：manifestHash 必须与创建时一致；UNKNOWN 必须先裁决。"""
        payload = body.get("payload") if isinstance(body.get("payload"), dict) else body
        payload = dict(payload or {})
        payload.setdefault("runId", run_id)
        envelope = _command_envelope(body, identity, payload_override=payload)
        result = await _run_in_thread(service.handle, envelope)
        return _as_dict(result)

    @app.get("/internal/v1/executions/{run_id}", tags=["execution"])
    async def get_execution(
        run_id: str,
        identity: Annotated[ServiceIdentity, Depends(get_service_identity)],
        service: Annotated[Any, Depends(get_execution_commands)],
    ) -> dict[str, Any]:
        """查询执行事实（status / lastEventSeq / checkpoint 摘要）。"""
        parsed = _parse_positive_int(run_id, "runId")
        execution, checkpoint = await _run_in_thread(
            service.get_checkpoint, identity.tenant_id, parsed
        )
        if execution is None:
            return {"execution": None}
        return {
            "execution": {
                "executionId": str(execution.execution_id),
                "platformRunId": str(execution.platform_run_id),
                "platformTaskId": (
                    None if execution.platform_task_id is None
                    else str(execution.platform_task_id)
                ),
                "status": execution.execution_status,
                "lastEventSequence": execution.last_event_sequence,
                "fencingToken": execution.fencing_token,
                "manifestHash": execution.manifest_hash,
                "errorCode": execution.error_code,
                "checkpoint": None if checkpoint is None else {
                    "checkpointId": str(checkpoint.checkpoint_id),
                    "sequence": checkpoint.checkpoint_sequence,
                    "state": checkpoint.state_json,
                    "nextAction": checkpoint.next_action,
                },
            }
        }

    @app.post("/internal/v1/prompt-versions/{version_id}/render", tags=["prompt"])
    async def render_prompt_version(
        version_id: str,
        body: dict[str, Any],
        identity: Annotated[ServiceIdentity, Depends(get_service_identity)],
        service: Annotated[Any, Depends(get_prompt_render)],
    ) -> dict[str, Any]:
        """指定 Prompt 版本渲染（CHAT_MESSAGES_JSON；变量 Schema + Token 预算；M3.2）。

        - 模板与变量由 Java 下发（Python 不直接读 ai_prompt 表）；
        - 变量缺失/类型错/未知变量 → 422；超预算 → 422 MODEL_CONTEXT_EXCEEDED；
        - 返回 messages / renderedHash / tokenEstimate / truncation。
        """
        del identity  # 租户维度由 Java 侧完成（服务身份已校验）
        try:
            _ = int(version_id)
        except ValueError as exc:
            raise PlatformError(
                "COMMON_INVALID_ARGUMENT", "versionId 必须为整数", status_code=422
            ) from exc
        template_format = str(body.get("templateFormat") or "")
        template = str(body.get("template") or "")
        variables_raw = body.get("variables")
        variables = variables_raw if isinstance(variables_raw, str) else json.dumps(
            variables_raw if isinstance(variables_raw, dict) else {}
        )
        values = body.get("values") if isinstance(body.get("values"), dict) else {}
        token_budget_raw = body.get("tokenBudget")
        token_budget = int(token_budget_raw) if isinstance(token_budget_raw, (int, float)) else None
        result = service.render(
            template_format=template_format,
            template=template,
            variables=variables,
            values=values,
            token_budget=token_budget,
        )
        return _as_dict(result)

    @app.post("/internal/v1/prompt-versions/{version_id}/test", tags=["prompt"])
    async def test_prompt_version(
        version_id: str,
        body: dict[str, Any],
        identity: Annotated[ServiceIdentity, Depends(get_service_identity)],
        service: Annotated[Any, Depends(get_prompt_render)],
    ) -> dict[str, Any]:
        """渲染 + 可选一次真实模型调用（prompt:test；结果含用量/错误码）。"""
        try:
            _ = int(version_id)
        except ValueError as exc:
            raise PlatformError(
                "COMMON_INVALID_ARGUMENT", "versionId 必须为整数", status_code=422
            ) from exc
        template_format = str(body.get("templateFormat") or "")
        template = str(body.get("template") or "")
        variables_raw = body.get("variables")
        variables = variables_raw if isinstance(variables_raw, str) else json.dumps(
            variables_raw if isinstance(variables_raw, dict) else {}
        )
        values = body.get("values") if isinstance(body.get("values"), dict) else {}
        model_version_raw = body.get("modelVersionId")
        model_version_id: int | None = None
        if isinstance(model_version_raw, (int, str)) and str(model_version_raw).strip():
            try:
                model_version_id = int(str(model_version_raw))
            except ValueError as exc:
                raise PlatformError(
                    "COMMON_INVALID_ARGUMENT", "modelVersionId 必须为整数", status_code=422
                ) from exc
        outcome = await service.render_and_test(
            tenant_id=identity.tenant_id,
            template_format=template_format,
            template=template,
            variables=variables,
            values=values,
            model_version_id=model_version_id,
        )
        return _as_dict(outcome)

    @app.post("/internal/v1/retrievals", tags=["retrieval"], status_code=200)
    async def retrieve(
        body: dict[str, Any],
        identity: Annotated[ServiceIdentity, Depends(get_service_identity)],
        service: Annotated[Any, Depends(get_retrieval_service)],
    ) -> dict[str, Any]:
        """执行检索 Pipeline（CONTRACT-012；M4.2）。

        Java 生成 Mandatory Filter 输入（授权文档/版本集合、代次、epoch）随请求下发；
        Python 只做「按授权过滤 + 检索 + Evidence Map + Context 预算 + 引用校验」。
        独立检索 executionId 为 NULL；空授权集合 → 403；超预算 → 422。
        """
        try:
            request = _to_retrieval_request(body, identity.tenant_id)
        except ValueError as exc:
            raise PlatformError(
                "COMMON_INVALID_ARGUMENT", str(exc), status_code=422
            ) from exc

        candidates = [
            RetrievalCandidate(
                chunk_id=str(item.get("chunkId") or item.get("chunk_id") or ""),
                chunk_uid=str(item.get("chunkUid") or item.get("chunk_uid") or ""),
                document_id=str(item.get("documentId") or item.get("document_id") or ""),
                document_version_id=str(item.get("documentVersionId")
                                        or item.get("document_version_id") or ""),
                knowledge_base_id=str(item.get("knowledgeBaseId")
                                      or request.knowledge_base_id),
                generation_id=str(item.get("generationId") or request.generation_id),
                content=str(item.get("content") or ""),
                content_hash=str(item.get("contentHash") or item.get("content_hash") or ""),
                locator=_dict_of(item.get("locator")),
                title=str(item.get("title") or ""),
                page_number=item.get("pageNumber") if isinstance(item.get("pageNumber"), int)
                else None,
                section_path=item.get("sectionPath") if isinstance(item.get("sectionPath"), str)
                else None,
                embedding=tuple(float(x) for x in (item.get("embedding") or [])),
                acl_subjects=tuple(str(x) for x in (item.get("aclSubjects") or [])),
                metadata=_dict_of(item.get("metadata")),
            )
            for item in (body.get("candidates") or [])
            if isinstance(item, dict)
        ]
        outcome = await service.execute(request, candidates)
        return _retrieval_outcome_view(outcome)

    @app.get("/internal/v1/retrievals/{retrieval_run_id}", tags=["retrieval"])
    async def get_retrieval(
        retrieval_run_id: str,
        identity: Annotated[ServiceIdentity, Depends(get_service_identity)],
        service: Annotated[Any, Depends(get_retrieval_service)],
    ) -> dict[str, Any]:
        """检索记录详情（含 Evidence Map 指针与 timings；DEC-RAG-017/018 不存正文）。"""
        record = service.get(identity.tenant_id, retrieval_run_id)
        data: dict[str, Any] = dict(record.to_dict())
        data["trace"] = {
            "evidenceMap": record.evidence_ids,
            "timings": record.timings,
            "profile": record.profile,
            "filterSummary": record.filter_summary,
        }
        return data

    @app.post("/internal/v1/retrievals/{retrieval_run_id}/verify", tags=["retrieval"])
    async def verify_citations(
        retrieval_run_id: str,
        body: dict[str, Any],
        identity: Annotated[ServiceIdentity, Depends(get_service_identity)],
        service: Annotated[Any, Depends(get_retrieval_service)],
    ) -> dict[str, Any]:
        """引用补充核验（只允许引用本次 Retrieval 的 Evidence Map 中的 Evidence ID）。"""
        record = service.get(identity.tenant_id, retrieval_run_id)
        result = service.verify_citations_from_record(record, body.get("citations") or [])
        return {
            "retrievalRunId": record.retrieval_run_id,
            "results": [item.to_dict() for item in result],
        }

    @app.post("/internal/v1/providers/test", tags=["provider"])
    async def test_provider(
        body: dict[str, Any],
        identity: Annotated[ServiceIdentity, Depends(get_service_identity)],
        service: Annotated[Any, Depends(get_provider_test)],
    ) -> dict[str, Any]:
        """Provider 连接测试（CONTRACT-013 §17.2；M3.1）。

        - 只接受已配置的 modelVersionId；**不接受任意 BaseURL**（baseUrl 只来自 Java 配置）；
        - 真实调用一次最小 chat（max_tokens=1），错误脱敏为 errorCode；
        - 租户取自服务身份断言（不接受客户端自报）。
        """
        raw_version = body.get("modelVersionId")
        try:
            model_version_id = int(str(raw_version))
        except (TypeError, ValueError) as exc:
            raise PlatformError(
                "COMMON_INVALID_ARGUMENT", "modelVersionId 必须为正整数", status_code=422
            ) from exc
        if body.get("baseUrl") is not None:
            raise PlatformError(
                "COMMON_INVALID_ARGUMENT", "baseUrl 不接受调用方自报（只能来自 Java 配置）",
                status_code=422,
            )
        result = await service.test(
            tenant_id=identity.tenant_id,
            model_version_id=model_version_id,
            prompt=body.get("prompt") if isinstance(body.get("prompt"), str) else None,
        )
        return _as_dict(result)

    @app.get("/internal/v1/executions/{run_id}/events", tags=["execution"])
    async def execution_events(
        run_id: str,
        request: Request,
        identity: Annotated[ServiceIdentity, Depends(get_service_identity)],
        events: Annotated[Any, Depends(get_execution_events)],
        replayOnly: Annotated[bool, Query()] = False,
    ) -> Any:
        """持久事件续传（SSE）：Last-Event-ID 游标（CONTRACT-008 §16；API契约 §2）。

        - 断线不取消（只读）；重放至少一次，客户端按 runId+eventSeq 去重；
        - 非法/未来游标 → 422；过期游标（超出保留窗口）→ 410。
        """
        parsed = _parse_positive_int(run_id, "runId")
        last_event_id = request.headers.get("Last-Event-ID")

        def _load() -> tuple[Any, list[Any], list[str]]:
            execution, event_records, _more = events.resolve(
                identity.tenant_id, parsed, last_event_id
            )
            if execution is None:
                return None, [], []
            frames = [to_sse_frame(e) for e in event_records]
            ids = [str(e.event_sequence) for e in event_records]
            return execution, [(e, f) for e, f in zip(event_records, frames, strict=False)], ids

        execution, records_frames, ids = await _run_in_thread(_load)
        if execution is None:
            return JSONResponse(
                status_code=404,
                content={"error": {"code": "COMMON_RESOURCE_NOT_FOUND",
                                   "message": "执行不存在"}},
            )
        if replayOnly:
            return {
                "events": [_event_json(e) for e, _ in records_frames],
                "ids": ids,
                "lastEventSequence": execution.last_event_sequence,
            }
        frames = [f for _, f in records_frames]

        def _poll(cursor: int) -> tuple[Any, list[str], list[str]]:
            latest = events.latest_execution(identity.tenant_id, parsed)
            if latest is None:
                return None, [], []
            fresh = events.incremental(identity.tenant_id, parsed, cursor)
            return latest, [to_sse_frame(e) for e in fresh], [str(e.event_sequence) for e in fresh]

        async def event_source() -> AsyncIterator[str]:
            for frame in frames:
                yield frame
            # 轮询增量（终态且无新事件时结束；断开连接由生成器取消处理，不改变执行状态）
            cursor = execution.last_event_sequence
            import asyncio
            import time

            idle_started = time.monotonic()
            while time.monotonic() - idle_started < 30.0:
                latest, fresh_frames, fresh_ids = await _run_in_thread(_poll, cursor)
                if latest is None:
                    return
                if fresh_frames:
                    for frame in fresh_frames:
                        yield frame
                    cursor = int(fresh_ids[-1])
                    idle_started = time.monotonic()
                    continue
                if latest.execution_status in ("SUCCESS", "FAILED", "CANCELED", "TIMED_OUT"):
                    return
                await asyncio.sleep(0.2)

        return StreamingResponse(
            event_source(),
            media_type="text/event-stream",
            headers={"Cache-Control": "no-store", "X-Accel-Buffering": "no"},
        )

    @app.get("/internal/v1/reconciliation", tags=["reconciliation"])
    async def reconcile(
        identity: Annotated[ServiceIdentity, Depends(get_service_identity)],
        service: Annotated[Any, Depends(get_reconciliation)],
        runId: Annotated[str | None, Query()] = None,
        cursor: Annotated[str | None, Query()] = None,
        type: Annotated[str | None, Query()] = None,
        limit: Annotated[int, Query(ge=1, le=200)] = 100,
    ) -> dict[str, Any]:
        """跨服务对账事实（只读）：执行快照 + 事件序列（CONTRACT-008 §18）。

        ⚠️ 租户来自已验证的服务身份断言，不接受客户端自报 tenantId。
        """
        del type  # 保留契约参数（type 过滤在首期由调用方按事件类型自行筛选）
        run_id_value = _parse_positive_int(runId, "runId") if runId else None
        cursor_value = _parse_positive_int(cursor, "cursor") if cursor else None
        snapshot = service.snapshot(
            identity.tenant_id,
            run_id=run_id_value,
            cursor=cursor_value,
            limit=limit,
        )
        execution = snapshot.execution
        return {
            "execution": None if execution is None else {
                "executionId": str(execution.executionId),
                "platformRunId": str(execution.platformRunId),
                "platformTaskId": (
                    None if execution.platformTaskId is None
                    else str(execution.platformTaskId)
                ),
                "status": execution.status,
                "lastEventSequence": execution.lastEventSequence,
                "manifestHash": execution.manifestHash,
                "errorCode": execution.errorCode,
                "startedAt": execution.startedAt,
                "finishedAt": execution.finishedAt,
                "updatedAt": execution.updatedAt,
            },
            "events": [
                {
                    "eventId": str(e.eventId),
                    "executionId": str(e.executionId),
                    "eventSeq": e.eventSeq,
                    "eventType": e.eventType,
                    "schemaVersion": e.schemaVersion,
                    "payload": e.payload,
                    "occurredAt": e.occurredAt,
                }
                for e in snapshot.events
            ],
            "nextCursor": snapshot.nextCursor,
        }

    return app


def _event_json(event: Any) -> dict[str, Any]:
    """事件记录 → 响应 JSON（eventId/eventSeq/eventType/schemaVersion/payload/occurredAt）。"""
    return {
        "eventId": str(event.event_id),
        "executionId": str(event.execution_id),
        "eventSeq": event.event_sequence,
        "eventType": event.event_type,
        "schemaVersion": event.schema_version,
        "payload": event.payload,
        "occurredAt": event.occurred_at.isoformat() if event.occurred_at else None,
    }


def _command_envelope(
    body: dict[str, Any],
    identity: ServiceIdentity,
    *,
    payload_override: dict[str, Any] | None = None,
) -> CommandEnvelope:
    """把 HTTP 请求体转成命令信封（commandId 幂等键；tenant 取自已验证服务身份）。"""
    inner = body.get("payload") if isinstance(body.get("payload"), dict) else None
    source = payload_override if payload_override is not None else (inner or body)
    payload: dict[str, Any] = dict(source)
    # EventEnvelope 字段（event-envelope.schema.json）
    envelope_payload = {
        "schemaVersion": body.get("schemaVersion", "1.0"),
        "eventId": body.get("eventId"),
        "commandId": body.get("commandId") or body.get("eventId"),
        "producer": body.get("producer", "java-platform"),
        "type": body.get("type", "ExecuteRun"),
        "tenantId": str(identity.tenant_id),
        "runId": body.get("runId"),
        "aggregateType": body.get("aggregateType"),
        "aggregateId": body.get("aggregateId"),
        "aggregateVersion": body.get("aggregateVersion", 0),
        "manifestHash": body.get("manifestHash"),
        "occurredAt": body.get("occurredAt"),
        "payloadHash": body.get("payloadHash"),
        "payload": payload,
    }
    command_id = str(envelope_payload["commandId"] or "")
    command_type = str(envelope_payload["type"])
    run_raw = (
        envelope_payload["runId"]
        if envelope_payload["runId"] is not None
        else payload.get("runId")
    )
    run_id = int(run_raw) if run_raw is not None and str(run_raw).strip().isdigit() else None
    return CommandEnvelope(
        command_id=command_id,
        type=command_type,
        tenant_id=identity.tenant_id,
        run_id=run_id,
        payload=envelope_payload,
    )


async def _run_in_thread(fn: Any, *args: Any) -> Any:
    """同步数据库操作放到线程池，避免阻塞事件循环。"""
    import anyio

    return await anyio.to_thread.run_sync(fn, *args)


def _as_dict(result: Any) -> dict[str, Any]:
    """把命令结果对象转成响应字典（显式类型，避免 Any 直接返回）。"""
    data: dict[str, Any] = result.to_dict()
    return data


def _dict_of(raw: Any) -> dict[str, Any]:
    """把 Any 收窄为 dict（非 dict 返回空 dict）。"""
    return raw if isinstance(raw, dict) else {}


def _to_retrieval_request(body: dict[str, Any], tenant_id: int) -> RetrievalRequest:
    """把内部 API 请求体转成 RetrievalRequest（字段缺失 → ValueError → 422）。"""

    def _int(raw: Any, field: str) -> int:
        try:
            return int(str(raw))
        except (TypeError, ValueError) as exc:
            raise ValueError(f"{field} must be an integer") from exc

    def _list(raw: Any, field: str) -> list[str]:
        if raw is None:
            raise ValueError(f"{field} is required")
        if not isinstance(raw, list):
            raise ValueError(f"{field} must be a list")
        return [str(item) for item in raw]

    user_id = _int(body.get("userId"), "userId")
    knowledge_base_id = _int(body.get("knowledgeBaseId"), "knowledgeBaseId")
    generation_id = body.get("generationId")
    if not isinstance(generation_id, str) or not generation_id.strip():
        raise ValueError("generationId is required")
    roles = body.get("roles")
    if roles is None:
        roles = ("USER",)
    if not isinstance(roles, list):
        raise ValueError("roles must be a list")
    acl_subjects = body.get("aclSubjects")
    execution_id_raw = body.get("executionId")
    top_k_raw = body.get("topK")
    return RetrievalRequest(
        tenant_id=tenant_id,
        user_id=user_id,
        roles=tuple(str(r) for r in roles),
        knowledge_base_id=knowledge_base_id,
        generation_id=generation_id.strip(),
        query=str(body.get("query") or ""),
        authorized_document_ids=_list(body.get("authorizedDocumentIds"),
                                      "authorizedDocumentIds"),
        authorized_document_version_ids=_list(body.get("authorizedDocumentVersionIds"),
                                              "authorizedDocumentVersionIds"),
        authorization_epoch=_int(body.get("authorizationEpoch") or 0, "authorizationEpoch"),
        acl_subjects=tuple(str(x) for x in acl_subjects) if isinstance(acl_subjects, list) else (),
        metadata_filter=body.get("metadataFilter")
        if isinstance(body.get("metadataFilter"), dict) else None,
        top_k=_int(top_k_raw, "topK") if top_k_raw is not None else None,
        execution_id=_int(execution_id_raw, "executionId")
        if execution_id_raw is not None else None,
        mode=str(body.get("mode") or "execute"),
        extra={"traceId": str(body.get("traceId") or "retrieval")},
    )


def _retrieval_outcome_view(outcome: Any) -> dict[str, Any]:
    """检索结果视图（证据 + Context + 指针，不含内部实现细节）。"""
    data: dict[str, Any] = {
        "retrievalRunId": outcome.retrieval_run_id,
        "generationId": outcome.generation_id,
        "status": outcome.status,
        "authorizationEpoch": outcome.authorization_epoch,
        "evidences": [
            {
                "evidenceId": e.evidence_id,
                "chunkId": e.chunk_id,
                "documentId": e.document_id,
                "documentVersionId": e.document_version_id,
                "title": e.title,
                "content": e.content,
                "contentHash": e.content_hash,
                "locator": e.locator,
                "score": e.score,
            }
            for e in outcome.evidences
        ],
        "context": outcome.context.to_dict(),
        "evidenceMap": list(outcome.evidence_map),
        "filterSummary": outcome.filter_summary,
        "profile": outcome.profile,
        "timings": outcome.timings,
        "queryHash": outcome.query_hash,
    }
    return data


def _parse_positive_int(raw: str, field: str) -> int:
    try:
        value = int(raw)
    except ValueError as exc:
        raise PlatformError(
            "COMMON_INVALID_ARGUMENT", f"{field} 必须是正整数", status_code=400
        ) from exc
    if value <= 0:
        raise PlatformError("COMMON_INVALID_ARGUMENT", f"{field} 必须是正整数", status_code=400)
    return value


def _build_workflow_engine(app: Any = None) -> WorkflowEngine:
    """注册 P0 六型节点执行器（M6.1；START/END/LLM/RAG/TOOL/CONDITION）。

    依赖未装配时明确失败（AGENT_WORKFLOW_NODE_UNSUPPORTED），不静默返回空结果。
    """
    from ai_platform.modules.workflow.nodes import NodeExecutionContext, build_node_executors

    gateway = getattr(app.state, "gateway", None) if app is not None else None
    tool_executor = None
    if app is not None and getattr(app.state, "agent_runtime", None) is not None:
        tool_executor = getattr(app.state.agent_runtime, "_tool_executor", None)
    rag_engine = getattr(app.state, "rag", None) if app is not None else None

    async def _rag_retriever(
        principal: TrustedPrincipal, query: str, top_k: int
    ) -> Any:
        if rag_engine is None:
            raise PlatformError("AGENT_WORKFLOW_NODE_UNSUPPORTED",
                                "RAG 节点执行器未装配检索器", status_code=500)
        return await rag_engine.retrieve(principal, query, top_k=top_k)

    executors = build_node_executors(NodeExecutionContext(
        gateway=gateway,
        tool_executor=tool_executor,
        rag_retriever=_rag_retriever if rag_engine is not None else None,
    ))
    return WorkflowEngine(executors)


def _default_system_prompt(prompts: PromptRegistry, tenant_id: int) -> str:
    return (
        "你是企业 AI 助手。回答必须基于检索到的证据，"
        "不得编造文档内容；没有证据时明确说明信息不足。"
    )


def _sse(seq: int, event: str, payload: dict[str, Any]) -> str:
    import json

    body = json.dumps({"eventType": event, **payload}, ensure_ascii=False)
    return f"id: {seq}\nevent: {event}\ndata: {body}\n\n"


app = create_app()