"""跨服务对账端点测试：GET /internal/v1/reconciliation（CONTRACT-008 §18）。"""

from __future__ import annotations

import base64
import hashlib
import hmac
import json
import time
from collections.abc import Iterator
from datetime import UTC, datetime

import pytest
from fastapi.testclient import TestClient

from ai_platform.core.config import Settings, get_settings
from ai_platform.infrastructure.db.models import EngineEvent, EngineExecution
from ai_platform.infrastructure.db.session import session_factory

SERVICE_SECRET = "service-identity-secret-32-bytes-min"
TENANT = 10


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
    # 测试间共享 settings 缓存：同时覆盖 apps.api.main 模块级引用（lifespan/create_app 使用它）
    monkeypatch.setattr("apps.api.main.get_settings", lambda: settings)

    from apps.api.main import create_app

    app = create_app()
    with TestClient(app) as test_client:
        yield test_client
    get_settings.cache_clear()


def _seed_execution(client: TestClient) -> None:
    factory = session_factory(client.app.state.db_engine)  # type: ignore[attr-defined]
    with factory() as session:
        session.add(
            EngineExecution(
                id=101,
                tenant_id=TENANT,
                platform_run_id=20001,
                platform_task_id=30001,
                execution_type="AGENT",
                execution_status="SUCCESS",
                manifest_id=1,
                manifest_hash="a" * 64,
                manifest_schema_version="1.0",
                manifest_json={"identity": {"runId": "20001"}},
                execution_config_hash="b" * 64,
                deadline_at=datetime(2026, 12, 21, 12, 0, tzinfo=UTC),
                last_event_sequence=2,
            )
        )
        session.add(
            EngineEvent(
                id=1,
                tenant_id=TENANT,
                execution_id=101,
                event_sequence=1,
                event_type="ExecutionStarted",
                event_schema_version="1.0",
                event_payload={"status": "RUNNING"},
                occurred_at=datetime(2026, 12, 21, 9, 0, tzinfo=UTC),
            )
        )
        session.add(
            EngineEvent(
                id=2,
                tenant_id=TENANT,
                execution_id=101,
                event_sequence=2,
                event_type="ExecutionSucceeded",
                event_schema_version="1.0",
                event_payload={"status": "SUCCEEDED"},
                occurred_at=datetime(2026, 12, 21, 9, 5, tzinfo=UTC),
            )
        )
        session.commit()


def test_reconciliation_requires_service_identity(client: TestClient) -> None:
    response = client.get("/internal/v1/reconciliation", params={"runId": "20001"})
    assert response.status_code == 403
    assert response.json()["error"]["code"] == "SERVICE_IDENTITY_REJECTED"


def test_reconciliation_rejects_forged_assertion(client: TestClient) -> None:
    response = client.get(
        "/internal/v1/reconciliation",
        params={"runId": "20001"},
        headers={"X-Service-Assertion": "Zm9v.Zm9v"},
    )
    assert response.status_code == 403
    assert response.json()["error"]["code"] == "SERVICE_IDENTITY_REJECTED"


def test_reconciliation_rejects_untrusted_service(client: TestClient) -> None:
    body = json.dumps(
        {
            "serviceId": "python-ai-engine",
            "serviceType": "internal-service",
            "environment": "test",
            "tenantId": TENANT,
            "exp": int(time.time()) + 60,
        }
    ).encode()
    sig = hmac.new(SERVICE_SECRET.encode(), body, hashlib.sha256).hexdigest()
    assertion = base64.urlsafe_b64encode(body).decode() + "." + sig
    response = client.get(
        "/internal/v1/reconciliation",
        params={"runId": "20001"},
        headers={"X-Service-Assertion": assertion},
    )
    assert response.status_code == 403
    assert response.json()["error"]["code"] == "SERVICE_IDENTITY_REJECTED"


def test_reconciliation_returns_execution_snapshot_and_events(client: TestClient) -> None:
    _seed_execution(client)
    response = client.get(
        "/internal/v1/reconciliation",
        params={"runId": "20001"},
        headers={"X-Service-Assertion": _service_assertion(TENANT)},
    )
    assert response.status_code == 200
    body = response.json()
    assert body["execution"]["executionId"] == "101"
    assert body["execution"]["platformRunId"] == "20001"
    assert body["execution"]["status"] == "SUCCESS"
    assert body["execution"]["lastEventSequence"] == 2
    assert body["execution"]["manifestHash"] == "a" * 64
    assert [e["eventSeq"] for e in body["events"]] == [1, 2]
    assert body["events"][1]["eventPayload" if False else "payload"]["status"] == "SUCCEEDED"
    assert body["nextCursor"] is None


def test_reconciliation_cursor_advances_and_tenant_isolated(client: TestClient) -> None:
    _seed_execution(client)
    response = client.get(
        "/internal/v1/reconciliation",
        params={"runId": "20001", "cursor": "1", "limit": 10},
        headers={"X-Service-Assertion": _service_assertion(TENANT)},
    )
    assert response.status_code == 200
    assert [e["eventSeq"] for e in response.json()["events"]] == [2]

    # 其他租户看不到本租户执行事实（服务身份租户隔离）
    other = client.get(
        "/internal/v1/reconciliation",
        params={"runId": "20001"},
        headers={"X-Service-Assertion": _service_assertion(TENANT + 1)},
    )
    assert other.status_code == 200
    assert other.json()["execution"] is None
    assert other.json()["events"] == []


def test_reconciliation_rejects_invalid_run_id(client: TestClient) -> None:
    response = client.get(
        "/internal/v1/reconciliation",
        params={"runId": "not-a-number"},
        headers={"X-Service-Assertion": _service_assertion(TENANT)},
    )
    assert response.status_code == 400
    assert response.json()["error"]["code"] == "COMMON_INVALID_ARGUMENT"