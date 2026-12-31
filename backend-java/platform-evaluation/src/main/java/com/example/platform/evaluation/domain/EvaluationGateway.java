package com.example.platform.evaluation.domain;

import java.util.Map;

/**
 * 评测执行网关端口（domain 定义；bootstrap 装配 Python HTTP 实现；M7.1）。
 *
 * <p>职责边界（CONTRACT-014 §2）：Java 是评测**治理**中心（数据集/任务/状态投影），
 * Python 是评测**执行**中心（指标计算 + evaluation_result 落库）。
 * 浏览器不得直连 Python；Java 通过内部 API 转发。
 */
public interface EvaluationGateway {

    /** 触发评测执行（POST /internal/v1/evaluations/run）。 */
    Map<String, Object> runEvaluation(long tenantId, Map<String, Object> request);

    /** 查询评测结果（GET /internal/v1/evaluations/{jobId}/results）。 */
    Map<String, Object> getResults(long tenantId, String jobId);
}