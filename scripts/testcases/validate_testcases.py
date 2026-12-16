"""校验 docs/10-测试与验收/测试用例/*.yaml 的测试用例集。

检查项：
  1. YAML 可解析，顶层字段齐全（version/module/moduleName/cases/sources/gaps/fixtures）
  2. 用例 id 唯一且符合 TC-<模块>-<序号>
  3. 每条用例必备字段：title/priority/types/requirements/designRefs/
     preconditions/fixtures/testData/steps/expected/verification/
     passCriteria/automation/status
  4. priority 在 priorityValues；status 在 statusValues
  5. 引用的 fixture 在 fixtures 中定义
  6. 引用的 gap 在 gaps 中定义
  7. 每条用例至少 1 条 verification，且每条含 layer/target/assert
  8. 状态为 PASS/FAIL/BLOCKED 时必须带非空 evidence（本仓库纪律：无证据不得升级状态）

退出码：0 通过，1 失败。
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

try:
    import yaml
except ImportError:  # pragma: no cover
    print("PyYAML 未安装，跳过用例校验")
    sys.exit(0)

ROOT = Path(__file__).resolve().parents[2]
CASES_DIR = ROOT / "docs" / "10-测试与验收" / "测试用例"

REQUIRED_TOP = [
    "version", "module", "moduleName", "sources", "gaps", "fixtures", "cases",
]
REQUIRED_CASE = [
    "id", "title", "priority", "types", "requirements", "designRefs",
    "preconditions", "fixtures", "testData", "steps", "expected",
    "verification", "passCriteria", "automation", "status",
]
VERIFICATION_KEYS = ["layer", "target", "assert"]

errors: list[str] = []


def fail(msg: str) -> None:
    errors.append(msg)


def validate_file(path: Path) -> int:
    try:
        data = yaml.safe_load(path.read_text(encoding="utf-8"))
    except yaml.YAMLError as exc:
        fail(f"{path.name}: YAML 解析失败: {exc}")
        return 0
    if not isinstance(data, dict):
        fail(f"{path.name}: 顶层必须是 mapping")
        return 0

    for key in REQUIRED_TOP:
        if key not in data:
            fail(f"{path.name}: 缺少顶层字段 {key}")

    cases = data.get("cases") or []
    if not cases:
        fail(f"{path.name}: cases 为空")
        return 0

    priorities = set(data.get("priorityValues") or [])
    statuses = set(data.get("statusValues") or [])
    fixtures = set((data.get("fixtures") or {}).keys())
    gaps = {g.get("id") for g in (data.get("gaps") or []) if isinstance(g, dict)}

    seen_ids: set[str] = set()
    for idx, case in enumerate(cases, 1):
        cid = case.get("id") if isinstance(case, dict) else f"<#{idx}>"
        if not isinstance(case, dict):
            fail(f"{path.name}: 第 {idx} 条用例不是 mapping")
            continue

        if not cid or not re.fullmatch(r"TC-\d{3}-\d{3}", str(cid)):
            fail(f"{path.name}: 非法用例 id: {cid}")
        if cid in seen_ids:
            fail(f"{path.name}: 用例 id 重复: {cid}")
        seen_ids.add(str(cid))

        for key in REQUIRED_CASE:
            if key not in case:
                fail(f"{path.name}: {cid} 缺少字段: {key}")
                continue
            value = case[key]
            # fixtures / preconditions / gaps 允许空列表（如未认证负例）
            if key in ("fixtures", "preconditions", "gaps"):
                if value is None:
                    fail(f"{path.name}: {cid} 字段为 null: {key}")
            elif value in (None, "", []):
                fail(f"{path.name}: {cid} 缺少或为空: {key}")

        if priorities and case.get("priority") not in priorities:
            fail(f"{path.name}: {cid} priority 非法: {case.get('priority')}")
        if statuses and case.get("status") not in statuses:
            fail(f"{path.name}: {cid} status 非法: {case.get('status')}")

        for fx in case.get("fixtures") or []:
            if fx not in fixtures:
                fail(f"{path.name}: {cid} 引用了未定义 fixture: {fx}")

        for gp in case.get("gaps") or []:
            if gp not in gaps:
                fail(f"{path.name}: {cid} 引用了未定义 gap: {gp}")

        verifications = case.get("verification") or []
        if not verifications:
            fail(f"{path.name}: {cid} 缺少 verification")
        for v in verifications:
            if not isinstance(v, dict):
                fail(f"{path.name}: {cid} verification 项不是 mapping")
                continue
            for vk in VERIFICATION_KEYS:
                if not v.get(vk):
                    fail(f"{path.name}: {cid} verification 缺少 {vk}")

        status = case.get("status")
        if status in ("PASS", "FAIL", "BLOCKED"):
            if not case.get("evidence"):
                fail(f"{path.name}: {cid} 状态为 {status} 但没有 evidence（无证据不得升级状态）")

        # automation 结构
        auto = case.get("automation")
        if not isinstance(auto, dict) or not auto.get("level"):
            fail(f"{path.name}: {cid} automation 缺少 level")

    return len(cases)


def main() -> int:
    if not CASES_DIR.is_dir():
        print("FAIL: 测试用例目录不存在")
        return 1
    files = sorted(CASES_DIR.glob("*.yaml"))
    if not files:
        print("FAIL: 测试用例目录没有 yaml 文件")
        return 1

    total = 0
    for path in files:
        total += validate_file(path)

    if errors:
        print(f"FAIL: {len(errors)} 个问题")
        for e in errors:
            print("  x", e)
        return 1

    print(f"PASS: {len(files)} 个用例集，{total} 条用例")
    return 0


if __name__ == "__main__":
    sys.exit(main())