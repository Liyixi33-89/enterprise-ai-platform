"""反例验证运行器：正例通过（真实仓库 PASS）+ 反例必须 FAIL（AI-GOV-001 §18）。

用法：
    python .ai/fixtures/run_fixtures.py

每个 `case-*` 目录被复制到临时目录（隔离执行），用对应检查器运行；
期望：检查器退出码 1（FAIL）且输出包含预期规则标签。
真实仓库用同一检查器运行：期望退出码 0（PASS）。

退出码：0 全部符合预期；1 有不符合。
"""
from __future__ import annotations

import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
AI_DIR = os.path.dirname(HERE)
SCRIPTS = os.path.join(AI_DIR, "scripts")
REPO_ROOT = os.path.dirname(AI_DIR)

# (fixture 目录, 检查器, 期望输出包含的规则标签)
CASES = [
    ("architecture-violations/case-frontend-internal-api", "verify_architecture.py", "[ARCH-006]"),
    ("architecture-violations/case-frontend-localstorage", "verify_architecture.py", "[FE-005]"),
    ("architecture-violations/case-python-domain-framework", "verify_architecture.py", "[ARCH-011]"),
    ("architecture-violations/case-rag-langgraph", "verify_architecture.py", "[PY-012]"),
    ("architecture-violations/case-python-platform-db", "verify_architecture.py", "[PY-007]"),
    ("architecture-violations/case-agent-workflow-cycle", "verify_architecture.py", "[ARCH-013]"),
    ("database-violations/case-engine-table-in-platform", "verify_database.py", "[DB-001]"),
    ("database-violations/case-engine-platform-table", "verify_database.py", "[DB-002]"),
    ("database-violations/case-cross-db-qualified", "verify_database.py", "[DB-003/004]"),
    ("database-violations/case-missing-tenant-id", "verify_database.py", "[DB-006]"),
    ("database-violations/case-create-all-no-guard", "verify_database.py", "[PY-010]"),
    ("contract-violations/case-public-internal-path", "verify_contracts.py", "[API-001]"),
    ("contract-violations/case-internal-wrong-prefix", "verify_contracts.py", "[API-001]"),
    ("contract-violations/case-unregistered-error-code", "verify_contracts.py", "[API-011]"),
    ("contract-violations/case-reason-code-drift", "verify_contracts.py", "[DATA]"),
    ("security-negative-cases/case-secret-literal", "verify_security.py", "[SEC-018]"),
    ("security-negative-cases/case-hardcoded-credential", "verify_security.py", "[SEC-018]"),
    ("security-negative-cases/case-bare-trust-header", "verify_security.py", "[SEC-004]"),
    ("security-negative-cases/case-jwt-no-verify", "verify_security.py", "[SEC-005]"),
    ("security-negative-cases/case-dangerous-html", "verify_security.py", "[SEC-022]"),
    ("security-negative-cases/case-secret-in-url", "verify_security.py", "[FE-006]"),
    ("architecture-violations/case-python-reverse-dependency", "verify_dependencies.py", "[PY-001]"),
    ("architecture-violations/case-provider-sdk-in-business", "verify_dependencies.py", "[PY-005]"),
    ("architecture-violations/case-java-forbidden-sdk", "verify_dependencies.py", "[ARCH-003/JAVA-007]"),
    ("architecture-violations/case-java-engine-db", "verify_dependencies.py", "[JAVA-004]"),
]


def run_checker(checker: str, root: str) -> tuple[int, str]:
    r = subprocess.run(
        [sys.executable, os.path.join(SCRIPTS, checker), "--root", root],
        capture_output=True, text=True, encoding="utf-8", errors="replace",
    )
    return r.returncode, (r.stdout or "") + (r.stderr or "")


def main() -> int:
    failures: list[str] = []

    # 1) 正例：真实仓库必须 PASS
    for checker in ("verify_architecture.py", "verify_database.py", "verify_contracts.py",
                    "verify_security.py", "verify_dependencies.py"):
        code, out = run_checker(checker, REPO_ROOT)
        if code != 0:
            failures.append(f"[POSITIVE] {checker} 在真实仓库上未 PASS: {out[-300:]}")
        print(f"[POSITIVE] {checker}: {'PASS' if code == 0 else 'FAIL'}")

    # 2) 反例：每个 case 必须 FAIL 且命中预期规则标签
    for rel_case, checker, expect in CASES:
        src = os.path.join(HERE, rel_case)
        if not os.path.isdir(src):
            failures.append(f"[NEGATIVE] 缺少 fixture: {rel_case}")
            continue
        tmp = tempfile.mkdtemp(prefix="ai-fixture-")
        try:
            root = os.path.join(tmp, "repo")
            shutil.copytree(src, root)
            code, out = run_checker(checker, root)
            ok = (code != 0) and (expect in out)
            print(f"[NEGATIVE] {rel_case} ({checker}) -> {'CAUGHT' if ok else 'NOT CAUGHT'}")
            if not ok:
                failures.append(f"[NEGATIVE] {rel_case} 未被正确拦截 (exit={code}, expect={expect})")
        finally:
            shutil.rmtree(tmp, ignore_errors=True)

    print("\n================ FIXTURE SUMMARY ================")
    if failures:
        for f in failures:
            print("  x", f)
        return 1
    print(f"PASS: 5 正例（真实仓库 5 个检查器）+ {len(CASES)} 反例 全部符合预期")
    return 0


if __name__ == "__main__":
    sys.exit(main())