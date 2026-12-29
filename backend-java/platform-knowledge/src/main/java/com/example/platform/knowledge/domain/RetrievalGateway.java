package com.example.platform.knowledge.domain;

import java.util.Map;

/**
 * 检索代理网关端口（domain 定义；bootstrap 装配 Python 实现的 HTTP 客户端；M4.2）。
 *
 * <p>依据：CONTRACT-012（Java 是授权权威中心，Python 是检索执行中心；浏览器不得直连 Python）。
 * Java 生成 Mandatory Filter 输入（授权文档/版本集合、代次、epoch），Python 只按授权执行检索。
 */
public interface RetrievalGateway {

    /** 执行检索（POST /internal/v1/retrievals）。 */
    Map<String, Object> retrieve(long tenantId, Map<String, Object> request);

    /** 检索记录详情（GET /internal/v1/retrievals/{runId}）。 */
    Map<String, Object> getRetrieval(long tenantId, String retrievalRunId);

    /** 引用补充核验（POST /internal/v1/retrievals/{runId}/verify）。 */
    Map<String, Object> verifyCitations(long tenantId, String retrievalRunId,
                                        java.util.List<Map<String, Object>> citations);
}