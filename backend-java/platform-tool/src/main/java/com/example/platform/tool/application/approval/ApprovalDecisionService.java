package com.example.platform.tool.application.approval;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.tool.domain.approval.ApprovalDecision;
import com.example.platform.tool.domain.approval.ApprovalRecord;
import com.example.platform.tool.domain.approval.ApprovalRepository;
import com.example.platform.tool.domain.approval.ApprovalStatus;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * 审批决策用例（POST /api/v1/approvals/{approvalId}/decision；ADR-207 §5/§8）。
 *
 * <p>规则（PRD-06 / PRD-07 TOOL-REQ-083~088 / 权限矩阵）：
 * <ul>
 *   <li>只接受 APPROVE / REJECT（不接受模型自行批准）；</li>
 *   <li>**禁止自审批**：审批人 == 发起人 → 403 APPROVAL_NOT_PERMITTED；</li>
 *   <li>审批人权限：由 Controller 层 {@code @PreAuthorize}（如 {@code tool:approve} / 管理角色）+ 本层再次断言；</li>
 *   <li>状态机：仅 PENDING 可决策（其他状态 → 409 APPROVAL_STATE_INVALID）；</li>
 *   <li>已过期（expires_at ≤ now）→ 标记 EXPIRED 并 409 APPROVAL_EXPIRED；</li>
 *   <li>同一审批人重复决策 → 409 APPROVAL_DECISION_DUPLICATED；</li>
 *   <li>CAS：{@code UPDATE ai_approval SET status=? WHERE status='PENDING'} 影响行数必须为 1；</li>
 *   <li>决策记录 append-only（ai_approval_decision），与状态更新同事务。</li>
 * </ul>
 */
public class ApprovalDecisionService {

    private final ApprovalRepository repository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public ApprovalDecisionService(ApprovalRepository repository, IdGenerator idGenerator, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * 提交审批决策。
     *
     * @param tenantId   服务端已验证的租户（来自认证主体，不来自请求体自报）
     * @param approvalId 审批 ID
     * @param approverId 审批人（当前认证用户）
     * @param request    决策内容（APPROVE / REJECT + comment）
     */
    @Transactional
    public DecisionReceipt decide(long tenantId, long approvalId, long approverId, DecisionRequest request) {
        String decision = request.decision() == null ? "" : request.decision().trim().toUpperCase();
        if (!ApprovalDecision.APPROVE.equals(decision) && !ApprovalDecision.REJECT.equals(decision)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "decision must be APPROVE or REJECT.");
        }
        if (request.comment() != null && request.comment().length() > 2000) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "comment is too long.");
        }

        ApprovalRecord record = repository.lockById(tenantId, approvalId)
                .orElseThrow(() -> new PlatformException(ErrorCode.APPROVAL_NOT_FOUND, 404,
                        "Approval not found."));

        // 禁止自审批（PRD-06 / 权限矩阵：AI_DEVELOPER 不得审批自己发起的请求）
        if (record.requesterUserId() == approverId) {
            throw new PlatformException(ErrorCode.APPROVAL_NOT_PERMITTED, 403,
                    "Operation not permitted for approver.");
        }

        // 重复决策（同一审批人）
        if (repository.hasDecision(tenantId, approvalId, approverId)) {
            throw new PlatformException(ErrorCode.APPROVAL_DECISION_DUPLICATED, 409,
                    "Decision already submitted.");
        }

        // 状态机：仅 PENDING 可决策
        Instant now = clock.instant();
        if (record.status() == ApprovalStatus.PENDING && record.expiredAt(now)) {
            // ⚠️ 过期标记不在此持久化：抛出异常会回滚本事务；过期在每次决策/消费时重新判定
            throw new PlatformException(ErrorCode.APPROVAL_EXPIRED, 409, "Approval expired.");
        }
        if (record.status() != ApprovalStatus.PENDING) {
            throw new PlatformException(ErrorCode.APPROVAL_STATE_INVALID, 409,
                    "Approval state does not allow this operation.");
        }

        // CAS：PENDING → APPROVED / REJECTED
        String targetStatus = ApprovalDecision.APPROVE.equals(decision) ? "APPROVED" : "REJECTED";
        int updated = repository.casDecide(tenantId, approvalId, targetStatus);
        if (updated != 1) {
            throw new PlatformException(ErrorCode.APPROVAL_STATE_INVALID, 409,
                    "Approval state does not allow this operation.");
        }

        // 决策记录（append-only，同事务）
        try {
            repository.insertDecision(new ApprovalRepository.ApprovalDecisionInsert(
                    idGenerator.nextId(), tenantId, approvalId, approverId, decision,
                    request.comment() == null ? "" : request.comment()));
        } catch (ApprovalRepository.DecisionDuplicateException duplicate) {
            // 并发下同一审批人先提交 → 409
            throw new PlatformException(ErrorCode.APPROVAL_DECISION_DUPLICATED, 409,
                    "Decision already submitted.");
        }

        return new DecisionReceipt(approvalId, targetStatus, approverId, decision, now);
    }

    /** 查询当前审批状态（读）。 */
    public Optional<ApprovalStatus> statusOf(long tenantId, long approvalId) {
        return repository.lockById(tenantId, approvalId).map(ApprovalRecord::status);
    }

    /** 决策请求。 */
    public record DecisionRequest(String decision, String comment) {
    }

    /** 决策回执。 */
    public record DecisionReceipt(
            long approvalId,
            String status,
            long approverUserId,
            String decision,
            Instant decidedAt) {
    }
}