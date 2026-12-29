"""定义校验端点契约测试（M6.1）：POST /internal/v1/definitions/validate。"""

from __future__ import annotations

import base64
import hashlib
import hmac
import json
import time
from collections.abc import Iterator
from typing import Any

import pytest
from fastapi.testclient import TestClient

from ai_platform.core.config import Settings, get_settings

SERVICE_SECRET = "service-identity-secret-32-bytes-min"
TENANT = 10

VALID_WORKFLOW: dict[str, Any] = {
    "schemaVersion": "1.0",
    "nodes": [
        {"nodeId": "start", "nodeType": "START", "config": {}},
        {"nodeId": "llm", "nodeType": "LLM",
         "config": {"modelVersionId": "30001", "promptVersionId": "40001", "prompt": "hi"}},
        {"nodeId": "end", "nodeType": "END", "config": {}},
    ],
    "edges": [
        {"edgeId": "e1", "sourceNodeId": "start", "targetNodeId": "llm"},
        {"edgeId": "e2", "sourceNodeId": "llm", "targetNodeId": "end"},
    ],
    "uiMetadata": {"viewport": {}, "positions": {}},
}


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


def test_validate_requires_service_identity(client: TestClient) -> None:
    response = client.post("/internal/v1/definitions/validate",
                           json={"manifest": VALID_WORKFLOW, "schemaVersion": "1.0",
                                 "hash": "0" * 64})
    assert response.status_code == 403
    assert response.json()["error"]["code"] == "SERVICE_IDENTITY_REJECTED"


def test_validate_workflow_passes(client: TestClient) -> None:
    response = client.post(
        "/internal/v1/definitions/validate",
        json={"manifest": VALID_WORKFLOW, "schemaVersion": "1.0", "hash": "0" * 64},
        headers=_headers(),
    )
    assert response.status_code == 200, response.text
    data = response.json()
    assert data["validationStatus"] == "PASS"
    assert data["valid"] is True
    assert len(data["contentHash"]) == 64
    assert len(data["receiptHash"]) == 64
    assert data["errors"] == []


def test_validate_broken_graph_returns_fail(client: TestClient) -> None:
    broken = {**VALID_WORKFLOW, "edges": [{"edgeId": "e1", "sourceNodeId": "start",
                                           "targetNodeId": "ghost"}]}
    response = client.post(
        "/internal/v1/definitions/validate",
        json={"manifest": broken, "schemaVersion": "1.0", "hash": "0" * 64},
        headers=_headers(),
    )
    assert response.status_code == 200, response.text
    data = response.json()
    assert data["validationStatus"] == "FAIL"
    assert data["valid"] is False
    assert data["errors"]


def test_validate_unknown_resource_returns_indeterminate(client: TestClient) -> None:
    response = client.post(
        "/internal/v1/definitions/validate",
        json={"manifest": VALID_WORKFLOW, "schemaVersion": "1.0", "hash": "0" * 64,
              "resourceType": "MAGIC"},
        headers=_headers(),
    )
    assert response.status_code == 200, response.text
    assert response.json()["validationStatus"] == "INDETERMINATE"