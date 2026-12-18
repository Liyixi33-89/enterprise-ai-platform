package com.example.platform.tool.application.approval;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.tool.domain.approval.ApprovalPolicy;
import com.example.platform.tool.domain.approval.ApprovalPolicyInsert;
import com.example.platform.tool.domain.approval.ApprovalPolicyRepository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 审批策略用例（DB-008 §6；PRD-07 TOOL-REQ-053/092）。
 *
 * <p>规则：
 * <ul>
 *   <li>策略版本化：新策略 = 同 policy_code 的 maxVersion + 1（DRAFT），不原地修改已发布版本；</li>
 *   <li>发布：DRAFT → PUBLISHED（CAS）；已发布策略只能通过创建新版本变更；</li>
 *   <li>risk_level ∈ LOW/MEDIUM/HIGH/CRITICAL；approval_mode ∈ NONE/SINGLE/MULTI/QUORUM；</li>
 *   <li>策略按租户隔离（租户上下文来自已认证主体）。</li>
 * </ul>
 */
public class ApprovalPolicyService {

    private static final Set<String> RISK_LEVELS = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");
    private static final Set<String> APPROVAL_MODES = Set.of("NONE", "SINGLE", "MULTI", "QUORUM");

    private final ApprovalPolicyRepository repository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public ApprovalPolicyService(ApprovalPolicyRepository repository, IdGenerator idGenerator,
                                 Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Transactional
    public ApprovalPolicy create(long tenantId, CreatePolicyCommand command) {
        validate(command);
        int version = repository.maxVersion(tenantId, command.policyCode()) + 1;
        // ai_approval_policy.id 为 BIGINT PRIMARY KEY（无 Identity）→ 应用层生成
        long id = repository.insert(new ApprovalPolicyInsert(
                idGenerator.nextId(), tenantId, command.policyCode(), command.policyName(), version,
                command.riskLevel(), command.approvalMode(),
                command.approvalConfigJson() == null || command.approvalConfigJson().isBlank()
                        ? "{}" : command.approvalConfigJson(),
                "DRAFT", command.effectiveAt(), command.expiredAt()));
        return repository.findById(tenantId, id)
                .orElseThrow(() -> new IllegalStateException("inserted policy not found: " + id));
    }

    @Transactional
    public ApprovalPolicy publish(long tenantId, long policyId) {
        ApprovalPolicy policy = repository.findById(tenantId, policyId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Approval policy not found."));
        if (!"DRAFT".equals(policy.status())) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Approval policy state does not allow publish.");
        }
        if (repository.updateStatus(tenantId, policyId, "DRAFT", "PUBLISHED") != 1) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Approval policy state does not allow publish.");
        }
        return repository.findById(tenantId, policyId).orElseThrow();
    }

    public List<ApprovalPolicy> list(long tenantId, int page, int size) {
        if (page < 1 || size < 1 || size > 100) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "page must be >= 1 and size in [1,100].");
        }
        return repository.list(tenantId, size, (page - 1) * size);
    }

    public long count(long tenantId) {
        return repository.count(tenantId);
    }

    public ApprovalPolicy get(long tenantId, long policyId) {
        return repository.findById(tenantId, policyId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Approval policy not found."));
    }

    private static void validate(CreatePolicyCommand command) {
        if (command.policyCode() == null || command.policyCode().isBlank()
                || command.policyCode().length() > 100) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "policyCode must be non-blank and <= 100 chars.");
        }
        if (command.policyName() == null || command.policyName().isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "policyName must not be blank.");
        }
        if (command.riskLevel() == null || !RISK_LEVELS.contains(command.riskLevel())) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "riskLevel must be LOW/MEDIUM/HIGH/CRITICAL.");
        }
        if (command.approvalMode() == null || !APPROVAL_MODES.contains(command.approvalMode())) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "approvalMode must be NONE/SINGLE/MULTI/QUORUM.");
        }
        if (command.effectiveAt() != null && command.expiredAt() != null
                && !command.expiredAt().isAfter(command.effectiveAt())) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "expiredAt must be after effectiveAt.");
        }
    }

    /** 创建策略命令。 */
    public record CreatePolicyCommand(
            String policyCode,
            String policyName,
            String riskLevel,
            String approvalMode,
            String approvalConfigJson,
            Instant effectiveAt,
            Instant expiredAt) {
    }
}