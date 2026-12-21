package com.example.platform.billing.infrastructure.budget;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * 预算三表 MyBatis Mapper（ai_budget_account / ai_budget_reservation / ai_budget_settlement）。
 *
 * <p>表所有权：billing（V019）。SQL 全部参数化；所有查询带 tenant_id。
 */
@Mapper
public interface BudgetMapper {

    // ---------------------------------------------------------------- account
    @Insert("INSERT INTO ai_budget_account "
            + "(id, tenant_id, account_code, account_name, scope_type, scope_id, currency, period_type, "
            + "budget_limit, reserved_amount, settled_amount, row_version, status, created_at, updated_at) "
            + "VALUES (#{id}, #{tenantId}, #{accountCode}, #{accountName}, #{scopeType}, #{scopeId}, "
            + "#{currency}, #{periodType}, #{budgetLimit}, #{reservedAmount}, #{settledAmount}, 0, "
            + "'ACTIVE', #{createdAt}, #{updatedAt})")
    int insertAccount(AccountRow row);

    @Select("SELECT id, tenant_id, account_code, account_name, scope_type, scope_id, currency, "
            + "period_type, budget_limit, reserved_amount, settled_amount, row_version, status, "
            + "created_at, updated_at FROM ai_budget_account "
            + "WHERE tenant_id = #{tenantId} AND id = #{id}")
    AccountRow findAccount(@Param("tenantId") long tenantId, @Param("id") long id);

    @Select("SELECT id, tenant_id, account_code, account_name, scope_type, scope_id, currency, "
            + "period_type, budget_limit, reserved_amount, settled_amount, row_version, status, "
            + "created_at, updated_at FROM ai_budget_account "
            + "WHERE tenant_id = #{tenantId} AND account_code = #{accountCode}")
    AccountRow findAccountByCode(@Param("tenantId") long tenantId,
                                 @Param("accountCode") String accountCode);

    @Select("SELECT id, tenant_id, account_code, account_name, scope_type, scope_id, currency, "
            + "period_type, budget_limit, reserved_amount, settled_amount, row_version, status, "
            + "created_at, updated_at FROM ai_budget_account "
            + "WHERE tenant_id = #{tenantId} ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}")
    List<AccountRow> listAccounts(@Param("tenantId") long tenantId, @Param("limit") int limit,
                                  @Param("offset") int offset);

    @Select("SELECT count(*) FROM ai_budget_account WHERE tenant_id = #{tenantId}")
    long countAccounts(@Param("tenantId") long tenantId);

    /**
     * 原子占用：仅当账户 ACTIVE 且 (budget_limit - reserved_amount - settled_amount) >= amount。
     * 单条条件 UPDATE 防并发超额预留（PRD-16 FR-16-009 约束 7）。
     */
    @Update("UPDATE ai_budget_account SET reserved_amount = reserved_amount + #{amount}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{id} AND status = 'ACTIVE' "
            + "AND (budget_limit - reserved_amount - settled_amount) >= #{amount}")
    int reserveAmount(@Param("tenantId") long tenantId, @Param("id") long id,
                      @Param("amount") BigDecimal amount);

    @Update("UPDATE ai_budget_account SET reserved_amount = reserved_amount - #{reservedAmount}, "
            + "settled_amount = settled_amount + #{actualAmount}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{id} "
            + "AND reserved_amount >= #{reservedAmount}")
    int applySettlement(@Param("tenantId") long tenantId, @Param("id") long id,
                        @Param("reservedAmount") BigDecimal reservedAmount,
                        @Param("actualAmount") BigDecimal actualAmount);

    @Update("UPDATE ai_budget_account SET reserved_amount = reserved_amount - #{amount}, "
            + "updated_at = CURRENT_TIMESTAMP, row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{id} AND reserved_amount >= #{amount}")
    int releaseAmount(@Param("tenantId") long tenantId, @Param("id") long id,
                      @Param("amount") BigDecimal amount);

    // ------------------------------------------------------------ reservation
    @Insert("INSERT INTO ai_budget_reservation "
            + "(id, tenant_id, budget_account_id, run_id, user_id, reservation_key, amount, currency, "
            + "status, reserved_at, expires_at) "
            + "VALUES (#{id}, #{tenantId}, #{budgetAccountId}, #{runId}, #{userId}, #{reservationKey}, "
            + "#{amount}, #{currency}, #{status}, #{reservedAt}, #{expiresAt})")
    int insertReservation(ReservationRow row);

    @Select("SELECT id, tenant_id, budget_account_id, run_id, user_id, reservation_key, amount, "
            + "currency, status, reserved_at, expires_at FROM ai_budget_reservation "
            + "WHERE tenant_id = #{tenantId} AND id = #{id}")
    ReservationRow findReservation(@Param("tenantId") long tenantId, @Param("id") long id);

    @Select("SELECT id, tenant_id, budget_account_id, run_id, user_id, reservation_key, amount, "
            + "currency, status, reserved_at, expires_at FROM ai_budget_reservation "
            + "WHERE tenant_id = #{tenantId} AND reservation_key = #{reservationKey}")
    ReservationRow findReservationByKey(@Param("tenantId") long tenantId,
                                        @Param("reservationKey") String reservationKey);

    @Update("UPDATE ai_budget_reservation SET status = #{toStatus}, updated_at = CURRENT_TIMESTAMP, "
            + "row_version = row_version + 1 "
            + "WHERE tenant_id = #{tenantId} AND id = #{id} AND status = #{fromStatus}")
    int markReservation(@Param("tenantId") long tenantId, @Param("id") long id,
                        @Param("fromStatus") String fromStatus, @Param("toStatus") String toStatus);

    @Select("SELECT id, tenant_id, budget_account_id, run_id, user_id, reservation_key, amount, "
            + "currency, status, reserved_at, expires_at FROM ai_budget_reservation "
            + "WHERE tenant_id = #{tenantId} AND budget_account_id = #{accountId} "
            + "ORDER BY id DESC LIMIT #{limit}")
    List<ReservationRow> listReservations(@Param("tenantId") long tenantId,
                                          @Param("accountId") long accountId,
                                          @Param("limit") int limit);

    // ------------------------------------------------------------- settlement
    @Insert("INSERT INTO ai_budget_settlement "
            + "(id, tenant_id, reservation_id, usage_ledger_id, reserved_amount, actual_amount, "
            + "difference_amount, currency, status, settled_at) "
            + "VALUES (#{id}, #{tenantId}, #{reservationId}, #{usageLedgerId}, #{reservedAmount}, "
            + "#{actualAmount}, #{differenceAmount}, #{currency}, #{status}, #{settledAt})")
    int insertSettlement(SettlementRow row);

    @Select("SELECT id, tenant_id, reservation_id, usage_ledger_id, reserved_amount, actual_amount, "
            + "difference_amount, currency, status, settled_at FROM ai_budget_settlement "
            + "WHERE tenant_id = #{tenantId} AND reservation_id = #{reservationId}")
    SettlementRow findSettlementByReservation(@Param("tenantId") long tenantId,
                                              @Param("reservationId") long reservationId);

    /** ai_budget_account 行。 */
    class AccountRow {
        private Long id;
        private Long tenantId;
        private String accountCode;
        private String accountName;
        private String scopeType;
        private Long scopeId;
        private String currency;
        private String periodType;
        private BigDecimal budgetLimit;
        private BigDecimal reservedAmount;
        private BigDecimal settledAmount;
        private Long rowVersion;
        private String status;
        private Instant createdAt;
        private Instant updatedAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public String getAccountCode() { return accountCode; }
        public void setAccountCode(String accountCode) { this.accountCode = accountCode; }
        public String getAccountName() { return accountName; }
        public void setAccountName(String accountName) { this.accountName = accountName; }
        public String getScopeType() { return scopeType; }
        public void setScopeType(String scopeType) { this.scopeType = scopeType; }
        public Long getScopeId() { return scopeId; }
        public void setScopeId(Long scopeId) { this.scopeId = scopeId; }
        public String getCurrency() { return currency; }
        public void setCurrency(String currency) { this.currency = currency; }
        public String getPeriodType() { return periodType; }
        public void setPeriodType(String periodType) { this.periodType = periodType; }
        public BigDecimal getBudgetLimit() { return budgetLimit; }
        public void setBudgetLimit(BigDecimal budgetLimit) { this.budgetLimit = budgetLimit; }
        public BigDecimal getReservedAmount() { return reservedAmount; }
        public void setReservedAmount(BigDecimal reservedAmount) { this.reservedAmount = reservedAmount; }
        public BigDecimal getSettledAmount() { return settledAmount; }
        public void setSettledAmount(BigDecimal settledAmount) { this.settledAmount = settledAmount; }
        public Long getRowVersion() { return rowVersion; }
        public void setRowVersion(Long rowVersion) { this.rowVersion = rowVersion; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Instant getCreatedAt() { return createdAt; }
        public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
        public Instant getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    }

    /** ai_budget_reservation 行。 */
    class ReservationRow {
        private Long id;
        private Long tenantId;
        private Long budgetAccountId;
        private Long runId;
        private Long userId;
        private String reservationKey;
        private BigDecimal amount;
        private String currency;
        private String status;
        private Instant reservedAt;
        private Instant expiresAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getBudgetAccountId() { return budgetAccountId; }
        public void setBudgetAccountId(Long budgetAccountId) { this.budgetAccountId = budgetAccountId; }
        public Long getRunId() { return runId; }
        public void setRunId(Long runId) { this.runId = runId; }
        public Long getUserId() { return userId; }
        public void setUserId(Long userId) { this.userId = userId; }
        public String getReservationKey() { return reservationKey; }
        public void setReservationKey(String reservationKey) { this.reservationKey = reservationKey; }
        public BigDecimal getAmount() { return amount; }
        public void setAmount(BigDecimal amount) { this.amount = amount; }
        public String getCurrency() { return currency; }
        public void setCurrency(String currency) { this.currency = currency; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Instant getReservedAt() { return reservedAt; }
        public void setReservedAt(Instant reservedAt) { this.reservedAt = reservedAt; }
        public Instant getExpiresAt() { return expiresAt; }
        public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }
    }

    /** ai_budget_settlement 行。 */
    class SettlementRow {
        private Long id;
        private Long tenantId;
        private Long reservationId;
        private Long usageLedgerId;
        private BigDecimal reservedAmount;
        private BigDecimal actualAmount;
        private BigDecimal differenceAmount;
        private String currency;
        private String status;
        private Instant settledAt;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getTenantId() { return tenantId; }
        public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
        public Long getReservationId() { return reservationId; }
        public void setReservationId(Long reservationId) { this.reservationId = reservationId; }
        public Long getUsageLedgerId() { return usageLedgerId; }
        public void setUsageLedgerId(Long usageLedgerId) { this.usageLedgerId = usageLedgerId; }
        public BigDecimal getReservedAmount() { return reservedAmount; }
        public void setReservedAmount(BigDecimal reservedAmount) { this.reservedAmount = reservedAmount; }
        public BigDecimal getActualAmount() { return actualAmount; }
        public void setActualAmount(BigDecimal actualAmount) { this.actualAmount = actualAmount; }
        public BigDecimal getDifferenceAmount() { return differenceAmount; }
        public void setDifferenceAmount(BigDecimal differenceAmount) { this.differenceAmount = differenceAmount; }
        public String getCurrency() { return currency; }
        public void setCurrency(String currency) { this.currency = currency; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public Instant getSettledAt() { return settledAt; }
        public void setSettledAt(Instant settledAt) { this.settledAt = settledAt; }
    }
}