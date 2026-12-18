package com.example.platform.task.api.internal;

import com.example.platform.security.application.service.ServiceIdentityContext;
import com.example.platform.task.application.manifest.ManifestQueryService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Java 内部 API：获取 Run 的冻结 Manifest（internal-v1.yaml {@code GET /internal/v1/runs/{runId}/manifest}）。
 *
 * <p>⚠️ 返回创建时冻结的那一份（不提供「最新」替换）；租户取自已验证的服务身份
 * （ServiceIdentityFilter），不取客户端自报。响应 no-store。
 */
@RestController
@RequestMapping("/internal/v1/runs")
public class InternalManifestController {

    private final ManifestQueryService service;

    public InternalManifestController(ManifestQueryService service) {
        this.service = service;
    }

    @GetMapping("/{runId}/manifest")
    public ResponseEntity<Map<String, Object>> getManifest(
            @PathVariable("runId") long runId) {
        long tenantId = ServiceIdentityContext.require().tenantId();
        Map<String, Object> manifest = service.getByRun(tenantId, runId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(manifest);
    }
}