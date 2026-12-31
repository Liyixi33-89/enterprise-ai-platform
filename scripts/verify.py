"""One-shot verification gate for the P0 engineering baseline (offline, no network).

设计依据：M0.1 卡级验收「失效路径修复、缺工具 BLOCKED 而非 PASS」（docs/13-项目实施计划/开发任务清单.md）。

状态语义（AI-RULE-CORE-007/008）：
  PASS    — 该步骤真实执行且 exit code == 0
  FAIL    — 该步骤真实执行且 exit code != 0（立即中断）
  BLOCKED — 所需工具/目录不存在，步骤无法执行（不得计为 PASS）
  NOT_RUN — 显式跳过的步骤（当前无）

退出码：0 = 无 FAIL（可能含 BLOCKED）；1 = 至少一个 FAIL。
"""
from __future__ import annotations

import os
import shutil
import socket
import subprocess
import sys
from pathlib import Path


def _tcp_open(host: str, port: int, timeout: float = 1.5) -> bool:
    """探测 host:port 是否可连（决定 IT 步骤是执行还是 BLOCKED）。"""
    s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    s.settimeout(timeout)
    try:
        return s.connect_ex((host, port)) == 0
    except OSError:
        return False
    finally:
        s.close()


def _python_ai_interpreter() -> str | None:
    """选择可运行 python-ai 脚本的解释器：优先 .venv，其次系统 python（需 alembic+psycopg）。"""
    venv = PYTHON_AI / ".venv" / "Scripts" / "python.exe"
    if os.name != "nt":
        venv = PYTHON_AI / ".venv" / "bin" / "python"
    candidates = [str(venv)] if venv.is_file() else []
    candidates.append(sys.executable)
    for exe in candidates:
        probe = subprocess.run(
            [exe, "-c", "import alembic, psycopg; print('ok')"],
            capture_output=True, text=True,
        )
        if probe.returncode == 0:
            return exe
    return None

ROOT = Path(__file__).resolve().parents[1]
FRONTEND = ROOT / "frontend"
JAVA = ROOT / "backend-java"
PYTHON_AI = ROOT / "python-ai"
AI_SCRIPTS = ROOT / ".ai" / "scripts"

STEPS: list[tuple[str, str | None]] = []  # (name, "PASS" | "FAIL" | "BLOCKED" | "NOT_RUN")


def _record(name: str, state: str) -> None:
    STEPS.append((name, state))


def run(name: str, args: list[str], cwd: Path) -> bool:
    """执行一步；返回 True 表示可以继续（PASS 或 BLOCKED）。"""
    print(f"\n=== {name} ===", flush=True)
    print(f"$ {' '.join(args)}  (cwd={cwd})", flush=True)
    if not cwd.is_dir():
        print(f"BLOCKED: 目录不存在: {cwd}", flush=True)
        _record(name, "BLOCKED")
        return True
    result = subprocess.run(args, cwd=cwd, shell=(os.name == "nt"))
    if result.returncode != 0:
        print(f"FAIL: {name} exited with {result.returncode}", flush=True)
        _record(name, "FAIL")
        return False
    _record(name, "PASS")
    return True


def blocked(name: str, reason: str) -> None:
    print(f"\n=== {name} ===", flush=True)
    print(f"BLOCKED: {reason}", flush=True)
    _record(name, "BLOCKED")


def main() -> int:
    if not shutil.which("python"):
        print("FAIL: python not found")
        return 1

    if not run("design docs", [sys.executable, "scripts/verify_docs.py", "--self-test"], ROOT):
        return summarize()

    if not run("contracts", [sys.executable, "scripts/contracts/validate_contracts.py"], ROOT):
        return summarize()

    # F0.1：前端生成类型/Schema 向量必须与契约真源一致（漂移即 FAIL）
    if not run(
        "frontend generated types",
        [sys.executable, "scripts/contracts/generate_frontend_types.py", "--check"],
        ROOT,
    ):
        return summarize()

    if not run("testcases", [sys.executable, "scripts/testcases/validate_testcases.py"], ROOT):
        return summarize()

    # .ai 工程治理门禁（5 个检查器；见 .ai/scripts/verify_all.py）
    if shutil.which("python") and (AI_SCRIPTS / "verify_all.py").is_file():
        if not run(".ai governance", [sys.executable, str(AI_SCRIPTS / "verify_all.py")], ROOT):
            return summarize()
    else:
        blocked(".ai governance", "缺少 .ai/scripts/verify_all.py")

    # Java Platform（backend-java，M0.2 骨架）
    mvn = "mvn.cmd" if os.name == "nt" else "mvn"
    if not shutil.which(mvn):
        blocked("backend-java (maven)", "mvn not found")
    elif not JAVA.is_dir():
        blocked("backend-java (maven)", f"目录不存在: {JAVA}")
    else:
        if not run(
            "backend-java build+test",
            [mvn, "-o", "-B", "-q", "test", "-DforkedProcessTimeoutInSeconds=180"],
            JAVA,
        ):
            return summarize()

        # M1.1 真实 PostgreSQL IT（空库 Flyway 迁移 + 双账号跨库拒绝）
        # 需要可连的 IT 库（PLATFORM_IT_DB_URL 或默认 127.0.0.1:15437/platform_it_db）；不可用 → BLOCKED。
        it_enabled = os.environ.get("PLATFORM_IT_DB_URL") or _tcp_open("127.0.0.1", 15437)
        if not it_enabled:
            blocked("backend-java IT (Flyway/RoleIsolation/TenantConstraint)",
                    "无可连的 IT PostgreSQL（设 PLATFORM_IT_DB_URL 或启动 15437 的 PG 后重跑）")
        elif not run(
            "backend-java IT (Flyway/RoleIsolation/TenantConstraint/AuthTenant/InternalApi/ApprovalDecision/ResourceAcl/BillingBudgetBill/RunCreateControl)",
            [mvn, "-o", "-B", "-q", "test",
             "-Dtest=FlywayMigrationIT,RoleIsolationIT,TenantConstraintIT,AuthTenantIT,InternalApiIT,ApprovalDecisionIT,ResourceAclIT,ManagementAndInternalIT,RuntimeProjectionUsageIT,PricingAndReconciliationIT,BillingBudgetBillIT,RunCreateControlIT,ProviderModelConfigIT,PromptConfigIT,KnowledgeConfigIT,RetrievalSearchIT,ToolAgentConfigIT,WorkflowConfigIT,FileLifecycleIT,EvaluationIT",
             "-Dsurefire.failIfNoSpecifiedTests=false",
             "-pl", "platform-bootstrap", "-am"],
            JAVA,
        ):
            return summarize()

        # M1.1 engine 侧：Alembic 迁移链 + ai_engine_db 角色隔离（真实 PG）
        # 与 Java IT 共用同一 PG（15437）；不可用 → BLOCKED。优先用 python-ai/.venv 解释器。
        if it_enabled:
            py_ai = _python_ai_interpreter()
            if py_ai is None:
                blocked("python engine IT (Alembic/Roles)",
                        "无可用的 python-ai 解释器（创建 .venv 或保证系统 python 有 alembic/psycopg）")
            else:
                it_env = dict(os.environ)
                it_env.setdefault("PGHOST", "127.0.0.1")
                it_env.setdefault("PGPORT", "15437")
                it_env.setdefault("PGUSER", "postgres")
                for label, script in (
                    ("python engine Alembic（迁移链 vs ddl 等价）", "scripts/verify_alembic_pg.py"),
                    ("python engine 角色隔离（跨库拒绝/无 DDL/只读）",
                     "scripts/verify_engine_roles_pg.py"),
                ):
                    print(f"\n=== {label} ===", flush=True)
                    print(f"$ python {script}  (cwd={PYTHON_AI})", flush=True)
                    r = subprocess.run([py_ai, script], cwd=PYTHON_AI, env=it_env)
                    if r.returncode != 0:
                        print(f"FAIL: {label} exited with {r.returncode}", flush=True)
                        _record(label, "FAIL")
                        return summarize()
                    _record(label, "PASS")
        else:
            blocked("python engine IT (Alembic/Roles)",
                    "无可连的 IT PostgreSQL（设 PLATFORM_IT_DB_URL 或启动 15437 的 PG 后重跑）")

        # M2.1 遗留：RocketMQ 真实端到端（命令/事实 topic 收发）。
        # 需要可连的 RocketMQ Proxy gRPC（RMQ_GRPC_ENDPOINT 或默认 127.0.0.1:18082）；不可用 → BLOCKED。
        rmq_endpoint = os.environ.get("RMQ_GRPC_ENDPOINT", "127.0.0.1:18082")
        rmq_host, _, rmq_port = rmq_endpoint.rpartition(":")
        if not _tcp_open(rmq_host or "127.0.0.1", int(rmq_port or "18082")):
            blocked("python mq e2e (RocketMQ gRPC)",
                    f"无可连的 RocketMQ Proxy gRPC（{rmq_endpoint}）；启动 NameServer/Broker/Proxy 后重跑")
        else:
            py_ai = _python_ai_interpreter()
            if py_ai is None:
                blocked("python mq e2e (RocketMQ gRPC)",
                        "无可用的 python-ai 解释器")
            else:
                mq_env = dict(os.environ)
                mq_env.setdefault("RMQ_GRPC_ENDPOINT", rmq_endpoint)
                print("\n=== python mq e2e (RocketMQ gRPC) ===", flush=True)
                print("$ python scripts/verify_mq_e2e.py", flush=True)
                r = subprocess.run([py_ai, "scripts/verify_mq_e2e.py"], cwd=PYTHON_AI, env=mq_env)
                if r.returncode != 0:
                    print(f"FAIL: python mq e2e exited with {r.returncode}", flush=True)
                    _record("python mq e2e (RocketMQ gRPC)", "FAIL")
                    return summarize()
                _record("python mq e2e (RocketMQ gRPC)", "PASS")

    # Import Linter（Python 分层契约；未安装则 BLOCKED，不伪装 PASS）
    lint_imports = "lint-imports.exe" if os.name == "nt" else "lint-imports"
    if not shutil.which(lint_imports):
        blocked("python import-linter", "lint-imports not found（pip install import-linter）")
    elif not PYTHON_AI.is_dir():
        blocked("python import-linter", f"目录不存在: {PYTHON_AI}")
    else:
        env = dict(os.environ)
        env["PYTHONPATH"] = "src" + os.pathsep + "."
        print("\n=== python import-linter ===", flush=True)
        print("$ lint-imports  (cwd=%s)" % PYTHON_AI, flush=True)
        r = subprocess.run([lint_imports], cwd=PYTHON_AI, env=env)
        if r.returncode != 0:
            print(f"FAIL: python import-linter exited with {r.returncode}", flush=True)
            _record("python import-linter", "FAIL")
            return summarize()
        _record("python import-linter", "PASS")

    # Frontend（npm 优先，其次 pnpm；两者都无则 BLOCKED）
    pkg_mgr = None
    for candidate in ("npm.cmd" if os.name == "nt" else "npm", "pnpm.cmd" if os.name == "nt" else "pnpm"):
        if shutil.which(candidate):
            pkg_mgr = candidate
            break
    if pkg_mgr is None:
        blocked("frontend", "npm / pnpm not found")
    elif not FRONTEND.is_dir():
        blocked("frontend", f"目录不存在: {FRONTEND}")
    else:
        for name, args in (
            ("frontend typecheck", ["run", "typecheck"]),
            ("frontend lint", ["run", "lint"]),
            ("frontend unit tests", ["run", "test"]),
            ("frontend build", ["run", "build"]),
        ):
            if not run(name, [pkg_mgr, *args], FRONTEND):
                return summarize()

    return summarize()


def summarize() -> int:
    print("\n=== summary ===")
    failed = False
    blocked_count = 0
    for name, state in STEPS:
        state = state or "NOT_RUN"
        if state == "FAIL":
            failed = True
        if state == "BLOCKED":
            blocked_count += 1
        print(f"{state:<8} {name}")
    print()
    if failed:
        print("RESULT: FAIL")
        return 1
    if blocked_count:
        print(f"RESULT: PASS_WITH_BLOCKED ({blocked_count} blocked) — 缺工具/目录，未执行步骤不计 PASS")
    else:
        print("RESULT: PASS")
    return 0


if __name__ == "__main__":
    sys.exit(main())