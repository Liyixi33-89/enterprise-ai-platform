# 故意违规反例 AV-003：domain 层依赖框架（AI-RULE-ARCH-011 / PY-002）
from sqlalchemy.orm import DeclarativeBase  # noqa: F401


class BadDomainModel(DeclarativeBase):  # noqa: D101
    pass