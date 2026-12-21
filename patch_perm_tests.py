# -*- coding: utf-8 -*-
"""更新 127→130 计数的测试断言（FlywayMigrationIT 在 migration 包）。"""
import io
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
files = [
    "backend-java/platform-bootstrap/src/test/java/com/example/platform/bootstrap/migration/FlywayMigrationIT.java",
    "backend-java/platform-bootstrap/src/test/java/com/example/platform/bootstrap/it/AuthTenantIT.java",
]
for rel in files:
    p = ROOT / rel
    t = io.open(p, encoding="utf-8").read()
    t2 = t.replace('assertEquals(127, queryInt(st, "select count(*) from sys_permission where tenant_id = 0"),',
                   'assertEquals(130, queryInt(st, "select count(*) from sys_permission where tenant_id = 0"),')
    t2 = t2.replace('"种子权限应为 127 条"', '"种子权限应为 130 条"')
    t2 = t2.replace("assertEquals(127, permissions, \"新租户应实例化 127 条权限目录\");",
                    "assertEquals(130, permissions, \"新租户应实例化 130 条权限目录\");")
    t2 = t2.replace("权限目录实例化（127 条）", "权限目录实例化（130 条）")
    t2 = t2.replace("sys_permission(tenant_id=0) = 127 条", "sys_permission(tenant_id=0) = 130 条")
    if t2 != t:
        io.open(p, "w", encoding="utf-8", newline="\n").write(t2)
        print("patched", rel)
    else:
        print("NO CHANGE", rel)