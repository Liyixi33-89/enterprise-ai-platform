package com.example.platform.tool.application.approval;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.tool.domain.approval.ApprovalConsumption;
import com.example.platform.tool.domain.approval.ApprovalRecord;
import com.example.platform.tool.domain.approval.ApprovalRepository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * 审批票据一次性 CAS 消费（ADR-207 §16/§17；DB-008 §33；AI-RULE-SEC-012/014）。
 *
 * <p>协议（internal-v1.yaml /approvals/{approvalId}/consume）：
 * <ul>
 *   <li>请求：runId / toolVersionId / userId / action / argsHash / nonce + Idempotency-Key；</li>
 *   <li>绑定校验：tenant / requester(userId) / runId / toolVersionId / action / inputHash(argsHash)；</li>
 *   <li>状态：只有 APPROVED 且未过期可消费；PENDING/REJECTED/EXPIRED/CANCELED → 409 APPROVAL_STATE_INVALID；</li>
 *   <li>过期：expires_at ≤ now → 409 APPROVAL_EXPIRED；</li>
 *   <li>CAS：UPDATE ai_approval SET status='CONSUMED' WHERE status='APPROVED'（影响行数必须为 1）；</li>
 *   <li>幂等：同 Idempotency-Key 重复请求返回**原消费结果**；不同键二次消费 → 409 APPROVAL_ALREADY_CONSUMED。</li>
 * </ul>
 *
 * <p>⚠️ 消费记录与状态更新在同一本地事务提交（DB-008 §33：不得在事务外先签发授权再补写消费记录）。
 */
public class ApprovalConsumeService {

    private final ApprovalRepository repository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public ApprovalConsumeService(ApprovalRepository repository, IdGenerator idGenerator, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * 消费审批票据。
     *
     * @param tenantId       服务端已验证的租户（不来自请求体自报）
     * @param approvalId     审批 ID
     * @param request        消费请求（绑定字段）
     * @param idempotencyKey 幂等键（Idempotency-Key 头）
     */
    @Transactional
    public ConsumeReceipt consume(long tenantId, long approvalId, ConsumeRequest request,
                                  String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Idempotency-Key is required.");
        }

        Optional<ApprovalRecord> recordOpt = repository.lockById(tenantId, approvalId);
        ApprovalRecord record = recordOpt.orElseThrow(() -> new PlatformException(
                ErrorCode.APPROVAL_NOT_FOUND, 404, "Approval not found."));

        // 1) 绑定校验（先于状态判断：被篡改参数即使已消费也不泄露状态）
        if (record.requesterUserId() != request.userId()
                || record.runId() != request.runId()
                || record.toolVersionId() != request.toolVersionId()
                || !record.actionCode().equals(request.action())
                || !record.inputHash().equals(request.argsHash())) {
            throw new PlatformException(ErrorCode.APPROVAL_BINDING_MISMATCH, 409,
                    "Approval binding mismatch.");
        }

        // 2) 幂等：已存在消费记录时按幂等键区分「重放」与「二次消费」
        Optional<ApprovalConsumption> existing = repository.findConsumptionByApproval(tenantId, approvalId);
        if (existing.isPresent()) {
            ApprovalConsumption consumption = existing.get();
            if (idempotencyKey.equals(consumption.consumptionId())) {
                // 同一幂等键重复请求 → 返回原消费结果（不报 ALREADY_CONSUMED）
                return new ConsumeReceipt(approvalId, "CONSUMED", consumption.consumptionId(),
                        consumption.consumedAt(), true);
            }
            throw new PlatformException(ErrorCode.APPROVAL_ALREADY_CONSUMED, 409,
                    "Approval already consumed.");
        }

        // 3) 状态与有效期
        if (!record.approved()) {
            throw new PlatformException(ErrorCode.APPROVAL_STATE_INVALID, 409,
                    "Approval state does not allow this operation.");
        }
        Instant now = clock.instant();
        if (record.expiredAt(now)) {
            repository.markExpired(tenantId, approvalId);
            throw new PlatformException(ErrorCode.APPROVAL_EXPIRED, 409, "Approval expired.");
        }

        // 4) CAS：仅 APPROVED → CONSUMED
        int updated = repository.casConsume(tenantId, approvalId);
        if (updated != 1) {
            throw new PlatformException(ErrorCode.APPROVAL_STATE_INVALID, 409,
                    "Approval state does not allow this operation.");
        }

        // 5) 插入消费记录（同事务）
        long consumptionRowId = idGenerator.nextId();
        try {
            repository.insertConsumption(new ApprovalRepository.ApprovalConsumptionInsert(
                    consumptionRowId, tenantId, approvalId, request.runId(), request.toolVersionId(),
                    request.argsHash(), idempotencyKey));
        } catch (ApprovalRepository.ConsumptionConflictException conflict) {
            // 并发下另一事务先插入 → 按幂等语义返回原结果或 ALREADY_CONSUMED
            Optional<ApprovalConsumption> raced = repository.findConsumptionByApproval(tenantId, approvalId);
            if (raced.isPresent() && idempotencyKey.equals(raced.get().consumptionId())) {
                return new ConsumeReceipt(approvalId, "CONSUMED", raced.get().consumptionId(),
                        raced.get().consumedAt(), true);
            }
            throw new PlatformException(ErrorCode.APPROVAL_ALREADY_CONSUMED, 409,
                    "Approval already consumed.");
        }

        return new ConsumeReceipt(approvalId, "CONSUMED", idempotencyKey, now, false);
    }

    /** 消费请求（字段与契约一致；nonce 仅做非空校验，不作幂等键）。 */
    public record ConsumeRequest(
            long runId,
            long toolVersionId,
            long userId,
            String action,
            String argsHash,
            String nonce) {
    }

    /** 消费回执。 */
    public record ConsumeReceipt(
            long approvalId,
            String status,
            String consumptionId,
            Instant consumedAt,
            boolean idempotentReplay) {
    }
}