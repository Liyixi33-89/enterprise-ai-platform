package com.example.platform.bootstrap.config;

import com.example.platform.common.service.ServiceAssertionSigner;
import com.example.platform.integration.infrastructure.http.RetrievalApiClient;
import com.example.platform.knowledge.domain.KnowledgeRepository;
import com.example.platform.knowledge.domain.RetrievalGateway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Map;

/**
 * 检索网关装配（组合根；bootstrap 允许横跨模块）。
 *
 * <p>把 Python 检索调用（integration 的 HTTP 客户端）适配为 knowledge 模块的 domain 端口
 * {@link RetrievalGateway}——避免 module 层跨模块依赖（ModuleDependencyTable 约束）。
 */
@Configuration
public class RetrievalWiring {

    @Bean
    public RetrievalGateway retrievalGateway(
            @Value("${platform.python-engine.base-url:http://127.0.0.1:8090}") String pythonEngineBaseUrl,
            ServiceAssertionSigner assertionSigner) {
        RetrievalApiClient client = new RetrievalApiClient(pythonEngineBaseUrl, assertionSigner);
        return new RetrievalGateway() {
            @Override
            public Map<String, Object> retrieve(long tenantId, Map<String, Object> request) {
                return client.retrieve(tenantId, request);
            }

            @Override
            public Map<String, Object> getRetrieval(long tenantId, String retrievalRunId) {
                return client.getRetrieval(tenantId, retrievalRunId);
            }

            @Override
            public Map<String, Object> verifyCitations(long tenantId, String retrievalRunId,
                                                       List<Map<String, Object>> citations) {
                return client.verifyCitations(tenantId, retrievalRunId, citations);
            }
        };
    }

    @Bean
    public com.example.platform.knowledge.application.KnowledgeSearchService knowledgeSearchService(
            KnowledgeRepository repository, RetrievalGateway retrievalGateway) {
        return new com.example.platform.knowledge.application.KnowledgeSearchService(
                repository, retrievalGateway);
    }
}