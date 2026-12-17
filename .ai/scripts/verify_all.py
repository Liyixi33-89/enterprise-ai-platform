"""AI 工程治理全量检查（`.ai/scripts/verify_all.py`）。

运行 `.ai/scripts/` 下全部检查器，汇总结果。
也可作为 CI 入口（未接入 CI 前，本地手工执行）。

用法：
    python .ai/scripts/verify_all.py [--root <dir>]

退出码：0 全部 PASS；1 任一 FAIL。
"""
from __future__ import annotations

import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
CHECKS = ["verify_architecture.py", "verify_database.py", "verify_contracts.py",
          "verify_security.py", "verify_dependencies.py"]


def main() -> int:
    root = os.getcwd()
    extra = []
    if "--root" in sys.argv:
        i = sys.argv.index("--root")
        if i + 1 < len(sys.argv):
            root = os.path.abspath(sys.argv[i + 1])
            extra = ["--root", root]
    failed = []
    for name in CHECKS:
        path = os.path.join(HERE, name)
        print(f"\n--- {name} ---")
        r = subprocess.run([sys.executable, path, "--root", root], cwd=HERE)
        if r.returncode != 0:
            failed.append(name)
    print("\n================ SUMMARY ================")
    if failed:
        print(f"FAIL: {', '.join(failed)}")
        return 1
    print(f"PASS: {len(CHECKS)} 个检查器全部通过")
    return 0


if __name__ == "__main__":
    sys.exit(main())