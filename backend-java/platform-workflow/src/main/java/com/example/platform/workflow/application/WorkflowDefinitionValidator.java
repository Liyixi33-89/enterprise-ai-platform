package com.example.platform.workflow.application;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Iterator;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Workflow 定义结构预校验（管理层预校验；CONTRACT-007 §5.1 / §5.5；M6.1）。
 *
 * <p>Java 只做<b>结构</b>预校验：顶层对象 / schemaVersion / nodes 数组 / edges 数组 /
 * uiMetadata 对象 / 禁止密钥形态与禁用字段。
 * 完整图校验（START/END/环/可达/支配/条件分支/预算）由 Python
 * {@code POST /internal/v1/definitions/validate} 负责。
 *
 * <p>⚠️ {@code definitionHash} 口径必须与 Python 一致：
 * sha256(canonical_json(去掉 uiMetadata 的定义))。
 */
public final class WorkflowDefinitionValidator {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern SECRET_LIKE = Pattern.compile(
            "(sk-[A-Za-z0-9_-]{8,}|Bearer\\s+[A-Za-z0-9._-]{8,}|-----BEGIN [A-Z ]*PRIVATE KEY-----"
                    + "|(?i)(api[_-]?key|password|secret|token)\\s*[:=]\\s*[A-Za-z0-9/+=._-]{8,})");
    private static final Set<String> FORBIDDEN_KEYS = Set.of(
            "apiKey", "api_key", "password", "secret", "token", "eval", "exec", "import",
            "shell", "command", "sql");

    private WorkflowDefinitionValidator() {
    }

    /** 结构预校验（完整图校验由 Python 完成）。 */
    public static void validateStructure(String definitionJson) {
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
        JsonNode schemaVersion = root.get("schemaVersion");
        if (schemaVersion != null && !schemaVersion.isTextual()) {
            throw invalid("schemaVersion must be a string.");
        }
        JsonNode nodes = root.get("nodes");
        if (nodes == null || !nodes.isArray()) {
            throw invalid("nodes must be an array.");
        }
        JsonNode edges = root.get("edges");
        if (edges == null || !edges.isArray()) {
            throw invalid("edges must be an array.");
        }
        JsonNode ui = root.get("uiMetadata");
        if (ui != null && !ui.isObject()) {
            throw invalid("uiMetadata must be an object.");
        }
    }

    /**
     * 规范化 JSON（去掉 uiMetadata，键排序、无空白、非 ASCII 不转义）——与 Python
     * {@code canonical_json({k: v for k, v in definition.items() if k != "uiMetadata"})} 同口径。
     */
    public static String canonicalWithoutUiMetadata(String definitionJson) {
        JsonNode root;
        try {
            root = JSON.readTree(definitionJson);
        } catch (java.io.IOException ex) {
            throw invalid("definition is not valid JSON.");
        }
        if (root == null || !root.isObject()) {
            throw invalid("definition must be a JSON object.");
        }
        TreeMap<String, Object> map = new TreeMap<>();
        Iterator<String> names = root.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if ("uiMetadata".equals(name)) {
                continue;
            }
            map.put(name, toCanonicalObject(root.get(name)));
        }
        try {
            return JSON.writeValueAsString(map);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw invalid("definition cannot be normalized.");
        }
    }

    private static Object toCanonicalObject(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isObject()) {
            TreeMap<String, Object> map = new TreeMap<>();
            Iterator<String> names = node.fieldNames();
            while (names.hasNext()) {
                String name = names.next();
                map.put(name, toCanonicalObject(node.get(name)));
            }
            return map;
        }
        if (node.isArray()) {
            java.util.List<Object> list = new java.util.ArrayList<>();
            for (JsonNode item : node) {
                list.add(toCanonicalObject(item));
            }
            return list;
        }
        if (node.isTextual()) {
            return node.asText();
        }
        if (node.isBoolean()) {
            return node.asBoolean();
        }
        if (node.isIntegralNumber()) {
            return node.asLong();
        }
        if (node.isNumber()) {
            return node.asDouble();
        }
        return node.asText();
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
        return new PlatformException(ErrorCode.AGENT_WORKFLOW_DEFINITION_INVALID, 422, message);
    }
}