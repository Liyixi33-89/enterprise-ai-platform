# 故意违规反例 DV-005：create_all 无测试环境守卫（AI-RULE-PY-010）


def init(engine):
    Base.metadata.create_all(engine)