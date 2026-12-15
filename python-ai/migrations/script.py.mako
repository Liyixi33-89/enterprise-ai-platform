"""${message}

Revision ID: ${up_revision}
Revises: ${down_revision | comma,n}
Create Date: ${create_date}

Alembic migration for `ai_engine_db` (the only DB writable by Python; DB-013 S2 M3).

NOTES:
  - This DB is managed by Alembic (see 技术选型.md). `platform_db` uses Flyway (S2 M6).
  - Formal revision IDs must follow existing history in this directory
    (required by DB-009 / DB-010).
"""
from __future__ import annotations

from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op
${imports if imports else ""}

# revision identifiers, used by Alembic.
revision: str = ${repr(up_revision)}
down_revision: str | None = ${repr(down_revision)}
branch_labels: str | Sequence[str] | None = ${repr(branch_labels)}
depends_on: str | Sequence[str] | None = ${repr(depends_on)}


def upgrade() -> None:
    ${upgrades if upgrades else "pass"}


def downgrade() -> None:
    ${downgrades if downgrades else "pass"}