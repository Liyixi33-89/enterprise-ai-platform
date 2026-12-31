"""评测执行服务与 evaluation_result 仓储单测（M7.1；CONTRACT-014 §6/§7/§8）。"""

from __future__ import annotations

from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from sqlalchemy.engine import Engine

from ai_platform.core.config import Settings
from ai_platform.core.errors import ValidationError
from ai_platform.infrastructure.db.evaluation_repository import (
    SqlAlchemyEvaluationResultStore,
)
from ai_platform.infrastructure.db.execution_repository import SqlAlchemyExecutionRepository
from ai_platform.infrastructure.db.session import create_db_engine, init_schema, session_factory
from ai_platform.modules.evaluation.service import (
    CaseSample,
    evaluate_batch,
    evaluate_case,
    summarize,
)
from ai_platform.modules.execution.service import ExecutionCommandService
from ai_platform.modules.execution.worker import to_command_envelope

TENANT = 10001
MANIFEST = "a" * 64


@pytest.fixture()
def engine() -> Engine:
    settings = Settings(environment="test", database_url="sqlite+pysqlite:///:memory:",
                        _env_file=None)  # type: ignore[call-arg]
    eng = create_db_engine(settings)
    init_schema(eng, settings)
    yield eng
    eng.dispose()


def _seed_execution(engine: Engine) -> int:
    svc = ExecutionCommandService(SqlAlchemyExecutionRepository(session_factory(engine)))
    env = {
        "schemaVersion": "1.0",
        "eventId": "bbbbbbbb-bbbb-bbbb-bbbb-000000000001",
        "commandId": "bbbbbbbb-bbbb-bbbb-bbbb-000000000001",
        "type": "ExecuteRun",
        "tenantId": str(TENANT),
        "runId": "41001",
        "manifestHash": MANIFEST,
        "payload": {
            "commandId": "bbbbbbbb-bbbb-bbbb-bbbb-000000000001",
            "runId": "41001",
            "taskId": "30001",
            "manifestId": "40001",
            "manifestHash": MANIFEST,
            "deadlineAt": (datetime.now(UTC) + timedelta(hours=1)).isoformat(),
            "schemaVersion": "1.0",
            "workflowVersionId": "6001",
        },
    }
    svc.handle(to_command_envelope(env))
    repo = SqlAlchemyExecutionRepository(session_factory(engine))
    execution = repo.find_execution_by_run(TENANT, 41001)
    assert execution is not None
    return execution.execution_id


# ------------------------------------------------------------ 指标计算


def test_retrieval_case_metrics() -> None:
    sample = CaseSample.from_dict({
        "caseId": "case-1",
        "sampleType": "RAG_RETRIEVAL",
        "input": {"query": "向量数据库"},
        "expected": {"relevantChunkIds": ["c1", "c2"]},
        "observed": {"retrievedChunkIds": ["c1", "c3", "c2"]},
    })
    results = evaluate_case(sample)
    by_metric = {r.metric: r.value for r in results}
    assert by_metric["recall"] == 1.0
    assert by_metric["precision"] == pytest.approx(2 / 3)
    assert by_metric["mrr"] == 1.0


def test_agent_case_metrics() -> None:
    sample = CaseSample.from_dict({
        "caseId": "case-2",
        "sampleType": "AGENT_TASK",
        "input": {"task": "查订单"},
        "observed": {"succeeded": True, "iterations": 3, "toolCalls": 2},
    })
    by_metric = {r.metric: r.value for r in evaluate_case(sample)}
    assert by_metric["success_rate"] == 1.0
    assert by_metric["average_iterations"] == 3.0


def test_citation_accuracy_computed_when_cited() -> None:
    sample = CaseSample.from_dict({
        "caseId": "case-3",
        "sampleType": "RAG_QA",
        "input": {"question": "q"},
        "expected": {"evidenceRefs": ["e1", "e2"]},
        "observed": {"evidenceIds": ["e1", "e2"], "citedIds": ["e1", "e9"]},
    })
    by_metric = {r.metric: r.value for r in evaluate_case(sample)}
    assert by_metric["citation_accuracy"] == 0.5


def test_unknown_sample_type_rejected() -> None:
    sample = CaseSample.from_dict({
        "caseId": "case-4", "sampleType": "MAGIC_TASK", "input": {}, "expected": {},
        "observed": {},
    })
    with pytest.raises(ValidationError) as exc:
        evaluate_case(sample)
    assert exc.value.detail.code == "EVAL_SAMPLE_INVALID"


def test_missing_case_id_rejected() -> None:
    with pytest.raises(ValidationError):
        CaseSample.from_dict({"sampleType": "RAG_RETRIEVAL"})


def test_batch_and_summarize() -> None:
    results = evaluate_batch([
        {"caseId": "c1", "sampleType": "AGENT_TASK", "observed": {"succeeded": True}},
        {"caseId": "c2", "sampleType": "AGENT_TASK", "observed": {"succeeded": False}},
    ])
    summary = summarize(results)
    assert summary["success_rate"] == 0.5
    assert summary["average_iterations"] == 0.0


# -------------------------------------------------- evaluation_result 仓储


def test_result_record_is_idempotent(engine: Engine) -> None:
    execution_id = _seed_execution(engine)
    store = SqlAlchemyEvaluationResultStore(session_factory(engine))
    kwargs: dict[str, Any] = dict(
        tenant_id=TENANT, execution_id=execution_id, platform_job_id=70001,
        case_id="c1", metric="recall", metric_version="1.0", value=0.75,
    )
    first, created = store.record(**kwargs)  # type: ignore[arg-type]
    assert created is True
    again, created2 = store.record(**kwargs)  # type: ignore[arg-type]
    assert created2 is False
    assert again.result_id == first.result_id
    assert len(store.list_by_job(TENANT, 70001)) == 1


def test_result_summary_aggregates_by_metric(engine: Engine) -> None:
    execution_id = _seed_execution(engine)
    store = SqlAlchemyEvaluationResultStore(session_factory(engine))
    for case_id, value in (("c1", 1.0), ("c2", 0.5)):
        store.record(tenant_id=TENANT, execution_id=execution_id, platform_job_id=70002,
                     case_id=case_id, metric="recall", metric_version="1.0", value=value)
    summary = store.summarize(TENANT, 70002)
    assert summary["recall"] == 0.75


def test_result_is_tenant_scoped(engine: Engine) -> None:
    execution_id = _seed_execution(engine)
    store = SqlAlchemyEvaluationResultStore(session_factory(engine))
    store.record(tenant_id=TENANT, execution_id=execution_id, platform_job_id=70003,
                 case_id="c1", metric="recall", metric_version="1.0", value=1.0)
    assert store.list_by_job(TENANT + 1, 70003) == []


def test_null_value_result_allowed(engine: Engine) -> None:
    execution_id = _seed_execution(engine)
    store = SqlAlchemyEvaluationResultStore(session_factory(engine))
    fact, created = store.record(
        tenant_id=TENANT, execution_id=execution_id, platform_job_id=70004,
        case_id="c1", metric="judge_score", metric_version="1.0", value=None,
        output_ref="dataset-object://out/1",
    )
    assert created is True
    assert fact.value is None
    assert fact.output_ref == "dataset-object://out/1"
