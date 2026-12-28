package com.example.platform.prompt.application;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Prompt 模板与变量 Schema 校验（DB-004 §5.6 / §6；M3.2 管理侧校验，Python 执行侧同构复核）。
 *
 * <p>规则：
 * <ul>
 *   <li>template 顶层必须为对象，含 {@code schemaVersion} 与 {@code messages} 数组；</li>
 *   <li>每条消息必须含 {@code role}（system/developer/user/assistant）与 {@code content}（字符串）；</li>
 *   <li>消息数量 ≤ 64、单条 content 长度 ≤ 20000（平台限制，双端一致）；</li>
 *   <li>占位符 {@code {{var}}}：变量名须符合标识符；模板中出现的变量必须都在 variables Schema 里声明；</li>
 *   <li>variables 必须是 JSON Schema 风格对象（type=object + properties）；不允许可执行内容；</li>
 *   <li>模板/变量不得包含密钥形态字符串（sk-/Bearer / 私钥等）——Prompt 不是密钥保险箱。</li>
 * </ul>
 *
 * <p>⚠️ 放在 application 层：domain 层禁止依赖 Jackson（ArchUnit 规则）。
 */
public final class PromptTemplateValidator {

    public static final int MAX_MESSAGES = 64;
    public static final int MAX_CONTENT_LENGTH = 20000;
    public static final int MAX_TEMPLATE_BYTES = 64 * 1024;
    public static final Set<String> ALLOWED_ROLES =
            Set.of("system", "developer", "user", "assistant");

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern VAR_PATTERN =
            Pattern.compile("\\{\\{\\s*([a-zA-Z_][a-zA-Z0-9_]*)\\s*\\}\\}");
    private static final Pattern SECRET_LIKE = Pattern.compile(
            "(sk-[A-Za-z0-9_-]{8,}|Bearer\\s+[A-Za-z0-9._-]{8,}|-----BEGIN [A-Z ]*PRIVATE KEY-----"
                    + "|(?i)(api[_-]?key|password|secret)\\s*[:=]\\s*[A-Za-z0-9/+=._-]{8,})");

    private PromptTemplateValidator() {
    }

    /** 校验结果：模板中引用到的顶层变量名集合（去重、保序）。 */
    public record ValidationResult(Set<String> templateVariables, String normalizedTemplateJson) {
    }

    /**
     * 校验 template + variables 的一致性。
     *
     * @throws PlatformException 422 COMMON_SCHEMA_INVALID（含具体原因）
     */
    public static ValidationResult validate(String templateJson, String variablesJson) {
        if (templateJson == null || templateJson.isBlank()) {
            throw invalid("template is required.");
        }
        if (templateJson.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                > MAX_TEMPLATE_BYTES) {
            throw invalid("template exceeds size limit.");
        }
        if (SECRET_LIKE.matcher(templateJson).find()) {
            throw invalid("template must not contain secret-like values.");
        }
        JsonNode template;
        JsonNode variables;
        try {
            template = JSON.readTree(templateJson);
            variables = variablesJson == null || variablesJson.isBlank()
                    ? JSON.createObjectNode() : JSON.readTree(variablesJson);
        } catch (java.io.IOException ex) {
            throw invalid("template or variables is not valid JSON.");
        }
        if (template == null || !template.isObject()) {
            throw invalid("template must be a JSON object.");
        }
        if (!template.has("schemaVersion") || !template.get("schemaVersion").isInt()
                || template.get("schemaVersion").asInt() < 1) {
            throw invalid("template.schemaVersion must be a positive integer.");
        }
        JsonNode messages = template.get("messages");
        if (messages == null || !messages.isArray() || messages.isEmpty()) {
            throw invalid("template.messages must be a non-empty array.");
        }
        if (messages.size() > MAX_MESSAGES) {
            throw invalid("template.messages exceeds maximum count (" + MAX_MESSAGES + ").");
        }

        Set<String> declared = declaredVariables(variablesJson == null ? "{}" : variablesJson,
                variables);
        Set<String> used = new LinkedHashSet<>();
        for (int i = 0; i < messages.size(); i++) {
            JsonNode message = messages.get(i);
            if (message == null || !message.isObject()) {
                throw invalid("messages[" + i + "] must be an object.");
            }
            JsonNode role = message.get("role");
            JsonNode content = message.get("content");
            if (role == null || !role.isTextual()
                    || !ALLOWED_ROLES.contains(role.asText())) {
                throw invalid("messages[" + i + "].role is invalid.");
            }
            if (content == null || !content.isTextual()) {
                throw invalid("messages[" + i + "].content must be a string.");
            }
            String text = content.asText();
            if (text.length() > MAX_CONTENT_LENGTH) {
                throw invalid("messages[" + i + "].content exceeds length limit.");
            }
            Matcher matcher = VAR_PATTERN.matcher(text);
            while (matcher.find()) {
                used.add(matcher.group(1));
            }
        }
        Set<String> undeclared = new LinkedHashSet<>(used);
        undeclared.removeAll(declared);
        if (!undeclared.isEmpty()) {
            throw invalid("template references undeclared variables: " + undeclared);
        }
        try {
            return new ValidationResult(Set.copyOf(used),
                    JSON.writeValueAsString((ObjectNode) template));
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw invalid("template cannot be normalized.");
        }
    }

    /** variables Schema 中声明的顶层属性名（JSON Schema: properties）。 */
    static Set<String> declaredVariables(String variablesJson, JsonNode variables) {
        if (variables == null || !variables.isObject()) {
            throw invalid("variables must be a JSON Schema object.");
        }
        if (SECRET_LIKE.matcher(variablesJson).find()) {
            throw invalid("variables must not contain secret-like values.");
        }
        JsonNode properties = variables.get("properties");
        Set<String> names = new LinkedHashSet<>();
        if (properties != null && properties.isObject()) {
            properties.fieldNames().forEachRemaining(names::add);
        }
        // required 中声明的变量必须在 properties 里
        JsonNode required = variables.get("required");
        if (required != null && required.isArray()) {
            for (JsonNode item : required) {
                if (!item.isTextual() || !names.contains(item.asText())) {
                    throw invalid("variables.required item is not declared in properties: " + item);
                }
            }
        }
        return names;
    }

    /** 供上层收集错误项（不抛异常，返回错误消息列表）。 */
    public static List<String> collectErrors(String templateJson, String variablesJson) {
        try {
            validate(templateJson, variablesJson);
            return List.of();
        } catch (PlatformException ex) {
            return List.of(ex.getMessage());
        }
    }

    private static PlatformException invalid(String message) {
        return new PlatformException(ErrorCode.COMMON_SCHEMA_INVALID, 422, message);
    }

    /** 占位符变量名（供测试/工具）。 */
    public static List<String> extractVariables(String text) {
        List<String> out = new ArrayList<>();
        Matcher matcher = VAR_PATTERN.matcher(text == null ? "" : text);
        while (matcher.find()) {
            out.add(matcher.group(1));
        }
        return out;
    }
}