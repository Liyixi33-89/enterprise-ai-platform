package com.example.platform.task.application.manifest;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.task.domain.manifest.ManifestRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 冻结 Manifest 查询用例（CONTRACT-004；ADR-205；internal-v1.yaml
 * {@code GET /internal/v1/runs/{runId}/manifest}）。
 *
 * <p>⚠️ 「不能获取最新替换——返回创建时冻结的那一份」：只按 (tenant_id, run_id) 唯一行读取；
 * 内容 = ai_manifest.content（冻结的配置快照 JSON）+ 关键字段（hash/deadline 预算/入口类型）。
 *
 * <p>⚠️ Manifest 冻结配置、不冻结授权：返回体不包含实时权限/审批状态（由调用方另行做授权检查）。
 */
public class ManifestQueryService {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final ManifestRepository repository;

    public ManifestQueryService(ManifestRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    /**
     * 读取指定 Run 的冻结 Manifest。
     *
     * @throws PlatformException 404 COMMON_RESOURCE_NOT_FOUND（无冻结 Manifest）
     */
    public Map<String, Object> getByRun(long tenantId, long runId) {
        ManifestRepository.ManifestSnapshot snapshot = repository.findByRun(tenantId, runId)
                .orElseThrow(() -> new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Run manifest not found."));
        return toView(snapshot);
    }

    /**
     * 组装返回视图：优先使用 content JSON 的顶层（冻结快照本体），并叠加只读元数据
     * （manifestHash / deadlineAt / entryType / entryVersionId / dependencyCount / dependencyHash）。
     * 若 content 不是对象则返回仅元数据（不臆造内容）。
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> toView(ManifestRepository.ManifestSnapshot snapshot) {
        Map<String, Object> view = new LinkedHashMap<>();
        if (snapshot.contentJson() != null && !snapshot.contentJson().isBlank()) {
            try {
                Object parsed = JSON.readValue(snapshot.contentJson(), Object.class);
                if (parsed instanceof Map<?, ?> map) {
                    view.putAll((Map<String, Object>) map);
                } else {
                    view.put("content", parsed);
                }
            } catch (JsonProcessingException ex) {
                view.put("content", snapshot.contentJson());
            }
        }
        view.put("manifestId", String.valueOf(snapshot.id()));
        view.put("manifestHash", snapshot.manifestHash());
        view.put("manifestSchemaVersion", snapshot.schemaVersion());
        view.put("entryType", snapshot.entryType());
        view.put("entryVersionId", String.valueOf(snapshot.entryVersionId()));
        view.put("dependencyCount", snapshot.dependencyCount());
        view.put("dependencyHash", snapshot.dependencyHash());
        view.put("deadlineAt", snapshot.deadlineAt() == null ? null : snapshot.deadlineAt().toString());
        view.put("createdAt", snapshot.createdAt() == null ? null : snapshot.createdAt().toString());
        return view;
    }
}