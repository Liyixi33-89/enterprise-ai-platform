package com.example.platform.inbox.infrastructure;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.inbox.InboxPort;

import java.sql.SQLException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * {@link InboxPort} 的 MyBatis 实现（platform_inbox 唯一写方）。
 */
public class PlatformInboxAdapter implements InboxPort {

    /** 允许的 Inbox 状态（与 DDL ck_platform_inbox_status 一致）。 */
    private static final Set<String> ALLOWED_STATUSES =
            Set.of("RECEIVED", "PROCESSING", "PROCESSED", "RETRY_WAIT", "DEAD", "IGNORED");

    private final PlatformInboxMapper mapper;

    public PlatformInboxAdapter(PlatformInboxMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean registerOnce(InboxInsertion insertion) {
        if (mapper.countByMessageId(insertion.tenantId(), insertion.messageId()) > 0) {
            return false;
        }
        PlatformInboxMapper.InboxRow row = new PlatformInboxMapper.InboxRow();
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
    public Optional<InboxRecord> findByMessageId(long tenantId, UUID messageId) {
        PlatformInboxMapper.InboxRow row = mapper.findByMessageId(tenantId, messageId);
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
        if (status == null || !ALLOWED_STATUSES.contains(status)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "invalid inbox status.");
        }
        mapper.updateStatus(tenantId, messageId, status, errorCode, errorMessage);
    }

    @Override
    public java.util.List<PendingInbox> listPending(int limit) {
        int bounded = Math.max(1, Math.min(limit, 500));
        return mapper.listPending(bounded).stream()
                .map(r -> new PendingInbox(
                        r.getMessageId(),
                        r.getTenantId() == null ? 0L : r.getTenantId(),
                        r.getMessageType(), r.getSchemaVersion(), r.getProducer(),
                        r.getPayloadJson(), r.getPayloadHash(), r.getStatus(),
                        r.getRetryCount() == null ? 0 : r.getRetryCount()))
                .toList();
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
}