package com.example.platform.security.domain.delegation;

import java.util.Optional;

/**
 * Delegation 允许动作（枚举真源：contracts/security/delegation.schema.json 的 allowedActions）。
 *
 * <p>⚠️ 禁止通配 {@code *}；未知动作默认拒绝（CONTRACT-003 §5.7 规则 6）。
 */
public enum DelegationAction {
    AGENT_EXECUTE("agent.execute"),
    WORKFLOW_EXECUTE("workflow.execute"),
    MODEL_INVOKE("model.invoke"),
    EMBEDDING_INVOKE("embedding.invoke"),
    RERANK_INVOKE("rerank.invoke"),
    RAG_RETRIEVE("rag.retrieve"),
    TOOL_INVOKE("tool.invoke"),
    MEMORY_READ("memory.read"),
    MEMORY_WRITE("memory.write"),
    DOCUMENT_PROCESS("document.process"),
    EVALUATION_EXECUTE("evaluation.execute");

    private final String wireValue;

    DelegationAction(String wireValue) {
        this.wireValue = wireValue;
    }

    public String wireValue() {
        return wireValue;
    }

    public static Optional<DelegationAction> fromWire(String value) {
        for (DelegationAction a : values()) {
            if (a.wireValue.equals(value)) {
                return Optional.of(a);
            }
        }
        return Optional.empty();
    }
}