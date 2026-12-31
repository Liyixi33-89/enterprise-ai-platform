package com.example.platform.evaluation.application;

import com.example.platform.common.IdGenerator;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.evaluation.domain.EvaluationDataset;
import com.example.platform.evaluation.domain.EvaluationJob;
import com.example.platform.evaluation.domain.EvaluationRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 评测治理单测（数据集/任务；CONTRACT-014 §5/§6；M7.1）。
 */
class EvaluationServiceTest {

    private static final long TENANT = 800001L;
    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-12-31T02:00:00Z"), ZoneOffset.UTC);
    private static final String HASH = "a".repeat(64);
    private static final String CONFIG =
            "{\"executionMode\":\"MOCK\",\"target\":{\"targetId\":\"agent-1\","
                    + "\"targetVersionId\":\"agent-v3\"}}";

    private static final class FakeRepo implements EvaluationRepository {
        final Map<Long, EvaluationDataset> datasets = new LinkedHashMap<>();
        final Map<Long, EvaluationJob> jobs = new LinkedHashMap<>();

        @Override public long insertDataset(EvaluationDataset d) {
            datasets.put(d.id(), d); return d.id();
        }
        @Override public Optional<EvaluationDataset> findDataset(long t, long id) {
            return Optional.ofNullable(datasets.get(id)).filter(d -> d.tenantId() == t);
        }
        @Override public Optional<EvaluationDataset> findByCodeAndVersion(long t, String c, int v) {
            return datasets.values().stream()
                    .filter(d -> d.tenantId() == t && d.code().equals(c) && d.version() == v)
                    .findFirst();
        }
        @Override public List<EvaluationDataset> listDatasets(long t, int l, int o) {
            return datasets.values().stream().filter(d -> d.tenantId() == t).toList();
        }
        @Override public int publishDataset(long t, long id, long expected) {
            EvaluationDataset d = datasets.get(id);
            if (d == null || d.rowVersion() != expected || !"DRAFT".equals(d.status())) return 0;
            datasets.put(id, new EvaluationDataset(d.id(), d.tenantId(), d.code(), d.version(),
                    d.sampleObjectRef(), d.sourcePolicyJson(), d.aclPolicyJson(), d.hash(),
                    "ACTIVE", d.createdAt(), d.updatedAt(), d.rowVersion() + 1));
            return 1;
        }
        @Override public int archiveDataset(long t, long id, long expected) {
            EvaluationDataset d = datasets.get(id);
            if (d == null || d.rowVersion() != expected || !"ACTIVE".equals(d.status())) return 0;
            datasets.put(id, new EvaluationDataset(d.id(), d.tenantId(), d.code(), d.version(),
                    d.sampleObjectRef(), d.sourcePolicyJson(), d.aclPolicyJson(), d.hash(),
                    "ARCHIVED", d.createdAt(), d.updatedAt(), d.rowVersion() + 1));
            return 1;
        }
        @Override public long insertJob(EvaluationJob j) {
            jobs.put(j.id(), j); return j.id();
        }
        @Override public Optional<EvaluationJob> findJob(long t, long id) {
            return Optional.ofNullable(jobs.get(id)).filter(j -> j.tenantId() == t);
        }
        @Override public List<EvaluationJob> listJobs(long t, int l, int o) {
            return jobs.values().stream().filter(j -> j.tenantId() == t).toList();
        }
        @Override public int transitionJob(long t, long id, String from, String target) {
            EvaluationJob j = jobs.get(id);
            if (j == null || !j.statusProjection().equals(from)) return 0;
            jobs.put(id, new EvaluationJob(j.id(), j.tenantId(), j.taskId(), j.datasetId(),
                    j.datasetVersion(), j.configJson(), target, j.createdAt(), j.updatedAt(),
                    j.rowVersion() + 1));
            return 1;
        }
    }

    private static EvaluationDatasetService datasetService(FakeRepo repo) {
        AtomicLong seq = new AtomicLong(2000L);
        IdGenerator ids = seq::incrementAndGet;
        return new EvaluationDatasetService(repo, ids, CLOCK);
    }

    private static EvaluationJobService jobService(FakeRepo repo) {
        AtomicLong seq = new AtomicLong(3000L);
        IdGenerator ids = seq::incrementAndGet;
        return new EvaluationJobService(repo, ids, CLOCK);
    }

    private static EvaluationDataset createDataset(EvaluationDatasetService svc) {
        return svc.create(TENANT, new EvaluationDatasetService.CreateDatasetCommand(
                "ds-1", "object://samples", null, null, HASH));
    }

    // ---------------------------------------------------------- dataset

    @Test
    void 创建数据集草稿且同code版本自增() {
        FakeRepo repo = new FakeRepo();
        EvaluationDatasetService svc = datasetService(repo);
        EvaluationDataset first = createDataset(svc);
        assertEquals(1, first.version());
        assertEquals("DRAFT", first.status());

        EvaluationDataset second = createDataset(svc);
        assertEquals(2, second.version());
        assertEquals("DRAFT", second.status());
    }

    @Test
    void 非法hash被拒为422() {
        FakeRepo repo = new FakeRepo();
        EvaluationDatasetService svc = datasetService(repo);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.create(TENANT, new EvaluationDatasetService.CreateDatasetCommand(
                        "ds-x", null, null, null, "not-a-hash")));
        assertEquals(ErrorCode.EVAL_DATASET_SCHEMA_INVALID, ex.code());
        assertEquals(422, ex.httpStatus());
    }

    @Test
    void 发布与归档状态机() {
        FakeRepo repo = new FakeRepo();
        EvaluationDatasetService svc = datasetService(repo);
        EvaluationDataset d = createDataset(svc);
        EvaluationDataset active = svc.publish(TENANT, d.id(), 0L);
        assertEquals("ACTIVE", active.status());
        // 再次发布（已非 DRAFT）→ 409
        PlatformException again = assertThrows(PlatformException.class,
                () -> svc.publish(TENANT, d.id(), active.rowVersion()));
        assertEquals(ErrorCode.COMMON_STATE_CONFLICT, again.code());
        EvaluationDataset archived = svc.archive(TENANT, d.id(), active.rowVersion());
        assertEquals("ARCHIVED", archived.status());
    }

    @Test
    void 版本不匹配返回412() {
        FakeRepo repo = new FakeRepo();
        EvaluationDatasetService svc = datasetService(repo);
        EvaluationDataset d = createDataset(svc);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.publish(TENANT, d.id(), 99L));
        assertEquals(ErrorCode.COMMON_VERSION_MISMATCH, ex.code());
    }

    @Test
    void 跨租户不可见返回404() {
        FakeRepo repo = new FakeRepo();
        EvaluationDatasetService svc = datasetService(repo);
        EvaluationDataset d = createDataset(svc);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> svc.get(TENANT + 1, d.id()));
        assertEquals(ErrorCode.EVAL_DATASET_NOT_FOUND, ex.code());
    }

    // -------------------------------------------------------------- job

    @Test
    void 未发布数据集不可创建评测任务() {
        FakeRepo repo = new FakeRepo();
        EvaluationDatasetService dsvc = datasetService(repo);
        EvaluationJobService jsvc = jobService(repo);
        EvaluationDataset d = createDataset(dsvc);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> jsvc.create(TENANT, new EvaluationJobService.CreateJobCommand(
                        d.id(), d.version(), 30001L, CONFIG)));
        assertEquals(ErrorCode.EVAL_DATASET_VERSION_NOT_PUBLISHED, ex.code());
        assertEquals(409, ex.httpStatus());
    }

    @Test
    void 已发布数据集可创建评测任务() {
        FakeRepo repo = new FakeRepo();
        EvaluationDatasetService dsvc = datasetService(repo);
        EvaluationJobService jsvc = jobService(repo);
        EvaluationDataset d = createDataset(dsvc);
        dsvc.publish(TENANT, d.id(), 0L);
        EvaluationJob job = jsvc.create(TENANT, new EvaluationJobService.CreateJobCommand(
                d.id(), d.version(), 30001L, CONFIG));
        assertEquals("CREATED", job.statusProjection());
        assertEquals(d.id(), job.datasetId());
        assertEquals(1, job.datasetVersion());
    }

    @Test
    void 缺少被测对象被拒为EVAL_TARGET_NOT_FOUND() {
        FakeRepo repo = new FakeRepo();
        EvaluationDatasetService dsvc = datasetService(repo);
        EvaluationJobService jsvc = jobService(repo);
        EvaluationDataset d = createDataset(dsvc);
        dsvc.publish(TENANT, d.id(), 0L);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> jsvc.create(TENANT, new EvaluationJobService.CreateJobCommand(
                        d.id(), d.version(), 30001L,
                        "{\"executionMode\":\"MOCK\",\"target\":{}}")));
        assertEquals(ErrorCode.EVAL_TARGET_NOT_FOUND, ex.code());
    }

    @Test
    void 非法执行模式被拒() {
        FakeRepo repo = new FakeRepo();
        EvaluationDatasetService dsvc = datasetService(repo);
        EvaluationJobService jsvc = jobService(repo);
        EvaluationDataset d = createDataset(dsvc);
        dsvc.publish(TENANT, d.id(), 0L);
        PlatformException ex = assertThrows(PlatformException.class,
                () -> jsvc.create(TENANT, new EvaluationJobService.CreateJobCommand(
                        d.id(), d.version(), 30001L,
                        "{\"executionMode\":\"BOGUS\",\"target\":{\"targetId\":\"a\","
                                + "\"targetVersionId\":\"b\"}}")));
        assertEquals(ErrorCode.EVAL_DATASET_SCHEMA_INVALID, ex.code());
    }

    @Test
    void 任务状态迁移与终态唯一() {
        FakeRepo repo = new FakeRepo();
        EvaluationDatasetService dsvc = datasetService(repo);
        EvaluationJobService jsvc = jobService(repo);
        EvaluationDataset d = createDataset(dsvc);
        dsvc.publish(TENANT, d.id(), 0L);
        EvaluationJob job = jsvc.create(TENANT, new EvaluationJobService.CreateJobCommand(
                d.id(), d.version(), 30001L, CONFIG));

        EvaluationJob queued = jsvc.transition(TENANT, job.id(), "CREATED", "QUEUED");
        assertEquals("QUEUED", queued.statusProjection());
        EvaluationJob succeeded = jsvc.transition(TENANT, job.id(), "QUEUED", "SUCCEEDED");
        assertEquals("SUCCEEDED", succeeded.statusProjection());
        // 终态后不可再迁移
        PlatformException ex = assertThrows(PlatformException.class,
                () -> jsvc.transition(TENANT, job.id(), "SUCCEEDED", "RUNNING"));
        assertEquals(ErrorCode.EVAL_JOB_STATE_CONFLICT, ex.code());
    }

    @Test
    void 状态迁移来源不匹配被拒() {
        FakeRepo repo = new FakeRepo();
        EvaluationDatasetService dsvc = datasetService(repo);
        EvaluationJobService jsvc = jobService(repo);
        EvaluationDataset d = createDataset(dsvc);
        dsvc.publish(TENANT, d.id(), 0L);
        EvaluationJob job = jsvc.create(TENANT, new EvaluationJobService.CreateJobCommand(
                d.id(), d.version(), 30001L, CONFIG));
        PlatformException ex = assertThrows(PlatformException.class,
                () -> jsvc.transition(TENANT, job.id(), "RUNNING", "SUCCEEDED"));
        assertEquals(ErrorCode.EVAL_JOB_STATE_CONFLICT, ex.code());
    }

    // --------------------------------------------- 触发执行 / 结果（M7.1 尾口）

    private static final class FakeGateway
            implements com.example.platform.evaluation.domain.EvaluationGateway {
        Map<String, Object> lastRunRequest;
        final Map<String, Object> results = new LinkedHashMap<>();

        @Override public Map<String, Object> runEvaluation(long tenantId,
                                                           Map<String, Object> request) {
            lastRunRequest = new LinkedHashMap<>(request);
            results.put("evaluationJobId", request.get("evaluationJobId"));
            results.put("results", java.util.List.of(
                    Map.of("caseId", "c1", "metric", "recall", "value", 1.0)));
            results.put("summary", Map.of("recall", 1.0));
            return results;
        }

        @Override public Map<String, Object> getResults(long tenantId, String jobId) {
            return Map.of("evaluationJobId", jobId, "results", java.util.List.of());
        }
    }

    @Test
    void 触发执行把样本转发给Python并返回指标() {
        FakeRepo repo = new FakeRepo();
        EvaluationDatasetService dsvc = datasetService(repo);
        EvaluationJobService jsvc = jobService(repo);
        FakeGateway gateway = new FakeGateway();
        jsvc.setGateway(gateway);
        EvaluationDataset d = createDataset(dsvc);
        dsvc.publish(TENANT, d.id(), 0L);
        EvaluationJob job = jsvc.create(TENANT, new EvaluationJobService.CreateJobCommand(
                d.id(), d.version(), 30001L, CONFIG));

        List<Map<String, Object>> samples = List.of(Map.<String, Object>of(
                "caseId", "c1", "sampleType", "RAG_RETRIEVAL",
                "input", Map.of("query", "q"),
                "expected", Map.of("relevantChunkIds", List.of("a")),
                "observed", Map.of("retrievedChunkIds", List.of("a"))));
        Map<String, Object> out = jsvc.run(TENANT, job.id(), samples, null);
        assertEquals(String.valueOf(job.id()), gateway.lastRunRequest.get("evaluationJobId"));
        assertEquals("1.0", gateway.lastRunRequest.get("metricVersion"));
        assertEquals(samples, gateway.lastRunRequest.get("samples"));
        assertEquals(1.0, ((Map<?, ?>) out.get("summary")).get("recall"));
    }

    @Test
    void 终态任务不可再触发执行() {
        FakeRepo repo = new FakeRepo();
        EvaluationDatasetService dsvc = datasetService(repo);
        EvaluationJobService jsvc = jobService(repo);
        jsvc.setGateway(new FakeGateway());
        EvaluationDataset d = createDataset(dsvc);
        dsvc.publish(TENANT, d.id(), 0L);
        EvaluationJob job = jsvc.create(TENANT, new EvaluationJobService.CreateJobCommand(
                d.id(), d.version(), 30001L, CONFIG));
        jsvc.transition(TENANT, job.id(), "CREATED", "QUEUED");
        jsvc.transition(TENANT, job.id(), "QUEUED", "SUCCEEDED");
        PlatformException ex = assertThrows(PlatformException.class,
                () -> jsvc.run(TENANT, job.id(), List.of(), null));
        assertEquals(ErrorCode.EVAL_JOB_STATE_CONFLICT, ex.code());
    }

    @Test
    void 未装配网关时触发执行明确失败() {
        FakeRepo repo = new FakeRepo();
        EvaluationDatasetService dsvc = datasetService(repo);
        EvaluationJobService jsvc = jobService(repo);
        EvaluationDataset d = createDataset(dsvc);
        dsvc.publish(TENANT, d.id(), 0L);
        EvaluationJob job = jsvc.create(TENANT, new EvaluationJobService.CreateJobCommand(
                d.id(), d.version(), 30001L, CONFIG));
        PlatformException ex = assertThrows(PlatformException.class,
                () -> jsvc.run(TENANT, job.id(), List.of(), null));
        assertEquals(ErrorCode.INTERNAL_UNEXPECTED_ERROR, ex.code());
    }
}