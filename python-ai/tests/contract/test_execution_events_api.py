"""持久事件续传端点测试：GET /internal/v1/executions/{runId}/events（CONTRACT-008 §16；M2.2）。"""

from __future__ import annotations

import base64
import hashlib
import hmac
import json
import time
from collections.abc import Iterator
from datetime import UTC, datetime, timedelta

import pytest
from fastapi.testclient import TestClient

from ai_platform.core.config import Settings, get_settings
from ai_platform.infrastructure.db.models import EngineEvent, EngineExecution
from ai_platform.infrastructure.db.session import session_factory

SERVICE_SECRET = "service-identity-secret-32-bytes-min"
TENANT = 10
MANIFEST = "a" * 64


def _service_assertion(tenant_id: int, *, exp: int | None = None) -> str:
    payload = {
        "serviceId": "java-platform",
        "serviceType": "internal-service",
        "environment": "test",
        "tenantId": tenant_id,
        "exp": exp if exp is not None else int(time.time()) + 60,
    }
    body = json.dumps(payload, sort_keys=True, separators=(",", ":")).encode()
    signature = hmac.new(SERVICE_SECRET.encode(), body, hashlib.sha256).hexdigest()
    encoded = base64.urlsafe_b64encode(body).decode()
    return f"{encoded}.{signature}"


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


def _seed(client: TestClient, *, last_seq: int = 3,
          events: list[tuple[int, str]] | None = None) -> None:
    factory = session_factory(client.app.state.db_engine)  # type: ignore[attr-defined]
    with factory() as session:
        session.add(
            EngineExecution(
                id=101,
                tenant_id=TENANT,
                platform_run_id=20001,
                platform_task_id=30001,
                execution_type="AGENT",
                execution_status="RUNNING",
                manifest_id=1,
                manifest_hash=MANIFEST,
                manifest_schema_version="1.0",
                manifest_json={"identity": {"runId": "20001"}},
                execution_config_hash="b" * 64,
                deadline_at=datetime.now(UTC) + timedelta(hours=1),
                last_event_sequence=last_seq,
            )
        )
        for idx, (seq, event_type) in enumerate(events or [(1, "ExecutionAccepted"),
                                                           (2, "ExecutionStarted"),
                                                           (3, "ExecutionProgressed")], start=1):
            session.add(
                EngineEvent(
                    id=idx,
                    tenant_id=TENANT,
                    execution_id=101,
                    event_sequence=seq,
                    event_type=event_type,
                    event_schema_version="1.0",
                    event_payload={"status": "RUNNING", "eventSeq": seq},
                    occurred_at=datetime.now(UTC),
                )
            )
        session.commit()


def _headers(tenant: int = TENANT, last_event_id: str | None = None) -> dict[str, str]:
    headers = {"X-Service-Assertion": _service_assertion(tenant)}
    if last_event_id is not None:
        headers["Last-Event-ID"] = last_event_id
    return headers


def test_events_requires_service_identity(client: TestClient) -> None:
    response = client.get("/internal/v1/executions/20001/events")
    assert response.status_code == 403
    assert response.json()["error"]["code"] == "SERVICE_IDENTITY_REJECTED"


def test_events_replay_only_returns_structured_events(client: TestClient) -> None:
    _seed(client)
    response = client.get(
        "/internal/v1/executions/20001/events",
        params={"replayOnly": "true"},
        headers=_headers(),
    )
    assert response.status_code == 200
    body = response.json()
    assert body["lastEventSequence"] == 3
    assert len(body["events"]) == 3
    first = body["events"][0]
    assert first["eventSeq"] == 1
    assert first["eventType"] == "ExecutionAccepted"
    assert first["payload"]["eventSeq"] == 1
    assert first["executionId"] == "101"
    assert body["ids"] == ["1", "2", "3"]


def test_events_cursor_replays_after_last_event_id(client: TestClient) -> None:
    _seed(client)
    response = client.get(
        "/internal/v1/executions/20001/events",
        params={"replayOnly": "true"},
        headers=_headers(last_event_id="1"),
    )
    assert response.status_code == 200
    body = response.json()
    assert body["ids"] == ["2", "3"]


def test_events_future_cursor_returns_422(client: TestClient) -> None:
    _seed(client)
    response = client.get(
        "/internal/v1/executions/20001/events",
        params={"replayOnly": "true"},
        headers=_headers(last_event_id="99"),
    )
    assert response.status_code == 422
    assert response.json()["error"]["code"] == "COMMON_INVALID_ARGUMENT"


def test_events_invalid_cursor_returns_422(client: TestClient) -> None:
    _seed(client)
    response = client.get(
        "/internal/v1/executions/20001/events",
        params={"replayOnly": "true"},
        headers=_headers(last_event_id="not-a-number"),
    )
    assert response.status_code == 422


def test_events_pruned_cursor_returns_410(client: TestClient) -> None:
    _seed(client, last_seq=5, events=[(4, "ExecutionProgressed"), (5, "ExecutionSucceeded")])
    response = client.get(
        "/internal/v1/executions/20001/events",
        params={"replayOnly": "true"},
        headers=_headers(last_event_id="2"),
    )
    assert response.status_code == 410
    assert response.json()["error"]["code"] == "COMMON_RESOURCE_NOT_FOUND"


def test_events_unknown_run_returns_404(client: TestClient) -> None:
    _seed(client)
    response = client.get(
        "/internal/v1/executions/99999/events",
        params={"replayOnly": "true"},
        headers=_headers(),
    )
    assert response.status_code == 404


def test_events_tenant_isolated(client: TestClient) -> None:
    _seed(client)
    response = client.get(
        "/internal/v1/executions/20001/events",
        params={"replayOnly": "true"},
        headers=_headers(tenant=TENANT + 1),
    )
    assert response.status_code == 404