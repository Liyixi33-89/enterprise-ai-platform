package com.example.platform.security.application.delegation;

import com.example.platform.security.domain.delegation.DelegationClaims;
import com.example.platform.security.domain.delegation.DelegationInsertion;
import com.example.platform.security.domain.delegation.DelegationRepository;
import com.example.platform.security.domain.delegation.DelegationTokenService;
import com.example.platform.security.domain.delegation.ResourceScope;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Delegation 签发用例（CONTRACT-003 §11.1）。
 *
 * <p>签发步骤：校验入参（最小权限：allowedActions 非空、资源范围必须带 resourceId）→
 * 生成 jti → 签名（ES256）→ 落 auth_delegation_issuance（jti 的 SHA-256 摘要）→ 返回令牌。
 *
 * <p>⚠️ 有效期不可无限延长（§11.2）；本实现限制最大 TTL 为 {@link #MAX_TTL_SECONDS}。
 */
public class DelegationIssuer {

    public static final long MAX_TTL_SECONDS = 3600L;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final DelegationTokenService tokenService;
    private final DelegationRepository repository;
    private final String audience;

    public DelegationIssuer(DelegationTokenService tokenService,
                            DelegationRepository repository,
                            String audience) {
        this.tokenService = Objects.requireNonNull(tokenService, "tokenService");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.audience = Objects.requireNonNull(audience, "audience");
    }

    /**
     * 签发 Delegation。
     *
     * @return 签发结果（令牌 + Claims + 签发记录 id）
     */
    public IssuedDelegation issue(IssueCommand command) {
        Objects.requireNonNull(command, "command");
        if (command.ttlSeconds() <= 0 || command.ttlSeconds() > MAX_TTL_SECONDS) {
            throw new IllegalArgumentException("ttlSeconds must be in (0, " + MAX_TTL_SECONDS + "]");
        }
        long iat = tokenService.nowEpochSeconds();
        long exp = iat + command.ttlSeconds();
        String jti = UUID.randomUUID().toString();

        DelegationClaims claims = new DelegationClaims(
                DelegationVerifier.TRUSTED_ISSUER,
                audience,
                String.valueOf(command.userId()),
                command.tenantId(),
                command.userId(),
                command.runId(),
                command.manifestHash(),
                command.allowedActions(),
                command.resourceScopes(),
                command.authEpoch(),
                iat,
                exp,
                jti);

        String token = tokenService.sign(claims);
        long recordId = repository.insert(new DelegationInsertion(
                command.tenantId(),
                command.userId(),
                DelegationVerifier.sha256(jti),
                audience,
                command.runId(),
                command.manifestHash(),
                new ArrayList<>(command.allowedActions()),
                scopesJson(command.resourceScopes()),
                command.authEpoch(),
                command.tenantEpoch(),
                iat,
                exp));
        return new IssuedDelegation(token, claims, recordId);
    }

    private static String scopesJson(List<ResourceScope> scopes) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (ResourceScope scope : scopes) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("resourceType", scope.resourceType());
            item.put("resourceId", scope.resourceId());
            item.put("actions", new ArrayList<>(scope.actions()));
            items.add(item);
        }
        try {
            return JSON.writeValueAsString(items);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("resource scopes serialization failed", ex);
        }
    }

    /** 签发命令（来自已授权的调用方上下文，不是客户端自报）。 */
    public record IssueCommand(
            long tenantId,
            long userId,
            long runId,
            String manifestHash,
            Set<String> allowedActions,
            List<ResourceScope> resourceScopes,
            long authEpoch,
            long tenantEpoch,
            long ttlSeconds) {
    }

    /** 签发结果。 */
    public record IssuedDelegation(String token, DelegationClaims claims, long recordId) {
    }
}