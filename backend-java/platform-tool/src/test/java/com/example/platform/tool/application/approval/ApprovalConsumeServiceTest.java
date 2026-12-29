package com.example.platform.tool.application.approval;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.tool.domain.approval.ApprovalConsumption;
import com.example.platform.tool.domain.approval.ApprovalRecord;
import com.example.platform.tool.domain.approval.ApprovalRepository;
import com.example.platform.tool.domain.approval.ApprovalStatus;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 审批一次性 CAS 消费测试（ADR-207 §16/§17；DB-008 §33；AI-RULE-SEC-012/014）。
 *
 * <p>覆盖：成功消费、绑定不匹配（runId/action/argsHash/userId/toolVersionId）、
 * 状态非法（PENDING/REJECTED/CANCELED）、过期、不同幂等键二次消费 → ALREADY_CONSUMED、
 * 相同幂等键重放返回原结果、CAS 失败（并发）→ STATE_INVALID。
 */
class ApprovalConsumeServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T03:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final String ARGS_HASH = "a".repeat(64);

    /** 内存仓储。 */
    private static final class FakeRepo implements ApprovalRepository {
        ApprovalRecord record;
        ApprovalConsumption consumption;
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
            return Optional.ofNullable(consumption);
        }

        @Override
        public int casConsume(long tenantId, long approvalId) {
            if (!casSucceeds || record == null || record.status() != ApprovalStatus.APPROVED) {
                return 0;
            }
            record = new ApprovalRecord(record.id(), record.tenantId(), record.approvalCode(),
                    record.runId(), record.taskId(), record.requesterUserId(), record.toolId(),
                    record.toolVersionId(), record.policyId(), record.policyVersion(),
                    record.actionCode(), record.inputHash(), ApprovalStatus.CONSUMED,
                    record.expiresAt(), record.rowVersion() + 1);
            return 1;
        }

        @Override
        public void insertConsumption(ApprovalConsumptionInsert insertion) {
            consumption = new ApprovalConsumption(insertion.id(), insertion.tenantId(),
                    insertion.approvalRequestId(), insertion.runId(), insertion.toolVersionId(),
                    insertion.inputHash(), insertion.consumptionId(), NOW);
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
            return 0;
        }

        @Override
        public boolean hasDecision(long tenantId, long approvalId, long approverUserId) {
            return false;
        }

        @Override
        public void insertDecision(ApprovalDecisionInsert insertion) {
        }
    }

    private static final IdGenerator IDS = () -> 9001L;

    private static ApprovalRecord approval(ApprovalStatus status, Instant expiresAt) {
        return new ApprovalRecord(1L, 100001L, "apv-1", 100004L, null, 100002L,
                50001L, 50002L, 60001L, 1, "tool.invoke", ARGS_HASH, status, expiresAt, 0L);
    }

    private static ApprovalConsumeService.ConsumeRequest req(String action, String argsHash,
                                                              long runId, long userId, long toolVersion) {
        return new ApprovalConsumeService.ConsumeRequest(runId, toolVersion, userId, action, argsHash,
                "nonce-12345678");
    }

    private static ApprovalConsumeService service(FakeRepo repo) {
        return new ApprovalConsumeService(repo, IDS, CLOCK);
    }

    @Test
    void 合法请求消费成功并落消费记录() {
        FakeRepo repo = new FakeRepo();
        repo.record = approval(ApprovalStatus.APPROVED, NOW.plusSeconds(600));

        ApprovalConsumeService.ConsumeReceipt receipt = service(repo).consume(
                100001L, 1L, req("tool.invoke", ARGS_HASH, 100004L, 100002L, 50002L), "idem-1");

        assertEquals("CONSUMED", receipt.status());
        assertFalse(receipt.idempotentReplay());
        assertEquals(1L, receipt.approvalId());
        assertEquals(ApprovalStatus.CONSUMED, repo.record.status());
        assertEquals("idem-1", repo.consumption.consumptionId());
        assertEquals(ARGS_HASH, repo.consumption.inputHash());
    }

    @Test
    void 绑定不匹配被拒为APPROVAL_BINDING_MISMATCH() {
        FakeRepo repo = new FakeRepo();
        repo.record = approval(ApprovalStatus.APPROVED, NOW.plusSeconds(600));
        ApprovalConsumeService svc = service(repo);

        // action 不一致
        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.consume(100001L, 1L, req("tool.other", ARGS_HASH, 100004L, 100002L, 50002L), "k"));
        assertEquals(ErrorCode.APPROVAL_BINDING_MISMATCH, ex.code());
        // argsHash 不一致（参数被篡改）
        ex = assertThrows(PlatformException.class,
                () -> svc.consume(100001L, 1L, req("tool.invoke", "b".repeat(64), 100004L, 100002L, 50002L), "k"));
        assertEquals(ErrorCode.APPROVAL_BINDING_MISMATCH, ex.code());
        // runId 不一致
        ex = assertThrows(PlatformException.class,
                () -> svc.consume(100001L, 1L, req("tool.invoke", ARGS_HASH, 100099L, 100002L, 50002L), "k"));
        assertEquals(ErrorCode.APPROVAL_BINDING_MISMATCH, ex.code());
        // userId 不一致
        ex = assertThrows(PlatformException.class,
                () -> svc.consume(100001L, 1L, req("tool.invoke", ARGS_HASH, 100004L, 100099L, 50002L), "k"));
        assertEquals(ErrorCode.APPROVAL_BINDING_MISMATCH, ex.code());
        // toolVersionId 不一致
        ex = assertThrows(PlatformException.class,
                () -> svc.consume(100001L, 1L, req("tool.invoke", ARGS_HASH, 100004L, 100002L, 50099L), "k"));
        assertEquals(ErrorCode.APPROVAL_BINDING_MISMATCH, ex.code());
        // 未消费
        assertEquals(ApprovalStatus.APPROVED, repo.record.status());
    }

    @Test
    void 非APPROVED状态被拒为APPROVAL_STATE_INVALID() {
        for (ApprovalStatus status : new ApprovalStatus[]{
                ApprovalStatus.PENDING, ApprovalStatus.REJECTED, ApprovalStatus.CANCELED}) {
            FakeRepo repo = new FakeRepo();
            repo.record = approval(status, NOW.plusSeconds(600));
            PlatformException ex = assertThrows(PlatformException.class,
                    () -> service(repo).consume(100001L, 1L,
                            req("tool.invoke", ARGS_HASH, 100004L, 100002L, 50002L), "k"));
            assertEquals(ErrorCode.APPROVAL_STATE_INVALID, ex.code(), "status=" + status);
        }
    }

    @Test
    void 已过期被拒为APPROVAL_EXPIRED() {
        FakeRepo repo = new FakeRepo();
        repo.record = approval(ApprovalStatus.APPROVED, NOW.minusSeconds(1));
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).consume(100001L, 1L,
                        req("tool.invoke", ARGS_HASH, 100004L, 100002L, 50002L), "k"));
        assertEquals(ErrorCode.APPROVAL_EXPIRED, ex.code());
        // 过期判定不持久化（异常回滚）；状态保持 APPROVED，下次消费仍会拒绝
        assertEquals(ApprovalStatus.APPROVED, repo.record.status());
    }

    @Test
    void 不同幂等键二次消费被拒为ALREADY_CONSUMED() {
        FakeRepo repo = new FakeRepo();
        repo.record = approval(ApprovalStatus.APPROVED, NOW.plusSeconds(600));
        ApprovalConsumeService svc = service(repo);
        svc.consume(100001L, 1L, req("tool.invoke", ARGS_HASH, 100004L, 100002L, 50002L), "idem-1");

        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.consume(100001L, 1L, req("tool.invoke", ARGS_HASH, 100004L, 100002L, 50002L), "idem-2"));
        assertEquals(ErrorCode.APPROVAL_ALREADY_CONSUMED, ex.code());
    }

    @Test
    void 相同幂等键重放返回原消费结果() {
        FakeRepo repo = new FakeRepo();
        repo.record = approval(ApprovalStatus.APPROVED, NOW.plusSeconds(600));
        ApprovalConsumeService svc = service(repo);
        var first = svc.consume(100001L, 1L, req("tool.invoke", ARGS_HASH, 100004L, 100002L, 50002L), "idem-1");
        var replay = svc.consume(100001L, 1L, req("tool.invoke", ARGS_HASH, 100004L, 100002L, 50002L), "idem-1");

        assertEquals("CONSUMED", replay.status());
        assertTrue(replay.idempotentReplay(), "同键重放应标记幂等重放");
        assertEquals(first.consumptionId(), replay.consumptionId());
    }

    @Test
    void 审批不存在返回404() {
        FakeRepo repo = new FakeRepo();
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).consume(100001L, 1L,
                        req("tool.invoke", ARGS_HASH, 100004L, 100002L, 50002L), "k"));
        assertEquals(ErrorCode.APPROVAL_NOT_FOUND, ex.code());
        assertEquals(404, ex.httpStatus());
    }

    @Test
    void 缺少幂等键返回400() {
        FakeRepo repo = new FakeRepo();
        repo.record = approval(ApprovalStatus.APPROVED, NOW.plusSeconds(600));
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).consume(100001L, 1L,
                        req("tool.invoke", ARGS_HASH, 100004L, 100002L, 50002L), " "));
        assertEquals(ErrorCode.COMMON_INVALID_ARGUMENT, ex.code());
    }

    @Test
    void CAS失败按状态冲突处理() {
        FakeRepo repo = new FakeRepo();
        repo.record = approval(ApprovalStatus.APPROVED, NOW.plusSeconds(600));
        repo.casSucceeds = false;
        PlatformException ex = assertThrows(PlatformException.class,
                () -> service(repo).consume(100001L, 1L,
                        req("tool.invoke", ARGS_HASH, 100004L, 100002L, 50002L), "idem-1"));
        assertEquals(ErrorCode.APPROVAL_STATE_INVALID, ex.code());
    }
}