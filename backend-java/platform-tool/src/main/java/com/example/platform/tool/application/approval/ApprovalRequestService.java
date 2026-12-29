package com.example.platform.tool.application.approval;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.tool.domain.approval.ApprovalPolicy;
import com.example.platform.tool.domain.approval.ApprovalPolicyRepository;
import com.example.platform.tool.domain.approval.ApprovalRecord;
import com.example.platform.tool.domain.approval.ApprovalRepository;
import com.example.platform.tool.domain.approval.ApprovalRequestRecord;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 审批申请创建用例（CONTRACT-010 §14.2 `/internal/v1/approvals`；ADR-207 §6/§8.1）。
 *
 * <p>规则：
 * <ul>
 *   <li>审批申请绑定 tenant（服务身份）/ run / requester / toolVersion / action / inputHash / policy；</li>
 *   <li>策略必须存在且已 PUBLISHED（来自 ai_approval_policy）；policy_version 取策略版本；</li>
 *   <li>inputHash 必须为 64 位小写十六进制（sha256 canonical args）；</li>
 *   <li>初始状态 PENDING；expires_at = now + ttlSeconds（默认 600s，上限 3600s）；</li>
 *   <li>approval_code 服务端生成（uuid），approvalId 由 IdGenerator 生成（BIGINT 主键）。</li>
 * </ul>
 */
public class ApprovalRequestService {

    private static final Pattern SHA256 = Pattern.compile("^[0-9a-f]{64}$");
    public static final long DEFAULT_TTL_SECONDS = 600L;
    public static final long MAX_TTL_SECONDS = 3600L;

    private final ApprovalRepository repository;
    private final ApprovalPolicyRepository policyRepository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public ApprovalRequestService(ApprovalRepository repository,
                                  ApprovalPolicyRepository policyRepository,
                                  IdGenerator idGenerator, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.policyRepository = Objects.requireNonNull(policyRepository, "policyRepository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Transactional
    public ApprovalRecord create(long tenantId, CreateApprovalCommand command) {
        validate(command);
        long policyId = parseId(command.policyId(), "policyId");
        ApprovalPolicy policy = policyRepository.findById(tenantId, policyId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Approval policy not found."));
        if (!policy.published()) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Approval policy is not published.");
        }
        long ttl = command.ttlSeconds() == null || command.ttlSeconds() <= 0
                ? DEFAULT_TTL_SECONDS : command.ttlSeconds();
        if (ttl > MAX_TTL_SECONDS) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "ttlSeconds exceeds maximum.");
        }
        Instant expiresAt = clock.instant().plusSeconds(ttl);
        long approvalId = idGenerator.nextId();
        repository.insertApproval(new ApprovalRequestRecord(
                approvalId, tenantId, "apv-" + UUID.randomUUID(),
                parseId(command.runId(), "runId"),
                command.taskId() == null || command.taskId().isBlank()
                        ? null : parseId(command.taskId(), "taskId"),
                parseId(command.requesterUserId(), "requesterUserId"),
                parseId(command.toolId(), "toolId"),
                parseId(command.toolVersionId(), "toolVersionId"),
                policyId, policy.policyVersion(),
                command.resourceScopeJson() == null || command.resourceScopeJson().isBlank()
                        ? "{}" : command.resourceScopeJson(),
                command.actionCode(), command.inputHash(),
                command.requestSummaryJson() == null || command.requestSummaryJson().isBlank()
                        ? "{}" : command.requestSummaryJson(),
                expiresAt));
        return repository.findById(tenantId, approvalId)
                .orElseThrow(() -> new IllegalStateException("inserted approval not found: " + approvalId));
    }

    public Optional<ApprovalRecord> get(long tenantId, long approvalId) {
        return repository.findById(tenantId, approvalId);
    }

    /** 某 Run 下的全部审批（权威状态查询；Python 恢复前查询；M6.2）。 */
    public java.util.List<ApprovalRecord> listByRun(long tenantId, long runId) {
        return repository.listByRun(tenantId, runId);
    }

    private static void validate(CreateApprovalCommand command) {
        if (command.runId() == null || command.runId().isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400, "runId is required.");
        }
        if (command.requesterUserId() == null || command.requesterUserId().isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "requesterUserId is required.");
        }
        if (command.toolId() == null || command.toolId().isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400, "toolId is required.");
        }
        if (command.toolVersionId() == null || command.toolVersionId().isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "toolVersionId is required.");
        }
        if (command.policyId() == null || command.policyId().isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400, "policyId is required.");
        }
        if (command.actionCode() == null || command.actionCode().isBlank()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "actionCode is required.");
        }
        if (command.inputHash() == null || !SHA256.matcher(command.inputHash()).matches()) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "inputHash must be 64 lowercase hex.");
        }
    }

    private static long parseId(String raw, String field) {
        try {
            long value = Long.parseLong(raw);
            if (value <= 0) {
                throw new NumberFormatException("non-positive");
            }
            return value;
        } catch (NumberFormatException ex) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    field + " must be a positive integer string.");
        }
    }

    /** 创建审批命令（内部 API 请求）。 */
    public record CreateApprovalCommand(
            String runId,
            String taskId,
            String requesterUserId,
            String toolId,
            String toolVersionId,
            String policyId,
            String actionCode,
            String inputHash,
            String resourceScopeJson,
            String requestSummaryJson,
            Long ttlSeconds) {
    }
}