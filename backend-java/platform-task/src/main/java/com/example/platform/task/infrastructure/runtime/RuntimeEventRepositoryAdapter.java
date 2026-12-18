package com.example.platform.task.infrastructure.runtime;

import com.example.platform.task.domain.runtime.RuntimeEventRepository;

import java.sql.SQLException;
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
        if (exists(insertion.messageId())) {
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
    public boolean exists(UUID messageId) {
        return mapper.countByMessageId(messageId) > 0;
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