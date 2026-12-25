package com.example.platform.model.domain.provider;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;

import java.time.Instant;
import java.util.Set;

/**
 * Provider 配置聚合（DB-003 §3 / CONTRACT-013 §3.1；M3.1）。
 *
 * <p>⚠️ 表：{@code ai_provider_config}（model 模块拥有）。
 * 状态机：DRAFT → ACTIVE → DISABLED → DELETED；ERROR 为运行标记。
 * 创建默认 DRAFT，显式启用才 ACTIVE（Python 只能使用 ACTIVE Provider 的密钥）。
 * ⚠️ baseUrl 不得指向内网/元数据地址（SSRF 出口策略；由 egress_policy 记录）。
 */
public record ProviderConfig(
        long id,
        long tenantId,
        String code,
        String name,
        String providerType,
        String baseUrl,
        String apiProtocol,
        String authType,
        String connectionConfigJson,
        String egressPolicyJson,
        String timeoutConfigJson,
        String status,
        String description,
        Instant createdAt,
        Instant updatedAt,
        long rowVersion) {

    public static final Set<String> PROVIDER_TYPES = Set.of(
            "OPENAI_COMPATIBLE", "ANTHROPIC_COMPATIBLE", "GOOGLE_COMPATIBLE",
            "AZURE_OPENAI", "LOCAL", "CUSTOM");
    public static final Set<String> API_PROTOCOLS = Set.of(
            "OPENAI", "ANTHROPIC", "GOOGLE", "CUSTOM");
    public static final Set<String> AUTH_TYPES = Set.of(
            "API_KEY", "BEARER", "OAUTH", "NONE");
    public static final Set<String> STATUSES = Set.of(
            "DRAFT", "ACTIVE", "DISABLED", "ERROR", "DELETED");

    public static void validateForCreate(String providerType, String apiProtocol, String authType) {
        if (providerType == null || !PROVIDER_TYPES.contains(providerType)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "providerType is not supported.");
        }
        if (apiProtocol == null || !API_PROTOCOLS.contains(apiProtocol)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "apiProtocol is not supported.");
        }
        if (authType == null || !AUTH_TYPES.contains(authType)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "authType is not supported.");
        }
    }

    /** 出站 URL 校验（SSRF 出口策略第一道；不允许私网/链路本地/回环地址）。 */
    public static void validateBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return;
        }
        java.net.URI uri;
        try {
            uri = java.net.URI.create(baseUrl.trim());
        } catch (IllegalArgumentException ex) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "baseUrl is not a valid URI.");
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equals("https") || scheme.equals("http"))) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "baseUrl must be http(s).");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "baseUrl host is required.");
        }
        String lower = host.toLowerCase();
        boolean loopbackOrLinkLocal = lower.equals("localhost") || lower.equals("::1")
                || lower.startsWith("127.") || lower.startsWith("169.254.")
                || lower.startsWith("10.") || lower.startsWith("192.168.")
                || lower.matches("172\\.(1[6-9]|2[0-9]|3[01])\\..*");
        if (loopbackOrLinkLocal) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "baseUrl must not target private/loopback addresses.");
        }
    }
}