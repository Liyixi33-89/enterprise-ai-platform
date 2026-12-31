"""评测执行内部端点契约测试（M7.1）：POST/GET /internal/v1/evaluations。"""

from __future__ import annotations

import base64
import hashlib
import hmac
import json
import time
from collections.abc import Iterator
from datetime import UTC, datetime, timedelta
from typing import Any

import pytest
from fastapi.testclient import TestClient

from ai_platform.core.config import Settings, get_settings

SERVICE_SECRET = "service-identity-secret-32-bytes-min"
TENANT = 10


def _assertion(tenant_id: int) -> str:
    payload = {
        "serviceId": "java-platform",
        "serviceType": "internal-service",
        "environment": "test",
        "tenantId": tenant_id,
        "exp": int(time.time()) + 60,
    }
    body = json.dumps(payload, sort_keys=True, separators=(",", ":")).encode()
    signature = hmac.new(SERVICE_SECRET.encode(), body, hashlib.sha256).hexdigest()
    return base64.urlsafe_b64encode(body).decode() + "." + signature


@pytest.fixture()
def client(monkeypatch: pytest.MonkeyPatch) -> Iterator[TestClient]:
    get_settings.cache_clear()
    settings = Settings(
        environment="test",
        identity_signing_secret="identity-secret-32-bytes-minimum",
        service_identity_secret=SERVICE_SECRET,
        allow_anonymous_local=False,
        database_url="sqlite+pysqlite:///:memory:",
        _env_file=None,  # type: ignore[call-arg]
    )
    monkeypatch.setattr("ai_platform.core.config.get_settings", lambda: settings)
    monkeypatch.setattr("apps.api.main.get_settings", lambda: settings)

    from apps.api.main import create_app

    app = create_app()
    with TestClient(app) as test_client:
        yield test_client
    get_settings.cache_clear()


def _headers() -> dict[str, str]:
    return {"X-Service-Assertion": _assertion(TENANT)}


def _seed_execution(client: TestClient) -> str:
    """通过内部端点创建一次执行（evaluation_result 有 execution FK）。"""
    payload = {
        "commandId": "cccccccc-cccc-cccc-cccc-000000000001",
        "runId": "42001",
        "taskId": "30001",
        "manifestId": "40001",
        "manifestHash": "a" * 64,
        "deadlineAt": (datetime.now(UTC) + timedelta(hours=1)).isoformat(),
        "schemaVersion": "1.0",
        "workflowVersionId": "6001",
    }
    response = client.post("/internal/v1/executions", json={
        "schemaVersion": "1.0",
        "eventId": "cccccccc-cccc-cccc-cccc-000000000001",
        "commandId": "cccccccc-cccc-cccc-cccc-000000000001",
        "type": "ExecuteRun",
        "tenantId": str(TENANT),
        "runId": "42001",
        "manifestHash": "a" * 64,
        "occurredAt": datetime.now(UTC).isoformat(),
        "payload": payload,
    }, headers=_headers())
    assert response.status_code == 202, response.text
    return str(response.json().get("executionId"))


def test_run_evaluation_records_results_and_summary(client: TestClient) -> None:
    execution_id = _seed_execution(client)
    samples: list[dict[str, Any]] = [
        {"caseId": "c1", "sampleType": "RAG_RETRIEVAL",
         "input": {"query": "q1"}, "expected": {"relevantChunkIds": ["a"]},
         "observed": {"retrievedChunkIds": ["a", "b"]}},
        {"caseId": "c2", "sampleType": "AGENT_TASK",
         "input": {"task": "查订单"}, "observed": {"succeeded": True, "iterations": 2}},
    ]
    response = client.post("/internal/v1/evaluations/run", json={
        "evaluationJobId": "70001",
        "executionId": execution_id,
        "metricVersion": "1.0",
        "samples": samples,
    }, headers=_headers())
    assert response.status_code == 200, response.text
    body = response.json()
    assert body["evaluationJobId"] == "70001"
    metrics = {r["metric"] for r in body["results"]}
    assert {"recall", "precision", "mrr", "success_rate", "average_iterations"} <= metrics
    assert body["summary"]["success_rate"] == 1.0

    # 查询端点返回同批结果（幂等读取）
    queried = client.get("/internal/v1/evaluations/70001/results", headers=_headers())
    assert queried.status_code == 200, queried.text
    assert queried.json()["summary"]["recall"] == 1.0
    assert len(queried.json()["results"]) == len(body["results"])


def test_run_evaluation_is_idempotent_on_rerun(client: TestClient) -> None:
    execution_id = _seed_execution(client)
    payload = {
        "evaluationJobId": "70002",
        "executionId": execution_id,
        "samples": [
            {"caseId": "c1", "sampleType": "AGENT_TASK",
             "input": {"task": "x"}, "observed": {"succeeded": True}},
        ],
    }
    first = client.post("/internal/v1/evaluations/run", json=payload, headers=_headers())
    second = client.post("/internal/v1/evaluations/run", json=payload, headers=_headers())
    assert first.status_code == 200 and second.status_code == 200
    queried = client.get("/internal/v1/evaluations/70002/results", headers=_headers())
    # 幂等：不会产生重复结果行
    assert len(queried.json()["results"]) == len(first.json()["results"])


def test_run_evaluation_requires_service_identity(client: TestClient) -> None:
    response = client.post("/internal/v1/evaluations/run", json={
        "evaluationJobId": "70003", "executionId": "1", "samples": [],
    })
    assert response.status_code == 403


def test_run_evaluation_rejects_invalid_sample(client: TestClient) -> None:
    execution_id = _seed_execution(client)
    response = client.post("/internal/v1/evaluations/run", json={
        "evaluationJobId": "70004",
        "executionId": execution_id,
        "samples": [{"caseId": "c1", "sampleType": "MAGIC"}],
    }, headers=_headers())
    assert response.status_code == 422, response.text
