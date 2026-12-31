package com.example.platform.evaluation.application;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.evaluation.domain.EvaluationDataset;
import com.example.platform.evaluation.domain.EvaluationRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * 评测数据集用例（CONTRACT-014 §5；M7.1）。
 *
 * <p>规则：
 * <ul>
 *   <li>同一 (code, version) 唯一（重复 → 409）；版本不可变（发布后不得原地修改）；</li>
 *   <li>创建 → DRAFT；发布 DRAFT → ACTIVE；归档 ACTIVE → ARCHIVED；</li>
 *   <li>hash 必须 64 位小写十六进制（内容摘要，用于版本一致性校验）。</li>
 * </ul>
 */
public class EvaluationDatasetService {

    private final EvaluationRepository repository;
    private final IdGenerator idGenerator;
    private final Clock clock;

    public EvaluationDatasetService(EvaluationRepository repository, IdGenerator idGenerator,
                                    Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public record CreateDatasetCommand(String code, String sampleObjectRef, String sourcePolicyJson,
                                       String aclPolicyJson, String hash) {
    }

    public EvaluationDataset create(long tenantId, CreateDatasetCommand command) {
        EvaluationDataset.validateForCreate(command.code(), command.hash());
        int nextVersion = 1;
        // 同 code 已存在 → 版本号自增（需要修改时必须创建新版本，CONTRACT-014 §5.5）
        List<EvaluationDataset> existing = repository.listDatasets(tenantId, 200, 0).stream()
                .filter(d -> d.code().equals(command.code().trim()))
                .toList();
        if (!existing.isEmpty()) {
            nextVersion = existing.stream().mapToInt(EvaluationDataset::version).max().orElse(0) + 1;
        }
        if (repository.findByCodeAndVersion(tenantId, command.code().trim(), nextVersion)
                .isPresent()) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Dataset code and version already exists.");
        }
        Instant now = clock.instant();
        long id = idGenerator.nextId();
        EvaluationDataset created = new EvaluationDataset(id, tenantId, command.code().trim(),
                nextVersion, command.sampleObjectRef(),
                command.sourcePolicyJson() == null || command.sourcePolicyJson().isBlank()
                        ? "{}" : command.sourcePolicyJson(),
                command.aclPolicyJson() == null || command.aclPolicyJson().isBlank()
                        ? "{}" : command.aclPolicyJson(),
                command.hash(), "DRAFT", now, now, 0L);
        repository.insertDataset(created);
        return repository.findDataset(tenantId, id)
                .orElseThrow(() -> new PlatformException(ErrorCode.INTERNAL_UNEXPECTED_ERROR, 500,
                        "Dataset was not persisted."));
    }

    public EvaluationDataset get(long tenantId, long datasetId) {
        return repository.findDataset(tenantId, datasetId)
                .orElseThrow(() -> new PlatformException(ErrorCode.EVAL_DATASET_NOT_FOUND, 404,
                        "Evaluation dataset not found."));
    }

    public List<EvaluationDataset> list(long tenantId, int limit, int offset) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return repository.listDatasets(tenantId, safeLimit, Math.max(0, offset));
    }

    /** 发布（DRAFT → ACTIVE）；只有已发布版本才能用于评测任务（CONTRACT-014 §6.1）。 */
    public EvaluationDataset publish(long tenantId, long datasetId, long expectedRowVersion) {
        EvaluationDataset dataset = get(tenantId, datasetId);
        if (dataset.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Dataset version does not match.");
        }
        if (!"DRAFT".equals(dataset.status())) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Dataset cannot be published in status " + dataset.status());
        }
        if (repository.publishDataset(tenantId, datasetId, expectedRowVersion) == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Dataset version does not match.");
        }
        return get(tenantId, datasetId);
    }

    /** 归档（ACTIVE → ARCHIVED）。 */
    public EvaluationDataset archive(long tenantId, long datasetId, long expectedRowVersion) {
        EvaluationDataset dataset = get(tenantId, datasetId);
        if (dataset.rowVersion() != expectedRowVersion) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Dataset version does not match.");
        }
        if (!"ACTIVE".equals(dataset.status())) {
            throw new PlatformException(ErrorCode.COMMON_STATE_CONFLICT, 409,
                    "Dataset cannot be archived in status " + dataset.status());
        }
        if (repository.archiveDataset(tenantId, datasetId, expectedRowVersion) == 0) {
            throw new PlatformException(ErrorCode.COMMON_VERSION_MISMATCH, 412,
                    "Dataset version does not match.");
        }
        return get(tenantId, datasetId);
    }
}