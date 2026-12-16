"""One-shot verification gate for the P0 engineering baseline (offline, no network)."""

import os
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
FRONTEND = ROOT / "frontend"
BACKEND = ROOT / "backend"

STEPS = []


def run(name, args, cwd):
    print(f"\n=== {name} ===", flush=True)
    command = " ".join(args)
    print(f"$ {command}  (cwd={cwd.name})", flush=True)
    if not cwd.is_dir():
        print(f"SKIP: {name} — 目录不存在: {cwd}", flush=True)
        STEPS.append((name, None))
        return True
    result = subprocess.run(args, cwd=cwd, shell=(os.name == "nt"))
    if result.returncode != 0:
        print(f"FAIL: {name} exited with {result.returncode}", flush=True)
        STEPS.append((name, False))
        return False
    STEPS.append((name, True))
    return True


def main():
    if not shutil.which("python"):
        print("FAIL: python not found")
        return 1

    if not run("design docs", [sys.executable, "scripts/verify_docs.py", "--self-test"], ROOT):
        return summarize()

    if not run(
        "contracts",
        [sys.executable, "scripts/contracts/validate_contracts.py"],
        ROOT,
    ):
        return summarize()

    if not run(
        "testcases",
        [sys.executable, "scripts/testcases/validate_testcases.py"],
        ROOT,
    ):
        return summarize()

    mvn = "mvn.cmd" if os.name == "nt" else "mvn"
    if not shutil.which(mvn):
        print("SKIP: mvn not found; backend steps not executed")
        STEPS.append(("backend (maven)", None))
    else:
        if not run(
            "backend build+test",
            [mvn, "-B", "-q", "test", "-DforkedProcessTimeoutInSeconds=180"],
            BACKEND,
        ):
            return summarize()

    pnpm = "pnpm.cmd" if os.name == "nt" else "pnpm"
    if not shutil.which(pnpm):
        print("SKIP: pnpm not found; frontend steps not executed")
        STEPS.append(("frontend (pnpm)", None))
    else:
        for name, args in (
            ("frontend typecheck", ["run", "typecheck"]),
            ("frontend lint", ["run", "lint"]),
            ("frontend unit tests", ["run", "test"]),
            ("frontend build", ["run", "build"]),
        ):
            if not run(name, [pnpm, *args], FRONTEND):
                return summarize()

    return summarize()


def summarize():
    print("\n=== summary ===")
    failed = False
    for name, ok in STEPS:
        state = "SKIP" if ok is None else ("PASS" if ok else "FAIL")
        failed = failed or ok is False
        print(f"{state:<4} {name}")
    print("\nRESULT:", "FAIL" if failed else "PASS")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())