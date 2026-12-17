"""engine roles and grants

Revision ID: 7c1d9e4a2b30
Revises: 2810645e0bca
Create Date: 2026-12-17

依据：ADR-203 §5.1/§5.2/§5.3（账号与权限隔离）+ DB-013 §5.2（初始化顺序第 1-2 步）。

创建 ai_engine_db 侧角色与最小权限（与 platform 侧 V016 对称）：
  engine_owner_role    - ai_engine_db 对象管理与迁移（NOLOGIN，不得作为应用账号）
  ai_engine_app_role   - Python API/Worker 运行（LOGIN，DML，无 DDL）
  engine_readonly_role - 受控只读运维/分析（LOGIN，SELECT）

⚠️ 角色是 PostgreSQL 集群级对象（CREATE ROLE），幂等（IF NOT EXISTS）。
⚠️ 库名用 current_database() 动态取（CI/IT 库名可能不同）。
⚠️ 密码不硬编码：由秘密管理系统在部署时 ALTER ROLE ... PASSWORD 设置。
"""
from __future__ import annotations

from collections.abc import Sequence

from alembic import op

# revision identifiers, used by Alembic.
revision: str = '7c1d9e4a2b30'
down_revision: str | None = '2810645e0bca'
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


APP_ROLE = 'ai_engine_app_role'
OWNER_ROLE = 'engine_owner_role'
READONLY_ROLE = 'engine_readonly_role'


def upgrade() -> None:
    # 1) 角色（集群级，幂等）
    op.execute(
        """
        DO $$
        BEGIN
            IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'engine_owner_role') THEN
                CREATE ROLE engine_owner_role NOLOGIN;
            END IF;
            IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'ai_engine_app_role') THEN
                CREATE ROLE ai_engine_app_role LOGIN;
            END IF;
            IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'engine_readonly_role') THEN
                CREATE ROLE engine_readonly_role LOGIN;
            END IF;
        END $$;
        """
    )

    # 2) schema 所有权 / 收回 PUBLIC 建表权（应用账号只做 DML）
    op.execute('REVOKE CREATE ON SCHEMA public FROM PUBLIC')
    op.execute('ALTER SCHEMA public OWNER TO engine_owner_role')

    # 3) 连接权限（ADR-203 §5.2：应用账号不得拥有对方 Database 的 CONNECT）
    op.execute(
        """
        DO $$
        DECLARE
            db text := current_database();
        BEGIN
            EXECUTE format('REVOKE CONNECT ON DATABASE %I FROM PUBLIC', db);
            EXECUTE format('REVOKE CONNECT ON DATABASE %I FROM ai_engine_app_role', db);
            EXECUTE format('REVOKE CONNECT ON DATABASE %I FROM engine_readonly_role', db);
            EXECUTE format('GRANT CONNECT ON DATABASE %I TO ai_engine_app_role', db);
            EXECUTE format('GRANT CONNECT ON DATABASE %I TO engine_readonly_role', db);
        END $$;
        """
    )

    # 4) schema 使用权 + 对象权限（DML 无 DDL；只读仅 SELECT）
    op.execute('GRANT USAGE ON SCHEMA public TO ai_engine_app_role')
    op.execute('GRANT USAGE ON SCHEMA public TO engine_readonly_role')
    op.execute(
        'GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public '
        'TO ai_engine_app_role'
    )
    op.execute('GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO ai_engine_app_role')
    op.execute('GRANT SELECT ON ALL TABLES IN SCHEMA public TO engine_readonly_role')
    op.execute('GRANT SELECT ON ALL SEQUENCES IN SCHEMA public TO engine_readonly_role')

    # 5) 未来新增表/序列的默认权限
    op.execute(
        'ALTER DEFAULT PRIVILEGES FOR ROLE engine_owner_role IN SCHEMA public '
        'GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ai_engine_app_role'
    )
    op.execute(
        'ALTER DEFAULT PRIVILEGES FOR ROLE engine_owner_role IN SCHEMA public '
        'GRANT USAGE, SELECT ON SEQUENCES TO ai_engine_app_role'
    )
    op.execute(
        'ALTER DEFAULT PRIVILEGES FOR ROLE engine_owner_role IN SCHEMA public '
        'GRANT SELECT ON TABLES TO engine_readonly_role'
    )
    op.execute(
        'ALTER DEFAULT PRIVILEGES FOR ROLE engine_owner_role IN SCHEMA public '
        'GRANT SELECT ON SEQUENCES TO engine_readonly_role'
    )


def downgrade() -> None:
    op.execute(
        """
        DO $$
        BEGIN
            IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'ai_engine_app_role') THEN
                DROP ROLE ai_engine_app_role;
            END IF;
            IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'engine_readonly_role') THEN
                DROP ROLE engine_readonly_role;
            END IF;
            IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'engine_owner_role') THEN
                DROP ROLE engine_owner_role;
            END IF;
        END $$;
        """
    )