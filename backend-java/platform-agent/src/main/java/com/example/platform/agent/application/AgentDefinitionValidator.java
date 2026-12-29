package com.example.platform.agent.application;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Iterator;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Agent 版本定义校验（DB-006 §7.3 / §7.5；M5.1）。
 *
 * <p>definition_json 结构（示例，非全量冻结）：
 * <pre>{@code
 * {"schemaVersion":"1.0","agentType":"RAG","modelRef":{"modelVersionId":"30001"},
 *  "promptRef":{"promptVersionId":"40001"},"memoryConfig":{...},"ragConfig":{...},
 *  "runtimePolicy":{"maxSteps":20,"timeoutSeconds":120}}
 * }</pre>
 *
 * <p>规则：
 * <ul>
 *   <li>顶层必须是对象；agentType ∈ AgentConfig.AGENT_TYPES；</li>
 *   <li>引用必须**明确版本**：modelVersionId / promptVersionId（数字字符串或数字），
 *       **禁止 latest / 通配**（§7.5）；</li>
 *   <li>ragConfig.knowledgeBaseIds 必须是 id 字符串数组（KB ID 可多选）；</li>
 *   <li>runtimePolicy.maxSteps / timeoutSeconds 必须是正数；</li>
 *   <li>⚠️ 禁止 API Key / Secret / Bearer / 私钥形态（§7.3）；</li>
 *   <li>⚠️ 禁止任意表达式/eval/导入/命令字段（§7.3）。</li>
 * </ul>
 */
public final class AgentDefinitionValidator {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern SECRET_LIKE = Pattern.compile(
            "(sk-[A-Za-z0-9_-]{8,}|Bearer\\s+[A-Za-z0-9._-]{8,}|-----BEGIN [A-Z ]*PRIVATE KEY-----"
                    + "|(?i)(api[_-]?key|password|secret|token)\\s*[:=]\\s*[A-Za-z0-9/+=._-]{8,})");
    private static final Set<String> FORBIDDEN_KEYS = Set.of(
            "apiKey", "api_key", "password", "secret", "token", "eval", "exec", "expression",
            "import", "shell", "command", "sql");
    private static final Set<String> ID_PATTERN_FIELDS = Set.of(
            "modelVersionId", "promptVersionId", "toolVersionId");

    private AgentDefinitionValidator() {
    }

    public static void validate(String definitionJson) {
        if (definitionJson == null || definitionJson.isBlank()) {
            throw invalid("definition is required.");
        }
        if (SECRET_LIKE.matcher(definitionJson).find()) {
            throw invalid("definition must not contain secret-like values.");
        }
        JsonNode root;
        try {
            root = JSON.readTree(definitionJson);
        } catch (java.io.IOException ex) {
            throw invalid("definition is not valid JSON.");
        }
        if (root == null || !root.isObject()) {
            throw invalid("definition must be a JSON object.");
        }
        rejectForbiddenKeys(root, "definition");
        JsonNode agentType = root.get("agentType");
        if (agentType != null) {
            if (!agentType.isTextual()
                    || !com.example.platform.agent.domain.agent.AgentConfig.AGENT_TYPES
                    .contains(agentType.asText())) {
                throw invalid("agentType is not supported.");
            }
        }
        validateVersionRef(root.get("modelRef"), "modelVersionId", "modelRef");
        validateVersionRef(root.get("promptRef"), "promptVersionId", "promptRef");
        JsonNode rag = root.get("ragConfig");
        if (rag != null) {
            if (!rag.isObject()) {
                throw invalid("ragConfig must be an object.");
            }
            JsonNode kbIds = rag.get("knowledgeBaseIds");
            if (kbIds != null) {
                if (!kbIds.isArray()) {
                    throw invalid("ragConfig.knowledgeBaseIds must be an array.");
                }
                for (JsonNode kbId : kbIds) {
                    if (!isIdValue(kbId)) {
                        throw invalid("ragConfig.knowledgeBaseIds must contain id strings.");
                    }
                }
            }
        }
        JsonNode policy = root.get("runtimePolicy");
        if (policy != null) {
            if (!policy.isObject()) {
                throw invalid("runtimePolicy must be an object.");
            }
            requirePositiveNumber(policy.get("maxSteps"), "runtimePolicy.maxSteps");
            requirePositiveNumber(policy.get("timeoutSeconds"), "runtimePolicy.timeoutSeconds");
        }
    }

    private static void validateVersionRef(JsonNode refNode, String field, String path) {
        if (refNode == null) {
            return;
        }
        if (!refNode.isObject()) {
            throw invalid(path + " must be an object.");
        }
        JsonNode value = refNode.get(field);
        if (value == null) {
            throw invalid(path + "." + field + " is required.");
        }
        if (!isIdValue(value)) {
            throw invalid(path + "." + field + " must be an explicit id (no latest).");
        }
        if (value.isTextual() && "latest".equalsIgnoreCase(value.asText().trim())) {
            throw invalid(path + "." + field + " must not be latest (DB-006 §7.5).");
        }
    }

    private static boolean isIdValue(JsonNode value) {
        if (value.isIntegralNumber()) {
            return value.asLong() > 0;
        }
        if (value.isTextual()) {
            String text = value.asText().trim();
            return text.matches("^[1-9][0-9]{0,19}$");
        }
        return false;
    }

    private static void requirePositiveNumber(JsonNode node, String path) {
        if (node == null) {
            return;
        }
        if (!node.isNumber() || node.asDouble() <= 0) {
            throw invalid(path + " must be a positive number.");
        }
    }

    private static void rejectForbiddenKeys(JsonNode node, String path) {
        if (node.isObject()) {
            Iterator<String> names = node.fieldNames();
            while (names.hasNext()) {
                String name = names.next();
                if (FORBIDDEN_KEYS.contains(name)) {
                    throw invalid(path + " contains forbidden key: " + name);
                }
                rejectForbiddenKeys(node.get(name), path + "." + name);
            }
        } else if (node.isArray()) {
            for (JsonNode item : node) {
                rejectForbiddenKeys(item, path + "[]");
            }
        }
    }

    private static PlatformException invalid(String message) {
        return new PlatformException(ErrorCode.AGENT_DEFINITION_INVALID, 422, message);
    }

    /** 供测试：ID 引用字段集合。 */
    public static Set<String> idPatternFields() {
        return ID_PATTERN_FIELDS;
    }
}