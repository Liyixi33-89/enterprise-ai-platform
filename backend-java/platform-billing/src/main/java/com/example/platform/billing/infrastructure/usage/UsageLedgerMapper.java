package com.example.platform.billing.infrastructure.usage;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * ai_usage_record MyBatis Mapper（Usage 唯一账本；Infrastructure 层）。
 *
 * <p>表所有权：billing（ARCH-002 §7.2）。SQL 全部参数化；所有查询带 tenant_id。
 */
@Mapper
public interface UsageLedgerMapper {

    @Select("SELECT id, tenant_id, usage_code, source_system, source_event_id, source_usage_id, "
            + "run_id, task_id, call_id, attempt_no, usage_type, quantity, unit, usage_status, "
            + "occurred_at, raw_usage_hash, metadata_json::text AS metadata_json "
            + "FROM ai_usage_record "
            + "WHERE tenant_id = #{tenantId} AND call_id = #{callId} AND attempt_no = #{attemptNo}")
    UsageRow findByCallAttempt(@Param("tenantId") long tenantId, @Param("callId") String callId,
                               @Param("attemptNo") int attemptNo);

    @Select("SELECT id, tenant_id, usage_code, source_system, source_event_id, source_usage_id, "
            + "run_id, task_id, call_id, attempt_no, usage_type, quantity, unit, usage_status, "
            + "occurred_at, raw_usage_hash, metadata_json::text AS metadata_json "
            + "FROM ai_usage_record "
            + "WHERE tenant_id = #{tenantId} AND source_system = #{sourceSystem} "
            + "AND source_usage_id = #{sourceUsageId}")
    UsageRow findBySourceUsage(@Param("tenantId") long tenantId,
                               @Param("sourceSystem") String sourceSystem,
                               @Param("sourceUsageId") String sourceUsageId);

    @Select("SELECT id, tenant_id, usage_code, source_system, source_event_id, source_usage_id, "
            + "run_id, task_id, call_id, attempt_no, usage_type, quantity, unit, usage_status, "
            + "occurred_at, raw_usage_hash, metadata_json::text AS metadata_json "
            + "FROM ai_usage_record WHERE tenant_id = #{tenantId} AND id = #{id}")
    UsageRow findById(@Param("tenantId") long tenantId, @Param("id") long id);

    @Select("SELECT u.id, u.tenant_id, u.usage_code, u.source_system, u.source_event_id, "
            + "u.source_usage_id, u.run_id, u.task_id, u.call_id, u.attempt_no, u.usage_type, "
            + "u.quantity, u.unit, u.usage_status, u.occurred_at, u.raw_usage_hash, "
            + "u.metadata_json::text AS metadata_json "
            + "FROM ai_usage_record u WHERE u.tenant_id = #{tenantId} "
            + "AND u.usage_status <> 'CORRECTION_REQUIRED' "
            + "AND NOT EXISTS (SELECT 1 FROM ai_billing_charge c WHERE c.tenant_id = u.tenant_id "
            + "AND c.usage_ledger_id = u.id) ORDER BY u.id LIMIT #{limit}")
    java.util.List<UsageRow> listUnpriced(@Param("tenantId") long tenantId, @Param("limit") int limit);

    @Select("SELECT id, tenant_id, usage_code, source_system, source_event_id, source_usage_id, "
            + "run_id, task_id, call_id, attempt_no, usage_type, quantity, unit, usage_status, "
            + "occurred_at, raw_usage_hash, metadata_json::text AS metadata_json "
            + "FROM ai_usage_record WHERE tenant_id = #{tenantId} ORDER BY id DESC "
            + "LIMIT #{limit} OFFSET #{offset}")
    java.util.List<UsageRow> list(@Param("tenantId") long tenantId, @Param("limit") int limit,
                                  @Param("offset") int offset);

    @Select("SELECT count(*) FROM ai_usage_record WHERE tenant_id = #{tenantId}")
    long count(@Param("tenantId") long tenantId);

    @Select("SELECT count(*) FROM ai_usage_record WHERE tenant_id = #{tenantId} "
            + "AND usage_status = #{usageStatus}")
    long countByStatus(@Param("tenantId") long tenantId, @Param("usageStatus") String usageStatus);

    @Select("SELECT id, tenant_id, usage_code, source_system, source_event_id, source_usage_id, "
            + "run_id, task_id, call_id, attempt_no, usage_type, quantity, unit, usage_status, "
            + "occurred_at, raw_usage_hash, metadata_json::text AS metadata_json "
            + "FROM ai_usage_record WHERE tenant_id = #{tenantId} AND run_id = #{runId} "
            + "ORDER BY occurred_at DESC, id DESC")
    java.util.List<UsageRow> listByRun(@Param("tenantId") long tenantId, @Param("runId") long runId);

    @Insert("INSERT INTO ai_usage_record "
            + "(id, tenant_id, usage_code, source_system, source_event_id, source_usage_id, "
            + "run_id, task_id, call_id, attempt_no, usage_type, quantity, unit, usage_status, "
            + "occurred_at, raw_usage_hash, metadata_json) "
            + "VALUES (#{id}, #{tenantId}, #{usageCode}, #{sourceSystem}, #{sourceEventId}, "
            + "#{sourceUsageId}, #{runId}, #{taskId}, #{callId}, #{attemptNo}, #{usageType}, "
            + "#{quantity}, #{unit}, #{usageStatus}, #{occurredAt}, #{rawUsageHash}, "
            + "CAST(#{metadataJson} AS jsonb))")
    int insert(UsageRow row);

    /** ai_usage_record 行。 */
    class UsageRow {
        private Long id;
        private Long tenantId;
        private String usageCode;
        private String sourceSystem;
        private String sourceEventId;
        private String sourceUsageId;
        private Long runId;
        private Long taskId;
        private String callId;
        private Integer attemptNo;
        private String usageType;
        private BigDecimal quantity;
        private String unit;
        private String usageStatus;
        private Instant occurredAt;
        private String rawUsageHash;
        private String metadataJson;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getUsageCode() { return usageCode; }
        public void setUsageCode(String usageCode) { this.usageCode = usageCode; }
        public String getSourceSystem() { return sourceSystem; }
        public void setSourceSystem(String sourceSystem) { this.sourceSystem = sourceSystem; }
        public String getSourceEventId() { return sourceEventId; }
        public void setSourceEventId(String sourceEventId) { this.sourceEventId = sourceEventId; }
        public String getSourceUsageId() { return sourceUsageId; }
        public void setSourceUsageId(String sourceUsageId) { this.sourceUsageId = sourceUsageId; }
        public Long getRunId() { return runId; }
        public void setRunId(Long runId) { this.runId = runId; }
        public Long getTaskId() { return taskId; }
        public void setTaskId(Long taskId) { this.taskId = taskId; }
        public String getCallId() { return callId; }
        public void setCallId(String callId) { this.callId = callId; }
        public Integer getAttemptNo() { return attemptNo; }
        public void setAttemptNo(Integer attemptNo) { this.attemptNo = attemptNo; }
        public String getUsageType() { return usageType; }
        public void setUsageType(String usageType) { this.usageType = usageType; }
        public BigDecimal getQuantity() { return quantity; }
        public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
        public String getUnit() { return unit; }
        public void setUnit(String unit) { this.unit = unit; }
        public String getUsageStatus() { return usageStatus; }
        public void setUsageStatus(String usageStatus) { this.usageStatus = usageStatus; }
        public Instant getOccurredAt() { return occurredAt; }
        public void setOccurredAt(Instant occurredAt) { this.occurredAt = occurredAt; }
        public String getRawUsageHash() { return rawUsageHash; }
        public void setRawUsageHash(String rawUsageHash) { this.rawUsageHash = rawUsageHash; }
        public String getMetadataJson() { return metadataJson; }
        public void setMetadataJson(String metadataJson) { this.metadataJson = metadataJson; }
    }
}