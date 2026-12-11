"""API 契约测试：鉴权、RAG、Prompt、工具、记忆、SSE、错误结构。"""

from __future__ import annotations

import time
from collections.abc import Iterator

import pytest
from fastapi.testclient import TestClient

from ai_platform.core.config import Settings, get_settings
from ai_platform.core.identity import sign_assertion

SECRET = "contract-test-secret-32-bytes-minimum"


@pytest.fixture()
def client(monkeypatch: pytest.MonkeyPatch) -> Iterator[TestClient]:
    get_settings.cache_clear()
    settings = Settings(
        environment="test",
        identity_signing_secret=SECRET,
        allow_anonymous_local=False,
        database_url="sqlite+pysqlite:///:memory:",
        _env_file=None,  # type: ignore[call-arg]
    )
    monkeypatch.setattr("ai_platform.core.config.get_settings", lambda: settings)

    from apps.api.main import create_app

    app = create_app()
    with TestClient(app) as test_client:
        yield test_client
    get_settings.cache_clear()


def headers(**overrides: object) -> dict[str, str]:
    payload: dict[str, object] = {
        "tenantId": 10,
        "userId": 20,
        "roles": ["USER"],
        "traceId": "trace-1",
        "exp": int(time.time()),
    }
    payload.update(overrides)
    return {"X-Identity-Assertion": sign_assertion(payload, SECRET)}


def test_liveness_and_readiness(client: TestClient) -> None:
    assert client.get("/health/live").json() == {"status": "UP"}
    ready = client.get("/health/ready").json()
    assert ready["status"] == "UP"
    assert ready["models"] >= 2


def test_chat_requires_identity(client: TestClient) -> None:
    response = client.post("/api/v1/ai/chat", json={"message": "hi"})
    assert response.status_code == 401
    assert response.json()["error"]["code"] == "UNAUTHORIZED"


def test_chat_rejects_forged_assertion(client: TestClient) -> None:
    response = client.post(
        "/api/v1/ai/chat",
        json={"message": "hi"},
        headers={"X-Identity-Assertion": "Zm9v.Zm9v"},
    )
    assert response.status_code == 401


def test_chat_without_model_backend_reports_not_configured(client: TestClient) -> None:
    """模型未配置时必须明确失败，不能返回伪造答案。"""
    response = client.post("/api/v1/ai/chat", json={"message": "你好"}, headers=headers())
    assert response.status_code == 503
    assert response.json()["error"]["code"] == "MODEL_NOT_CONFIGURED"


def test_rag_ingest_and_query(client: TestClient) -> None:
    ingest = client.post(
        "/api/v1/ai/rag/documents",
        json={
            "document_key": "policy-1",
            "title": "退款政策",
            "content": "签收后 7 天内可申请无理由退货。",
        },
        headers=headers(),
    )
    assert ingest.status_code == 200
    assert ingest.json()["chunks"] >= 1

    query = client.post(
        "/api/v1/ai/rag/query",
        json={"query": "退款政策是什么", "top_k": 3},
        headers=headers(),
    )
    body = query.json()
    assert body["evidences"]
    assert body["evidences"][0]["document_id"] == "policy-1"
    assert body["evidences"][0]["evidence_id"] == "E1"


def test_rag_is_tenant_isolated(client: TestClient) -> None:
    client.post(
        "/api/v1/ai/rag/documents",
        json={"document_key": "t10", "title": "内部", "content": "退款政策"},
        headers=headers(),
    )
    other = client.post(
        "/api/v1/ai/rag/query",
        json={"query": "退款政策"},
        headers=headers(tenantId=11),
    )
    assert other.json()["evidences"] == []


def test_rag_delete(client: TestClient) -> None:
    client.post(
        "/api/v1/ai/rag/documents",
        json={"document_key": "d1", "title": "T", "content": "退款政策"},
        headers=headers(),
    )
    deleted = client.delete("/api/v1/ai/rag/documents/d1", headers=headers())
    assert deleted.json()["deleted"] >= 1
    query = client.post("/api/v1/ai/rag/query", json={"query": "退款政策"}, headers=headers())
    assert query.json()["evidences"] == []


def test_prompt_lifecycle(client: TestClient) -> None:
    created = client.post(
        "/api/v1/ai/prompts", json={"prompt_key": "rag", "name": "RAG"}, headers=headers()
    )
    assert created.status_code == 201
    version = client.post(
        "/api/v1/ai/prompts/rag/versions",
        json={"template": "问题：{{q}}"},
        headers=headers(),
    )
    assert version.json()["variables"] == ["q"]
    published = client.post("/api/v1/ai/prompts/rag/publish?version=1", headers=headers())
    assert published.status_code == 200
    rendered = client.post(
        "/api/v1/ai/prompts/rag/render",
        json={"version": 1, "values": {"q": "退款"}},
        headers=headers(),
    )
    assert rendered.json()["rendered"] == "问题：退款"


def test_prompt_render_missing_variable_is_422(client: TestClient) -> None:
    client.post("/api/v1/ai/prompts", json={"prompt_key": "p2", "name": "P"}, headers=headers())
    client.post("/api/v1/ai/prompts/p2/versions", json={"template": "{{a}}"}, headers=headers())
    response = client.post(
        "/api/v1/ai/prompts/p2/render", json={"version": 1, "values": {}}, headers=headers()
    )
    assert response.status_code == 422


def test_tools_catalog_hides_handlers(client: TestClient) -> None:
    tools = client.get("/api/v1/ai/tools", headers=headers()).json()
    names = {t["name"] for t in tools}
    assert {"search_knowledge", "current_time"} <= names
    assert all("handler" not in t for t in tools)


def test_tool_execute_works_for_read_tool(client: TestClient) -> None:
    result = client.post(
        "/api/v1/ai/tools/current_time/execute", json={"arguments": {}}, headers=headers()
    )
    assert result.status_code == 200
    assert "iso" in result.json()["result"]


def test_tool_execute_unknown_is_404(client: TestClient) -> None:
    response = client.post(
        "/api/v1/ai/tools/ghost/execute", json={"arguments": {}}, headers=headers()
    )
    assert response.status_code == 404


def test_memory_crud(client: TestClient) -> None:
    client.post(
        "/api/v1/ai/memory",
        json={"memory_id": "m1", "content": "偏好中文"},
        headers=headers(),
    )
    listed = client.get("/api/v1/ai/memory", headers=headers()).json()
    assert [m["memoryId"] for m in listed] == ["m1"]
    client.delete("/api/v1/ai/memory/m1", headers=headers())
    assert client.get("/api/v1/ai/memory", headers=headers()).json() == []


def test_memory_isolated_between_users(client: TestClient) -> None:
    client.post("/api/v1/ai/memory", json={"memory_id": "a", "content": "x"}, headers=headers())
    other = client.get("/api/v1/ai/memory", headers=headers(userId=21)).json()
    assert other == []


def test_workflow_run_simple(client: TestClient) -> None:
    response = client.post(
        "/api/v1/ai/workflows/run",
        json={"instance_id": "w1", "inputs": {"a": 1}},
        headers=headers(),
    )
    assert response.status_code == 200
    assert response.json()["status"] == "SUCCEEDED"


def test_sse_stream_contract(client: TestClient) -> None:
    with client.stream(
        "GET", "/api/v1/ai/chat/stream?message=hello", headers=headers()
    ) as response:
        assert response.status_code == 200
        assert response.headers["content-type"].startswith("text/event-stream")
        body = "".join(response.iter_text())
    assert "event: message_start" in body
    assert "event: message_end" in body


def test_error_body_shape(client: TestClient) -> None:
    body = client.post("/api/v1/ai/chat", json={"message": "x"}).json()
    assert set(body) == {"error"}
    assert set(body["error"]) == {"code", "message", "details"}