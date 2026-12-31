package com.example.platform.bootstrap.config;

import com.example.platform.common.service.ServiceAssertionSigner;
import com.example.platform.evaluation.domain.EvaluationGateway;
import com.example.platform.integration.infrastructure.http.EvaluationApiClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

/**
 * 评测执行网关装配（组合根；M7.1）。
 *
 * <p>把 Python 评测执行调用（integration 的 HTTP 客户端）适配为 evaluation 模块的
 * domain 端口 {@link EvaluationGateway}——避免 module 层跨模块依赖
 * （ModuleDependencyTable 约束：evaluation 只允许依赖 security）。
 */
@Configuration
public class EvaluationWiring {

    @Bean
    public EvaluationGateway evaluationGateway(
            @Value("${platform.python-engine.base-url:http://127.0.0.1:8090}")
            String pythonEngineBaseUrl,
            ServiceAssertionSigner assertionSigner) {
        EvaluationApiClient client = new EvaluationApiClient(pythonEngineBaseUrl, assertionSigner);
        return new EvaluationGateway() {
            @Override
            public Map<String, Object> runEvaluation(long tenantId, Map<String, Object> request) {
                return client.runEvaluation(tenantId, request);
            }

            @Override
            public Map<String, Object> getResults(long tenantId, String jobId) {
                return client.getResults(tenantId, jobId);
            }
        };
    }
}