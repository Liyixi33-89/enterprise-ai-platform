package com.example.platform.task.application.run;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.outbox.OutboxPort;
import com.example.platform.common.outbox.OutboxPort.OutboxMessage;
import com.example.platform.task.domain.manifest.ManifestRepository;
import com.example.platform.task.domain.run.RunRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Run 创建用例（CONTRACT-008 §3.5；API契约 §2 {@code POST /api/v1/ai/runs}；M2.1）。
 *
 * <p>同一本地事务内完成（Run 和 Task 的创建必须在 Java 本地事务内保证一致性）：
 * <ol>
 *   <li>幂等键校验（tenant + requestId 唯一；同键同内容返回既有 Run，不同内容 → 409）；</li>
 *   <li>生成冻结 Manifest（规范化内容 SHA-256，写入 ai_manifest 不可变）；</li>
 *   <li>插入 platform_task（CREATED）、platform_run、platform_run_projection（ACCEPTED）；</li>
 *   <li>追加 ExecuteRun 命令到 platform_outbox（经 {@link OutboxPort}，与业务同事务）。</li>
 * </ol>
 *
 * <p>幂等键绑定（AI-RULE-API-012）：requestId = hash(tenant + user + action + Idempotency-Key)；
 * 请求内容指纹（agent/workflow 版本、targetId、inputRef、deadlineAt）写入 Manifest 内容，
 * 同键不同内容（指纹不一致）→ 409 COMMON_IDEMPOTENCY_CONFLICT。
 *
 * <p>⚠️ 命令只表达「请执行」；Python 接受/执行/终态由 RunStatusChanged 事件回报。
 * ⚠️ Outbox 经 common 端口写入，不直接操作 platform_outbox 表（ARCH-002 §7.2）。
 */
public class RunCreateService {

    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    private static final String PRODUCER = "java-platform";
    private static final String CONSUMER = "python-ai-engine";
    private static final String MANIFEST_SCHEMA_VERSION = "1.0";
    private static final Duration DEFAULT_DEADLINE = Duration.ofHours(1);

    private final RunRepository runRepository;
    private final ManifestRepository manifestRepository;
    private final OutboxPort outbox;
    private final IdGenerator idGenerator;
    private final Clock clock;
    private final Duration defaultDeadline;

    public RunCreateService(RunRepository runRepository, ManifestRepository manifestRepository,
                            OutboxPort outbox, IdGenerator idGenerator, Clock clock) {
        this(runRepository, manifestRepository, outbox, idGenerator, clock, DEFAULT_DEADLINE);
    }

    public RunCreateService(RunRepository runRepository, ManifestRepository manifestRepository,
                            OutboxPort outbox, IdGenerator idGenerator, Clock clock,
                            Duration defaultDeadline) {
        this.runRepository = Objects.requireNonNull(runRepository, "runRepository");
        this.manifestRepository = Objects.requireNonNull(manifestRepository, "manifestRepository");
        this.outbox = Objects.requireNonNull(outbox, "outbox");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.defaultDeadline = Objects.requireNonNull(defaultDeadline, "defaultDeadline");
    }

    /** 创建结果。 */
    public record CreateResult(long runId, long taskId, String eventsUrl, boolean idempotentHit) {
    }

    /**
     * 创建 Run（幂等）。
     *
     * @param tenantId       租户（来自已认证身份，不接收客户端自报）
     * @param userId         发起用户
     * @param idempotencyKey Idempotency-Key 请求头（必填）
     * @param command        创建命令（agentVersionId / workflowVersionId 二选一）
     */
    @Transactional
    public CreateResult create(long tenantId, long userId, String idempotencyKey,
                               CreateRunCommand command) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 128) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Idempotency-Key is required and <= 128 chars.");
        }
        validate(command);
        String requestId = requestId(tenantId, userId, idempotencyKey.trim());
        String fingerprint = fingerprint(command);

        // 1) 幂等：tenant + requestId；同键同内容返回既有 Run，不同内容 409
        var existing = runRepository.findRunByRequestId(tenantId, requestId);
        if (existing.isPresent()) {
            String stored = storedFingerprint(tenantId, existing.get().runId());
            if (!fingerprint.equals(stored)) {
                throw new PlatformException(ErrorCode.COMMON_IDEMPOTENCY_CONFLICT, 409,
                        "Idempotency-Key reused with different request content.");
            }
            return new CreateResult(existing.get().runId(), existing.get().taskId(),
                    eventsUrl(existing.get().runId()), true);
        }

        Instant now = clock.instant();
        Instant deadline = command.deadlineAt() == null ? now.plus(defaultDeadline) : command.deadlineAt();
        if (!deadline.isAfter(now)) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "deadlineAt must be in the future.");
        }
        long taskId = idGenerator.nextId();
        long runId = idGenerator.nextId();
        long manifestId = idGenerator.nextId();

        String entryType = command.workflowVersionId() != null ? "WORKFLOW" : "AGENT";
        long entryVersionId = command.workflowVersionId() != null
                ? command.workflowVersionId() : command.agentVersionId();

        // 2) 冻结 Manifest（规范化内容 + SHA-256；内容不随执行变化）
        String contentJson = manifestContent(tenantId, runId, entryType, entryVersionId, deadline,
                fingerprint, command.inputRef());
        String manifestHash = sha256(contentJson);

        // 3) Task → Run → Manifest → 初始投影（同事务）
        runRepository.insertTask(new RunRepository.NewTask(
                taskId, tenantId, "task-" + taskId, userId, "AI_EXECUTION", "Run " + runId, "CREATED"));
        runRepository.insertRun(new RunRepository.NewRun(
                runId, tenantId, "run-" + runId, taskId, userId, entryType,
                command.targetId() == null ? entryVersionId : command.targetId(), entryVersionId,
                String.valueOf(manifestId), manifestHash, requestId, deadline));
        runRepository.insertManifest(new RunRepository.NewManifest(
                manifestId, tenantId, runId, manifestHash, MANIFEST_SCHEMA_VERSION,
                contentJson, entryType, entryVersionId, "0".repeat(64), deadline));
        runRepository.insertProjection(new RunRepository.NewProjection(
                idGenerator.nextId(), tenantId, runId, "ACCEPTED", now));

        // 4) 追加 ExecuteRun 命令到 Outbox（与业务同事务提交）
        UUID commandId = UUID.randomUUID();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("commandId", commandId.toString());
        payload.put("runId", String.valueOf(runId));
        payload.put("taskId", String.valueOf(taskId));
        if (command.workflowVersionId() != null) {
            payload.put("workflowVersionId", String.valueOf(command.workflowVersionId()));
        } else {
            payload.put("agentVersionId", String.valueOf(command.agentVersionId()));
        }
        payload.put("manifestId", String.valueOf(manifestId));
        payload.put("manifestHash", manifestHash);
        payload.put("delegationRef", "delegation-ref://run/" + runId);
        payload.put("inputRef", command.inputRef());
        payload.put("deadlineAt", deadline.toString());
        payload.put("schemaVersion", "1.0");

        appendCommand(tenantId, commandId, runId, taskId, manifestHash, now,
                "ExecuteRun", "RUN", "run:" + runId, payload);
        return new CreateResult(runId, taskId, eventsUrl(runId), false);
    }

    /** 读取既有 Run 的 Manifest 内容中的请求指纹（无则空串，视为不匹配）。 */
    private String storedFingerprint(long tenantId, long runId) {
        return manifestRepository.findByRun(tenantId, runId)
                .map(snapshot -> {
                    try {
                        var node = JSON.readTree(snapshot.contentJson());
                        return node.path("request").path("fingerprint").asText("");
                    } catch (Exception ex) {
                        return "";
                    }
                })
                .orElse("");
    }

    /** 幂等键绑定：sha256(tenant + user + action + key)；稳定且不泄露原始 key。 */
    private static String requestId(long tenantId, long userId, String idempotencyKey) {
        return "idem-" + sha256(tenantId + ":" + userId + ":run:create:" + idempotencyKey);
    }

    /** 规范化请求内容指纹（同键不同内容判定依据）。 */
    private static String fingerprint(CreateRunCommand c) {
        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("agentVersionId", c.agentVersionId() == null ? null : String.valueOf(c.agentVersionId()));
        canonical.put("workflowVersionId",
                c.workflowVersionId() == null ? null : String.valueOf(c.workflowVersionId()));
        canonical.put("targetId", c.targetId() == null ? null : String.valueOf(c.targetId()));
        canonical.put("inputRef", c.inputRef());
        canonical.put("deadlineAt", c.deadlineAt() == null ? null : c.deadlineAt().toString());
        try {
            return sha256(JSON.writeValueAsString(canonical));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("cannot serialize request fingerprint", ex);
        }
    }

    /** 写 Outbox 信封（event-envelope.schema.json 字段 + ExecuteRun payload）。 */
    private void appendCommand(long tenantId, UUID commandId, long runId, long taskId,
                               String manifestHash, Instant now, String type, String aggregateType,
                               String aggregateId, Map<String, Object> payload) {
        String payloadJson;
        try {
            payloadJson = JSON.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("cannot serialize command payload", ex);
        }
        String payloadHash = sha256(payloadJson);
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("schemaVersion", "1.0");
        envelope.put("eventId", commandId.toString());
        envelope.put("commandId", commandId.toString());
        envelope.put("producer", PRODUCER);
        envelope.put("type", type);
        envelope.put("tenantId", String.valueOf(tenantId));
        envelope.put("runId", String.valueOf(runId));
        envelope.put("aggregateType", aggregateType);
        envelope.put("aggregateId", aggregateId);
        envelope.put("aggregateVersion", 0);
        envelope.put("manifestHash", manifestHash);
        envelope.put("occurredAt", now.toString());
        envelope.put("payloadHash", payloadHash);
        envelope.put("payload", payload);
        String envelopeJson;
        try {
            envelopeJson = JSON.writeValueAsString(envelope);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("cannot serialize envelope", ex);
        }
        outbox.append(new OutboxMessage(
                commandId, tenantId, type, "COMMAND", "1.0", PRODUCER, CONSUMER,
                aggregateType, aggregateId, null, commandId, commandId, null,
                envelopeJson, sha256(envelopeJson), OutboxPort.TOPIC_COMMANDS,
                String.valueOf(taskId), 5, "PENDING", 0, 20, null, null, null, 0L,
                null, null, now, null));
    }

    private static void validate(CreateRunCommand c) {
        if (c == null) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "request body is required.");
        }
        boolean hasAgent = c.agentVersionId() != null && c.agentVersionId() > 0;
        boolean hasWorkflow = c.workflowVersionId() != null && c.workflowVersionId() > 0;
        if (hasAgent == hasWorkflow) {
            throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                    "Exactly one of agentVersionId / workflowVersionId is required.");
        }
    }

    private static String eventsUrl(long runId) {
        return "/api/v1/ai/runs/" + runId + "/events";
    }

    private static String manifestContent(long tenantId, long runId, String entryType,
                                          long entryVersionId, Instant deadline,
                                          String fingerprint, String inputRef) {
        Map<String, Object> identity = new LinkedHashMap<>();
        identity.put("tenantId", String.valueOf(tenantId));
        identity.put("runId", String.valueOf(runId));
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("type", entryType);
        entry.put("versionId", String.valueOf(entryVersionId));
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("fingerprint", fingerprint);
        request.put("inputRef", inputRef);
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("identity", identity);
        content.put("entry", entry);
        content.put("request", request);
        content.put("deadlineAt", deadline.toString());
        content.put("schemaVersion", MANIFEST_SCHEMA_VERSION);
        try {
            return JSON.writeValueAsString(content);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("cannot serialize manifest", ex);
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    /** 创建 Run 命令（agentVersionId / workflowVersionId 二选一）。 */
    public record CreateRunCommand(
            Long agentVersionId,
            Long workflowVersionId,
            Long targetId,
            String inputRef,
            Instant deadlineAt) {
    }
}