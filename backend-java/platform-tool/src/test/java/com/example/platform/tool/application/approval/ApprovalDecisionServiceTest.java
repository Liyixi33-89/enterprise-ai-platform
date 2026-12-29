package com.example.platform.tool.application.approval;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.tool.domain.approval.ApprovalConsumption;
import com.example.platform.tool.domain.approval.ApprovalDecision;
import com.example.platform.tool.domain.approval.ApprovalRecord;
import com.example.platform.tool.domain.approval.ApprovalRepository;
import com.example.platform.tool.domain.approval.ApprovalStatus;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 审批决策测试（PRD-06 / PRD-07 TOOL-REQ-083~088 / ADR-207 §5）。
 *
 * <p>覆盖：APPROVE → APPROVED、REJECT → REJECTED、禁止自审批（403）、
 * 重复决策（409）、状态非法（非 PENDING → 409）、过期 → EXPIRED(409)、
 * 非法 decision 值（400）、CAS 失败（409）。
 */
class ApprovalDecisionServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T04:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final IdGenerator IDS = () -> 8001L;
    private static final String ARGS_HASH = "a".repeat(64);
    private static final long TENANT = 100001L;
    private static final long REQUESTER = 100002L;
    private static final long APPROVER = 200001L;

    private static final class FakeRepo implements ApprovalRepository {
        ApprovalRecord record;
        final List<ApprovalDecisionInsert> decisions = new ArrayList<>();
        boolean casSucceeds = true;

        @Override
        public Optional<ApprovalRecord> lockById(long tenantId, long approvalId) {
            return Optional.ofNullable(record);
        }

        @Override
        public Optional<ApprovalRecord> findById(long tenantId, long approvalId) {
            return Optional.ofNullable(record);
        }

        @Override
        public java.util.List<ApprovalRecord> listByRun(long tenantId, long runId) {
            return record == null ? java.util.List.of()
                    : java.util.List.of(record);
        }

        @Override
        public void insertApproval(com.example.platform.tool.domain.approval.ApprovalRequestRecord r) {
            record = new ApprovalRecord(r.id(), r.tenantId(), r.approvalCode(), r.runId(),
                    r.taskId(), r.requesterUserId(), r.toolId(), r.toolVersionId(), r.policyId(),
                    r.policyVersion(), r.actionCode(), r.inputHash(), ApprovalStatus.PENDING,
                    r.expiresAt(), 0L);
        }

        @Override
        public Optional<ApprovalConsumption> findConsumptionByApproval(long tenantId, long approvalId) {
            return Optional.empty();
        }

        @Override
        public int casConsume(long tenantId, long approvalId) {
            return 0;
        }

        @Override
        public void insertConsumption(ApprovalConsumptionInsert insertion) {
        }

        @Override
        public int markExpired(long tenantId, long approvalId) {
            if (record != null) {
                record = new ApprovalRecord(record.id(), record.tenantId(), record.approvalCode(),
                        record.runId(), record.taskId(), record.requesterUserId(), record.toolId(),
                        record.toolVersionId(), record.policyId(), record.policyVersion(),
                        record.actionCode(), record.inputHash(), ApprovalStatus.EXPIRED,
                        record.expiresAt(), record.rowVersion() + 1);
            }
            return 1;
        }

        @Override
        public int casDecide(long tenantId, long approvalId, String targetStatus) {
            if (!casSucceeds || record == null || record.status() != ApprovalStatus.PENDING) {
                return 0;
            }
            record = new ApprovalRecord(record.id(), record.tenantId(), record.approvalCode(),
                    record.runId(), record.taskId(), record.requesterUserId(), record.toolId(),
                    record.toolVersionId(), record.policyId(), record.policyVersion(),
                    record.actionCode(), record.inputHash(), ApprovalStatus.valueOf(targetStatus),
                    record.expiresAt(), record.rowVersion() + 1);
            return 1;
        }

        @Override
        public boolean hasDecision(long tenantId, long approvalId, long approverUserId) {
            return decisions.stream().anyMatch(d -> d.approverUserId() == approverUserId
                    && d.approvalRequestId() == approvalId);
        }

        @Override
        public void insertDecision(ApprovalDecisionInsert insertion) {
            decisions.add(insertion);
        }
    }

    private static ApprovalRecord approval(ApprovalStatus status, Instant expiresAt) {
        return new ApprovalRecord(1L, TENANT, "apv-1", 100004L, null, REQUESTER,
                50001L, 50002L, 60001L, 1, "tool.invoke", ARGS_HASH, status, expiresAt, 0L);
    }

    private static ApprovalDecisionService service(FakeRepo repo) {
        return new ApprovalDecisionService(repo, IDS, CLOCK);
    }

    @Test
    void APPROVE将PENDING置为APPROVED并记录决策() {
        FakeRepo repo = new FakeRepo();
        repo.record = approval(ApprovalStatus.PENDING, NOW.plusSeconds(600));

        ApprovalDecisionService.DecisionReceipt receipt = service(repo)
                .decide(TENANT, 1L, APPROVER, new ApprovalDecisionService.DecisionRequest("APPROVE", "ok"));

        assertEquals("APPROVED", receipt.status());
        assertEquals(ApprovalDecision.APPROVE, receipt.decision());
        assertEquals(APPROVER, receipt.approverUserId());
        assertEquals(ApprovalStatus.APPROVED, repo.record.status());
        assertEquals(1, repo.decisions.size());
        assertEquals(APPROVE_DECISION, repo.decisions.get(0).decision());
    }

    private static final String APPROVE_DECISION = ApprovalDecision.APPROVE;

    @Test
    void REJECT将PENDING置为REJECTED() {
        FakeRepo repo = new FakeRepo();
        repo.record = approval(ApprovalStatus.PENDING, NOW.plusSeconds(600));

        ApprovalDecisionService.DecisionReceipt receipt = service(repo)
                .decide(TENANT, 1L, APPROVER, new ApprovalDecisionService.DecisionRequest("REJECT", "no"));
        assertEquals("REJECTED", receipt.status());
        assertEquals(ApprovalStatus.REJECTED, repo.record.status());
    }

    @Test
    void 禁止自审批() {
        FakeRepo repo = new FakeRepo();
        repo.record = approval(ApprovalStatus.PENDING, NOW.plusSeconds(600));
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).decide(TENANT, 1L, REQUESTER,
                        new ApprovalDecisionService.DecisionRequest("APPROVE", "")));
        assertEquals(ErrorCode.APPROVAL_NOT_PERMITTED, ex.code());
        assertEquals(403, ex.httpStatus());
        assertEquals(ApprovalStatus.PENDING, repo.record.status());
    }

    @Test
    void 同一审批人重复决策被拒() {
        FakeRepo repo = new FakeRepo();
        repo.record = approval(ApprovalStatus.PENDING, NOW.plusSeconds(600));
        ApprovalDecisionService svc = service(repo);
        svc.decide(TENANT, 1L, APPROVER, new ApprovalDecisionService.DecisionRequest("APPROVE", ""));
        // 重置为 PENDING 模拟「同一审批人已提交过决策」的重放
        repo.record = approval(ApprovalStatus.PENDING, NOW.plusSeconds(600));

        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.decide(TENANT, 1L, APPROVER,
                        new ApprovalDecisionService.DecisionRequest("REJECT", "")));
        assertEquals(ErrorCode.APPROVAL_DECISION_DUPLICATED, ex.code());
    }

    @Test
    void 非PENDING状态决策被拒() {
        for (ApprovalStatus status : new ApprovalStatus[]{
                ApprovalStatus.APPROVED, ApprovalStatus.REJECTED, ApprovalStatus.CANCELED,
                ApprovalStatus.CONSUMED, ApprovalStatus.EXPIRED}) {
            FakeRepo repo = new FakeRepo();
            repo.record = approval(status, NOW.plusSeconds(600));
            PlatformException ex = assertThrows(PlatformException.class,
                    () -> service(repo).decide(TENANT, 1L, APPROVER,
                            new ApprovalDecisionService.DecisionRequest("APPROVE", "")),
                    "status=" + status);
            assertEquals(ErrorCode.APPROVAL_STATE_INVALID, ex.code());
        }
    }

    @Test
    void 已过期审批决策被拒为APPROVAL_EXPIRED() {
        FakeRepo repo = new FakeRepo();
        repo.record = approval(ApprovalStatus.PENDING, NOW.minusSeconds(1));
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).decide(TENANT, 1L, APPROVER,
                        new ApprovalDecisionService.DecisionRequest("APPROVE", "")));
        assertEquals(ErrorCode.APPROVAL_EXPIRED, ex.code());
        // 过期判定不持久化（异常回滚）；PENDING 保持，下次决策/消费仍会拒绝
        assertEquals(ApprovalStatus.PENDING, repo.record.status());
    }

    @Test
    void 非法decision值被拒为400() {
        FakeRepo repo = new FakeRepo();
        repo.record = approval(ApprovalStatus.PENDING, NOW.plusSeconds(600));
        for (String bad : new String[]{"", "approve_typo", "CONSUME", "MAYBE"}) {
            PlatformException ex = assertThrows(PlatformException.class,
                    () -> service(repo).decide(TENANT, 1L, APPROVER,
                            new ApprovalDecisionService.DecisionRequest(bad, "")));
            assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, ex.code(), "bad=" + bad);
        }
    }

    @Test
    void 审批不存在返回404() {
        FakeRepo repo = new FakeRepo();
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).decide(TENANT, 1L, APPROVER,
                        new ApprovalDecisionService.DecisionRequest("APPROVE", "")));
        assertEquals(ErrorCode.APPROVAL_NOT_FOUND, ex.code());
    }

    @Test
    void CAS失败按状态冲突处理() {
        FakeRepo repo = new FakeRepo();
        repo.record = approval(ApprovalStatus.PENDING, NOW.plusSeconds(600));
        repo.casSucceeds = false;
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).decide(TENANT, 1L, APPROVER,
                        new ApprovalDecisionService.DecisionRequest("APPROVE", "")));
        assertEquals(ErrorCode.APPROVAL_STATE_INVALID, ex.code());
    }

    @Test
    void 审批状态查询() {
        FakeRepo repo = new FakeRepo();
        repo.record = approval(ApprovalStatus.PENDING, NOW.plusSeconds(600));
        assertTrue(service(repo).statusOf(TENANT, 1L).isPresent());
        assertEquals(ApprovalStatus.PENDING, service(repo).statusOf(TENANT, 1L).orElseThrow());
    }
}