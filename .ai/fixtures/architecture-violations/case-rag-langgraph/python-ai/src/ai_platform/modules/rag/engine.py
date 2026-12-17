# 故意违规反例 AV-004：RAG 核心流程绑定 LangGraph（AI-RULE-PY-012）
from langgraph.graph import StateGraph  # noqa: F401


def build_graph() -> None:
    return None