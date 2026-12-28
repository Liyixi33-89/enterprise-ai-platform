package com.example.platform.prompt.api.internal;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.prompt.application.PromptService;
import com.example.platform.prompt.domain.prompt.PromptVersion;
import com.example.platform.security.application.service.ServiceIdentityContext;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Java 内部 API：读取指定 Prompt 版本（供 Python 渲染；DB-004 §2.1）。
 *
 * <p>⚠️ Python 不允许直接访问 ai_prompt / ai_prompt_version 表；只能经本端点读取
 * 「已发布」版本（未发布版本仅管理侧可见）。租户取自服务身份断言。
 * 响应必须 no-store（Prompt 正文可能含业务规则）。
 */
@RestController
@RequestMapping("/internal/v1/prompt-versions")
public class InternalPromptController {

    private final PromptService service;

    public InternalPromptController(PromptService service) {
        this.service = service;
    }

    @GetMapping("/{versionId}")
    public ResponseEntity<Map<String, Object>> getVersion(@PathVariable("versionId") long versionId) {
        long tenantId = ServiceIdentityContext.require().tenantId();
        PromptVersion version;
        try {
            version = service.getVersion(tenantId, versionId);
        } catch (PlatformException ex) {
            if (ErrorCode.COMMON_RESOURCE_NOT_FOUND.equals(ex.code())) {
                throw new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                        "Prompt version not found.");
            }
            throw ex;
        }
        if (!"PUBLISHED".equals(version.status())) {
            // 未发布版本不对执行侧开放（管理侧另有端点）
            throw new PlatformException(ErrorCode.COMMON_RESOURCE_NOT_FOUND, 404,
                    "Prompt version not found.");
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("versionId", String.valueOf(version.id()));
        data.put("promptId", String.valueOf(version.promptId()));
        data.put("version", version.version());
        data.put("templateFormat", version.templateFormat());
        data.put("template", version.templateJson());
        data.put("variables", version.variablesJson());
        data.put("definitionHash", version.definitionHash());
        data.put("status", version.status());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(data);
    }
}