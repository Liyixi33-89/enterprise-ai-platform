package com.example.platform.tool.application.tool;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Tool 版本配置校验（application 层；DB-006 §9 / CONTRACT-005；M5.1）。
 *
 * <p>规则（双端一致：Python {@code modules/tool/schema.py} 运行时校验同构）：
 * <ul>
 *   <li>{@code input_schema} / {@code output_schema} 必须是 JSON Schema 对象且 type=object；</li>
 *   <li>schema 关键字白名单（type/properties/required/additionalProperties/enum/minimum/maximum/
 *       minLength/maxLength/items/minItems/maxItems/description/title/default/pattern）；</li>
 *   <li>execution_config / security_policy 必须是对象；</li>
 *   <li>⚠️ 任何字段不得含密钥形态（API Key / Secret / Bearer / 私钥）——DB-006 §9.5；</li>
 *   <li>⚠️ 不得含任意 URL 或任意 Shell 命令字段（execution_config 只允许 endpointRef）。</li>
 * </ul>
 */
public final class ToolSchemaValidator {

    public static final Set<String> SCHEMA_KEYWORDS = Set.of(
            "type", "properties", "required", "additionalProperties", "enum",
            "minimum", "maximum", "minLength", "maxLength", "items", "minItems", "maxItems",
            "description", "title", "default", "pattern");
    public static final Set<String> SCHEMA_TYPES = Set.of(
            "string", "integer", "number", "boolean", "object", "array", "null");
    public static final Set<String> RISK_LEVELS =
            Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern SECRET_LIKE = Pattern.compile(
            "(sk-[A-Za-z0-9_-]{8,}|Bearer\\s+[A-Za-z0-9._-]{8,}|-----BEGIN [A-Z ]*PRIVATE KEY-----"
                    + "|(?i)(api[_-]?key|password|secret|token)\\s*[:=]\\s*[A-Za-z0-9/+=._-]{8,})");
    private static final Set<String> FORBIDDEN_CONFIG_KEYS = Set.of(
            "url", "baseUrl", "base_url", "endpoint", "shellCommand", "command", "sql");
    private static final int MAX_DEPTH = 8;

    private ToolSchemaValidator() {
    }

    /** 校验并返回 {input, output} 的规范化 JSON。 */
    public static void validateSchemas(String inputSchemaJson, String outputSchemaJson) {
        JsonNode input = parseJson(inputSchemaJson, "inputSchema");
        JsonNode output = parseJson(outputSchemaJson, "outputSchema");
        requireNoSecret(inputSchemaJson, "inputSchema");
        requireNoSecret(outputSchemaJson, "outputSchema");
        validateSchemaNode(input, "inputSchema", 0);
        validateSchemaNode(output, "outputSchema", 0);
    }

    public static void validateExecutionConfig(String executionConfigJson) {
        JsonNode node = parseJson(executionConfigJson, "executionConfig");
        if (!node.isObject()) {
            throw invalid("executionConfig must be an object.");
        }
        requireNoSecret(executionConfigJson, "executionConfig");
        rejectForbiddenKeys(node, "executionConfig");
        rejectSecretLikeJson(node, "executionConfig");
    }

    public static void validateSecurityPolicy(String securityPolicyJson) {
        JsonNode node = parseJson(securityPolicyJson, "securityPolicy");
        if (!node.isObject()) {
            throw invalid("securityPolicy must be an object.");
        }
        requireNoSecret(securityPolicyJson, "securityPolicy");
        rejectSecretLikeJson(node, "securityPolicy");
    }

    // --------------------------------------------------------------- schemas

    private static void validateSchemaNode(JsonNode node, String path, int depth) {
        if (depth > MAX_DEPTH) {
            throw invalid(path + ": schema nesting too deep.");
        }
        if (node == null || !node.isObject()) {
            throw invalid(path + ": schema must be an object.");
        }
        Iterator<String> names = node.fieldNames();
        while (names.hasNext()) {
            String keyword = names.next();
            if (!SCHEMA_KEYWORDS.contains(keyword)) {
                throw invalid(path + ": unsupported schema keyword " + keyword);
            }
        }
        JsonNode type = node.get("type");
        if (depth == 0) {
            if (type == null || !type.isTextual() || !"object".equals(type.asText())) {
                throw invalid(path + ": top-level type must be object.");
            }
        } else if (type != null) {
            if (type.isTextual()) {
                if (!SCHEMA_TYPES.contains(type.asText())) {
                    throw invalid(path + ": unsupported type " + type.asText());
                }
            } else if (type.isArray()) {
                for (JsonNode t : type) {
                    if (!t.isTextual() || !SCHEMA_TYPES.contains(t.asText())) {
                        throw invalid(path + ": unsupported type " + t);
                    }
                }
            } else {
                throw invalid(path + ": type must be string or array.");
            }
        }
        JsonNode properties = node.get("properties");
        if (properties != null) {
            if (!properties.isObject()) {
                throw invalid(path + ": properties must be an object.");
            }
            Iterator<String> propNames = properties.fieldNames();
            while (propNames.hasNext()) {
                String prop = propNames.next();
                JsonNode child = properties.get(prop);
                if (child != null && child.isObject()) {
                    validateSchemaNode(child, path + ".properties." + prop, depth + 1);
                } else {
                    throw invalid(path + ".properties." + prop + ": must be an object.");
                }
            }
        }
        JsonNode required = node.get("required");
        if (required != null) {
            if (!required.isArray()) {
                throw invalid(path + ".required must be an array.");
            }
            for (JsonNode item : required) {
                if (!item.isTextual()) {
                    throw invalid(path + ".required items must be strings.");
                }
                if (properties == null || !properties.isObject()
                        || properties.get(item.asText()) == null) {
                    throw invalid(path + ".required declares undeclared property: " + item);
                }
            }
        }
        JsonNode additional = node.get("additionalProperties");
        if (additional != null && !additional.isBoolean() && !additional.isObject()) {
            throw invalid(path + ".additionalProperties must be boolean or object.");
        }
        JsonNode items = node.get("items");
        if (items != null) {
            if (!items.isObject()) {
                throw invalid(path + ".items must be an object.");
            }
            validateSchemaNode(items, path + ".items", depth + 1);
        }
    }

    // ---------------------------------------------------------------- helpers

    private static JsonNode parseJson(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            throw invalid(field + " is required.");
        }
        try {
            JsonNode node = JSON.readTree(raw);
            if (node == null) {
                throw invalid(field + " must be valid JSON.");
            }
            return node;
        } catch (java.io.IOException ex) {
            throw invalid(field + " is not valid JSON.");
        }
    }

    private static void requireNoSecret(String raw, String field) {
        if (SECRET_LIKE.matcher(raw).find()) {
            throw invalid(field + " must not contain secret-like values.");
        }
    }

    private static void rejectForbiddenKeys(JsonNode node, String path) {
        if (!node.isObject()) {
            return;
        }
        Iterator<String> names = node.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (FORBIDDEN_CONFIG_KEYS.contains(name)) {
                throw invalid(path + " must not contain free " + name
                        + " (use endpointRef / serviceRef).");
            }
            JsonNode child = node.get(name);
            if (child != null && child.isObject()) {
                rejectForbiddenKeys(child, path + "." + name);
            }
        }
    }

    private static void rejectSecretLikeJson(JsonNode node, String path) {
        if (node.isTextual() && SECRET_LIKE.matcher(node.asText()).find()) {
            throw invalid(path + " contains secret-like value.");
        }
        if (node.isObject()) {
            Iterator<String> names = node.fieldNames();
            while (names.hasNext()) {
                String name = names.next();
                rejectSecretLikeJson(node.get(name), path + "." + name);
            }
        } else if (node.isArray()) {
            for (JsonNode item : node) {
                rejectSecretLikeJson(item, path + "[]");
            }
        }
    }

    private static PlatformException invalid(String message) {
        return new PlatformException(ErrorCode.COMMON_SCHEMA_INVALID, 422, message);
    }

    /** 校验失败返回的错误列表（供上层聚合/测试）。 */
    public static Set<String> knownKeywords() {
        return new LinkedHashSet<>(SCHEMA_KEYWORDS);
    }
}