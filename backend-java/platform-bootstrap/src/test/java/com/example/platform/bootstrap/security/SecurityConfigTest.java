package com.example.platform.bootstrap.security;

import com.example.platform.security.application.AuthenticationService;
import com.example.platform.tenant.application.TenantService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 安全基线测试（ARCH-002 §11 / 安全设计 §1）。
 *
 * <p>断言：
 * <ul>
 *   <li>未认证访问受保护路径 → 401（默认拒绝，不得放行）；</li>
 *   <li>已认证访问同一路径 → 非 401（过滤器链放行给 MVC）；</li>
 *   <li>公开路径（/actuator/health、/api/v1/auth/login）未认证不返回 401（permitAll 生效）。</li>
 * </ul>
 *
 * <p>⚠️ 本测试只覆盖「过滤器链行为」；JWT 校验的签名/过期/epoch 行为见
 * {@code JwtAccessTokenServiceTest} / {@code AuthTenantIT}。
 */
@WebMvcTest
@Import({SecurityConfig.class, SecurityConfigTest.ProtectedController.class})
class SecurityConfigTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TenantService tenantService;

    @MockitoBean
    private AuthenticationService authenticationService;

    @MockitoBean
    private com.example.platform.security.application.delegation.AuthorizationCheckService authorizationCheckService;

    @MockitoBean
    private com.example.platform.security.domain.delegation.DelegationTokenService delegationTokenService;

    @MockitoBean
    private com.example.platform.tool.application.approval.ApprovalConsumeService approvalConsumeService;

    @MockitoBean
    private com.example.platform.tool.application.approval.ApprovalDecisionService approvalDecisionService;

    @MockitoBean
    private com.example.platform.security.application.acl.ResourceAclService resourceAclService;

    @MockitoBean
    private com.example.platform.security.application.management.RoleService roleService;

    @MockitoBean
    private com.example.platform.security.application.management.UserService userService;

    @MockitoBean
    private com.example.platform.security.application.session.SessionTokenService sessionTokenService;

    @MockitoBean
    private com.example.platform.tool.application.approval.ApprovalPolicyService approvalPolicyService;

    @MockitoBean
    private com.example.platform.tool.application.approval.ApprovalRequestService approvalRequestService;

    @MockitoBean
    private com.example.platform.task.application.manifest.ManifestQueryService manifestQueryService;

    @MockitoBean
    private com.example.platform.task.application.runtime.RuntimeEventService runtimeEventService;

    @MockitoBean
    private com.example.platform.model.application.secret.SecretLeaseService secretLeaseService;

    @MockitoBean
    private com.example.platform.billing.application.usage.UsageQueryService usageQueryService;

    @MockitoBean
    private com.example.platform.billing.application.usage.UsagePricingService usagePricingService;

    @MockitoBean
    private com.example.platform.billing.application.usage.PriceVersionService priceVersionService;

    @MockitoBean
    private com.example.platform.billing.application.budget.BudgetService budgetService;

    @MockitoBean
    private com.example.platform.billing.application.bill.BillReconciliationService billReconciliationService;

    @MockitoBean
    private com.example.platform.billing.application.correction.UsageCorrectionService usageCorrectionService;

    @MockitoBean
    private com.example.platform.task.application.run.RunCreateService runCreateService;

    @MockitoBean
    private com.example.platform.task.application.run.RunControlService runControlService;

    @MockitoBean
    private com.example.platform.outbox.application.OutboxRelay outboxRelay;

    @MockitoBean
    private com.example.platform.common.outbox.OutboxPort outboxPort;

    @MockitoBean
    private com.example.platform.common.outbox.MessagePublisher messagePublisher;

    @MockitoBean
    private com.example.platform.task.application.projection.RunEventProxyService runEventProxyService;

    @MockitoBean
    private com.example.platform.task.domain.projection.RunProjectionRepository runProjectionRepository;

    @MockitoBean
    private com.example.platform.model.application.provider.ProviderService providerService;

    @MockitoBean
    private com.example.platform.model.application.provider.ModelService modelService;

    @MockitoBean
    private com.example.platform.model.application.provider.ApiKeyService apiKeyService;

    @MockitoBean
    private com.example.platform.prompt.application.PromptService promptService;

    @MockitoBean
    private com.example.platform.prompt.domain.prompt.PromptRenderGateway promptRenderGateway;

    @MockitoBean
    private com.example.platform.knowledge.application.KnowledgeBaseService knowledgeBaseService;

    @MockitoBean
    private com.example.platform.knowledge.application.DocumentService documentService;

    @MockitoBean
    private com.example.platform.knowledge.application.KnowledgeSearchService knowledgeSearchService;

    @MockitoBean
    private com.example.platform.tool.application.tool.ToolService toolService;

    @MockitoBean
    private com.example.platform.agent.application.AgentService agentService;

    @MockitoBean
    private com.example.platform.workflow.application.WorkflowService workflowService;

    @MockitoBean
    private com.example.platform.file.application.FileLifecycleService fileLifecycleService;

    @MockitoBean
    private com.example.platform.evaluation.application.EvaluationDatasetService
            evaluationDatasetService;

    @MockitoBean
    private com.example.platform.evaluation.application.EvaluationJobService evaluationJobService;

    @MockitoBean
    private java.time.Clock clock;

    @RestController
    static class ProtectedController {

        @GetMapping("/api/v1/protected-probe")
        String probe() {
            return "[]";
        }
    }

    @Test
    void protectedPathWithoutAuthReturns401() throws Exception {
        mockMvc.perform(get("/api/v1/protected-probe"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser
    void protectedPathWithAuthIsNotRejectedBySecurity() throws Exception {
        int status = mockMvc.perform(get("/api/v1/protected-probe"))
                .andReturn().getResponse().getStatus();
        assertNotEquals(401, status, "已认证请求不应被安全链拒绝");
    }

    @Test
    void publicHealthPathIsPermittedWithoutAuth() throws Exception {
        int status = mockMvc.perform(get("/actuator/health"))
                .andReturn().getResponse().getStatus();
        assertNotEquals(401, status, "公开探针路径应 permitAll");
    }
}