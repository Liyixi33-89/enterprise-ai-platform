package com.example.platform.bootstrap.config;

import com.example.platform.common.service.ServiceAssertionSigner;
import com.example.platform.integration.infrastructure.http.PromptRenderApiClient;
import com.example.platform.prompt.domain.prompt.PromptRenderGateway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

/**
 * Prompt 渲染网关装配（组合根；bootstrap 允许横跨模块）。
 *
 * <p>把 Python 渲染调用（integration 的 HTTP 客户端）适配为 prompt 模块的 domain 端口
 * {@link PromptRenderGateway}——避免 module 层跨模块依赖（ModuleDependencyTable 约束）。
 */
@Configuration
public class PromptRenderWiring {

    @Bean
    public PromptRenderGateway promptRenderGateway(
            @Value("${platform.python-engine.base-url:http://127.0.0.1:8090}") String pythonEngineBaseUrl,
            ServiceAssertionSigner assertionSigner) {
        PromptRenderApiClient client = new PromptRenderApiClient(pythonEngineBaseUrl, assertionSigner);
        return new PromptRenderGateway() {
            @Override
            public RenderOutcome render(long tenantId, long versionId, String templateFormat,
                                        String templateJson, String variablesJson,
                                        Map<String, Object> values, Integer tokenBudget) {
                PromptRenderApiClient.RenderOutcome out = client.render(tenantId, versionId,
                        templateFormat, templateJson, variablesJson, values, tokenBudget);
                return new RenderOutcome(out.messagesJson(), out.renderedHash(),
                        out.tokenEstimate(), out.truncated());
            }
        };
    }
}