package com.example.platform.task.infrastructure.runtime;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.task.domain.runtime.RuntimeEventRepository;

import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;

/**
 * RuntimeEventRepository 的 MyBatis 实现（Infrastructure 层）。
 */
public class RuntimeEventRepositoryAdapter implements RuntimeEventRepository {

    private final RuntimeEventMapper mapper;

    public RuntimeEventRepositoryAdapter(RuntimeEventMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean registerOnce(RuntimeEventInsertion insertion) {
        if (exists(insertion.tenantId(), insertion.messageId())) {
            return false;
        }
        RuntimeEventMapper.RuntimeEventRow row = new RuntimeEventMapper.RuntimeEventRow();
        row.setMessageId(insertion.messageId());
        row.setTenantId(insertion.tenantId());
        row.setMessageType(insertion.messageType());
        row.setSchemaVersion(insertion.schemaVersion());
        row.setProducer(insertion.producer());
        row.setPayloadJson(insertion.payloadJson());
        row.setPayloadHash(insertion.payloadHash());
        try {
            mapper.insert(row);
            return true;
        } catch (RuntimeException ex) {
            if (isUniqueViolation(ex)) {
                // 并发下另一请求先登记 → 幂等返回（已存在）
                return false;
            }
            throw ex;
        }
    }

    @Override
    public boolean exists(long tenantId, UUID messageId) {
        return mapper.countByMessageId(tenantId, messageId) > 0;
    }

    @Override
    public Optional<InboxRecord> findByMessageId(long tenantId, UUID messageId) {
        RuntimeEventMapper.InboxRow row = mapper.findByMessageId(tenantId, messageId);
        if (row == null) {
            return Optional.empty();
        }
        return Optional.of(new InboxRecord(
                row.getMessageId(),
                row.getTenantId() == null ? 0L : row.getTenantId(),
                row.getMessageType(),
                row.getSchemaVersion(),
                row.getProducer(),
                row.getPayloadHash(),
                row.getStatus(),
                row.getRetryCount() == null ? 0 : row.getRetryCount()));
    }

    @Override
    public void updateStatus(long tenantId, UUID messageId, String status, String errorCode,
                             String errorMessage) {
        if (!AllowedStatuses.contains(status)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "invalid inbox status.");
        }
        mapper.updateStatus(tenantId, messageId, status, errorCode, errorMessage);
    }

    private static boolean isUniqueViolation(Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    /** 允许的 Inbox 状态（与 DDL ck_platform_inbox_status 一致）。 */
    private static final class AllowedStatuses {
        private static final java.util.Set<String> VALUES =
                java.util.Set.of("RECEIVED", "PROCESSING", "PROCESSED", "RETRY_WAIT", "DEAD", "IGNORED");

        static boolean contains(String s) {
            return s != null && VALUES.contains(s);
        }
    }
}