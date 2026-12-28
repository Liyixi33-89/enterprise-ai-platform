"""Prompt 渲染端点契约测试：POST /internal/v1/prompt-versions/{id}/render（M3.2）。"""

from __future__ import annotations

import base64
import hashlib
import hmac
import json
import time
from collections.abc import Iterator

import pytest
from fastapi.testclient import TestClient

from ai_platform.core.config import Settings, get_settings

SERVICE_SECRET = "service-identity-secret-32-bytes-min"
TENANT = 10

TEMPLATE = json.dumps({
    "schemaVersion": 1,
    "messages": [
        {"role": "system", "content": "你是企业知识助手。"},
        {"role": "user", "content": "问题：{{question}}\n证据：{{evidence}}"},
    ],
}, ensure_ascii=False)

VARIABLES = json.dumps({
    "type": "object", "additionalProperties": False, "required": ["question", "evidence"],
    "properties": {
        "question": {"type": "string", "minLength": 1, "maxLength": 100},
        "evidence": {"type": "string", "maxLength": 2000},
    },
})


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


def _body(values: dict[str, object], **extra: object) -> dict[str, object]:
    body: dict[str, object] = {
        "templateFormat": "CHAT_MESSAGES_JSON",
        "template": TEMPLATE,
        "variables": VARIABLES,
        "values": values,
    }
    body.update(extra)
    return body


def test_render_requires_service_identity(client: TestClient) -> None:
    response = client.post("/internal/v1/prompt-versions/1/render",
                           json=_body({"question": "q", "evidence": "e"}))
    assert response.status_code == 403
    assert response.json()["error"]["code"] == "SERVICE_IDENTITY_REJECTED"


def test_render_returns_messages_hash_and_tokens(client: TestClient) -> None:
    response = client.post("/internal/v1/prompt-versions/1/render",
                           json=_body({"question": "怎么报销", "evidence": "附件需发票"}),
                           headers=_headers())
    assert response.status_code == 200, response.text
    data = response.json()
    assert len(data["messages"]) == 2
    assert "怎么报销" in data["messages"][1]["content"]
    assert len(data["renderedHash"]) == 64
    assert data["tokenEstimate"] > 0
    assert data["truncation"]["applied"] is False


def test_render_missing_variable_returns_422(client: TestClient) -> None:
    response = client.post("/internal/v1/prompt-versions/1/render",
                           json=_body({"question": "q"}), headers=_headers())
    assert response.status_code == 422
    assert response.json()["error"]["code"] == "PROMPT_VARIABLE_MISSING"


def test_render_unknown_variable_returns_422(client: TestClient) -> None:
    response = client.post("/internal/v1/prompt-versions/1/render",
                           json=_body({"question": "q", "evidence": "e", "extra": "x"}),
                           headers=_headers())
    assert response.status_code == 422
    assert response.json()["error"]["code"] == "PROMPT_VARIABLE_UNKNOWN"


def test_render_wrong_type_returns_422(client: TestClient) -> None:
    variables = json.dumps({"type": "object", "required": ["count"],
                            "properties": {"count": {"type": "integer"}}})
    template = json.dumps({"schemaVersion": 1, "messages": [
        {"role": "user", "content": "共 {{count}} 条"}]})
    response = client.post("/internal/v1/prompt-versions/1/render",
                           json={"templateFormat": "CHAT_MESSAGES_JSON",
                                 "template": template, "variables": variables,
                                 "values": {"count": "abc"}},
                           headers=_headers())
    assert response.status_code == 422
    assert response.json()["error"]["code"] == "COMMON_SCHEMA_INVALID"


def test_render_unsupported_format_returns_422(client: TestClient) -> None:
    response = client.post("/internal/v1/prompt-versions/1/render",
                           json=_body({"question": "q", "evidence": "e"},
                                      templateFormat="JINJA2"),
                           headers=_headers())
    assert response.status_code == 422


def test_render_token_budget_exceeded_returns_422(client: TestClient) -> None:
    response = client.post("/internal/v1/prompt-versions/1/render",
                           json=_body({"question": "q", "evidence": "e"},
                                      tokenBudget=100),
                           headers=_headers())
    assert response.status_code == 422
    assert response.json()["error"]["code"] == "MODEL_CONTEXT_EXCEEDED"


def test_test_endpoint_renders_without_model(client: TestClient) -> None:
    response = client.post("/internal/v1/prompt-versions/1/test",
                           json=_body({"question": "q", "evidence": "e"}),
                           headers=_headers())
    assert response.status_code == 200, response.text
    data = response.json()
    assert data["reply"] is None
    assert data["errorCode"] is None
    assert len(data["renderedHash"]) == 64