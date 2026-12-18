package com.example.platform.security.infrastructure.delegation;

import com.example.platform.security.domain.delegation.DelegationInsertion;
import com.example.platform.security.domain.delegation.DelegationRecord;
import com.example.platform.security.domain.delegation.DelegationRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * DelegationRepository 的 MyBatis 实现（Infrastructure 层）。
 */
public class DelegationRepositoryAdapter implements DelegationRepository {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final DelegationMapper mapper;

    public DelegationRepositoryAdapter(DelegationMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public long insert(DelegationInsertion insertion) {
        DelegationMapper.DelegationInsertRow row = new DelegationMapper.DelegationInsertRow();
        row.setTenantId(insertion.tenantId());
        row.setUserId(insertion.userId());
        row.setJtiHash(insertion.jtiHash());
        row.setAudience(insertion.audience());
        row.setRunId(insertion.runId());
        row.setManifestHash(insertion.manifestHash());
        row.setActionsJson(toJson(insertion.actions()));
        row.setResourcesJson(insertion.resourcesJson());
        row.setAuthEpochSnapshot(insertion.authEpochSnapshot());
        row.setTenantEpochSnapshot(insertion.tenantEpochSnapshot());
        row.setIssuedAt(Instant.ofEpochSecond(insertion.issuedAtEpochSeconds()));
        row.setExpiresAt(Instant.ofEpochSecond(insertion.expiresAtEpochSeconds()));
        mapper.insert(row);
        if (row.getId() == null) {
            throw new IllegalStateException("generated delegation id was not returned");
        }
        return row.getId();
    }

    @Override
    public Optional<DelegationRecord> findByJtiHash(byte[] jtiHash) {
        return Optional.ofNullable(mapper.findByJtiHash(jtiHash)).map(row -> new DelegationRecord(
                row.getId() == null ? 0L : row.getId(),
                row.getTenantId() == null ? 0L : row.getTenantId(),
                row.getUserId() == null ? 0L : row.getUserId(),
                row.getAudience(),
                row.getRunId() == null ? 0L : row.getRunId(),
                row.getManifestHash(),
                row.getAuthEpochSnapshot() == null ? 0L : row.getAuthEpochSnapshot(),
                row.getTenantEpochSnapshot() == null ? 0L : row.getTenantEpochSnapshot(),
                row.getIssuedEpoch() == null ? 0L : row.getIssuedEpoch(),
                row.getExpiresEpoch() == null ? 0L : row.getExpiresEpoch(),
                row.getStatus()));
    }

    @Override
    public int revoke(long tenantId, long id, String reason) {
        byte[] jtiHash = mapper.findJtiHash(tenantId, id);
        int updated = mapper.revoke(tenantId, id);
        if (updated == 1 && jtiHash != null && mapper.countRevocation(tenantId, id) == 0) {
            mapper.insertRevocation(tenantId, id, jtiHash, reason,
                    Instant.now().plusSeconds(30L * 24 * 3600));
        }
        return updated;
    }

    @Override
    public boolean isRevoked(long tenantId, long id) {
        return mapper.countRevocation(tenantId, id) > 0;
    }

    private static String toJson(List<String> actions) {
        try {
            return JSON.writeValueAsString(actions == null ? List.of() : actions);
        } catch (JsonProcessingException ex) {
            return "[]";
        }
    }
}