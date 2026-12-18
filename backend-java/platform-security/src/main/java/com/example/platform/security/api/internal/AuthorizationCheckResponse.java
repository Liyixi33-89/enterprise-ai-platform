package com.example.platform.security.api.internal;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * POST /internal/v1/authorizations/check 响应体（SC-004）。
 *
 * <p>字段对齐 contracts/security/authorization-check-response.schema.json：
 * decision / authorizationStatus / evaluatedAt（UTC 毫秒 3 位）/ authEpoch / reasonCode。
 *
 * <p>⚠️ decision 与 authorizationStatus 是两个维度；ALLOW 必须配 AUTHORIZED + AUTHORIZATION_VALID。
 */
public record AuthorizationCheckResponse(
        String decision,
        String authorizationStatus,
        String evaluatedAt,
        long authEpoch,
        String reasonCode) {

    private static final DateTimeFormatter UTC_MILLIS =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    public static AuthorizationCheckResponse of(String decision, String status, Instant evaluatedAt,
                                                long authEpoch, String reasonCode) {
        return new AuthorizationCheckResponse(
                decision, status, UTC_MILLIS.format(evaluatedAt), authEpoch, reasonCode);
    }
}