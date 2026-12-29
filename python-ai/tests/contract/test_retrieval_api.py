"""检索内部 API 契约测试（M4.2）：POST/GET/verify /internal/v1/retrievals。"""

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


def _candidate(chunk_id: str, *, content: str = "hello world",
               acl: tuple[str, ...] = ("USER:100",)) -> dict[str, object]:
    return {
        "chunkId": chunk_id,
        "chunkUid": f"doc-1#{chunk_id}",
        "documentId": "doc-1",
        "documentVersionId": "ver-1",
        "knowledgeBaseId": "10",
        "generationId": "gen-1",
        "content": content,
        "contentHash": hashlib.sha256(content.encode()).hexdigest(),
        "locator": {"documentId": "doc-1"},
        "title": "doc-1",
        "embedding": [1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0],
        "aclSubjects": list(acl),
    }


def _body(**overrides: object) -> dict[str, object]:
    body: dict[str, object] = {
        "userId": 100,
        "roles": ["USER"],
        "knowledgeBaseId": 10,
        "generationId": "gen-1",
        "query": "hello",
        "authorizedDocumentIds": ["doc-1"],
        "authorizedDocumentVersionIds": ["ver-1"],
        "authorizationEpoch": 7,
        "candidates": [_candidate("c1")],
    }
    body.update(overrides)
    return body


def test_retrieval_requires_service_identity(client: TestClient) -> None:
    response = client.post("/internal/v1/retrievals", json=_body())
    assert response.status_code == 403
    assert response.json()["error"]["code"] == "SERVICE_IDENTITY_REJECTED"


def test_retrieval_returns_evidence_and_map(client: TestClient) -> None:
    response = client.post("/internal/v1/retrievals", json=_body(), headers=_headers())
    assert response.status_code == 200, response.text
    data = response.json()
    assert data["status"] == "OK"
    assert len(data["evidences"]) == 1
    assert data["evidences"][0]["evidenceId"] == "evidence_001"
    assert data["evidenceMap"][0]["documentId"] == "doc-1"
    assert "content" not in data["evidenceMap"][0]
    assert len(data["context"]["contextHash"]) == 64


def test_retrieval_empty_authorization_returns_403(client: TestClient) -> None:
    response = client.post("/internal/v1/retrievals",
                           json=_body(authorizedDocumentIds=[]),
                           headers=_headers())
    assert response.status_code == 403
    assert response.json()["error"]["code"] == "KB_RETRIEVAL_EMPTY_AUTHORIZATION"


def test_retrieval_invalid_filter_returns_422(client: TestClient) -> None:
    response = client.post(
        "/internal/v1/retrievals",
        json=_body(metadataFilter={"field": "tenantId", "operator": "EQ", "values": [2]}),
        headers=_headers(),
    )
    assert response.status_code == 422
    assert response.json()["error"]["code"] == "KB_RETRIEVAL_FILTER_INVALID"


def test_retrieval_insufficient_when_no_acl_visible(client: TestClient) -> None:
    response = client.post("/internal/v1/retrievals",
                           json=_body(candidates=[_candidate("c1", acl=("USER:999",))]),
                           headers=_headers())
    assert response.status_code == 200, response.text
    data = response.json()
    assert data["status"] == "INSUFFICIENT"
    assert data["evidences"] == []


def test_retrieval_get_record_and_verify_citations(client: TestClient) -> None:
    created = client.post("/internal/v1/retrievals", json=_body(), headers=_headers())
    assert created.status_code == 200
    run_id = created.json()["retrievalRunId"]

    fetched = client.get(f"/internal/v1/retrievals/{run_id}", headers=_headers())
    assert fetched.status_code == 200
    record = fetched.json()
    assert record["retrievalRunId"] == run_id
    assert record["executionId"] is None  # 独立检索 execution_id NULL（DEC-RAG-016）
    assert len(record["trace"]["evidenceMap"]) == 1

    verified = client.post(
        f"/internal/v1/retrievals/{run_id}/verify",
        json={"citations": [
            {"evidenceId": "evidence_001"},
            {"evidenceId": "evidence_999"},
        ]},
        headers=_headers(),
    )
    assert verified.status_code == 200, verified.text
    results = verified.json()["results"]
    assert results[0]["status"] == "VERIFIED"
    assert results[1]["status"] == "INVALID_REFERENCE"


def test_retrieval_get_unknown_returns_404(client: TestClient) -> None:
    response = client.get("/internal/v1/retrievals/does-not-exist", headers=_headers())
    assert response.status_code == 404
    assert response.json()["error"]["code"] == "KB_RETRIEVAL_NOT_FOUND"