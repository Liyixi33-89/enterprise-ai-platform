package com.example.platform.security.infrastructure.service;

import com.example.platform.common.TraceContext;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.application.service.ServiceIdentityContext;
import com.example.platform.security.application.service.ServiceIdentityVerifier;
import com.example.platform.security.domain.service.ServiceIdentity;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 内部 API 服务身份过滤器（/internal/v1/**）。
 *
 * <p>⚠️ 内部 API 不接受浏览器 Bearer，也不接受裸 X-Tenant-Id 头（AI-RULE-SEC-004）；
 * 必须携带 {@code X-Service-Assertion}（HMAC 断言；mTLS 落地前的受控过渡）。
 * 校验失败一律 403 SERVICE_IDENTITY_REJECTED（fail-closed）。
 *
 * <p>通过后把 {@link ServiceIdentity} 写入 {@link ServiceIdentityContext}，请求结束清理。
 */
public class ServiceIdentityFilter extends OncePerRequestFilter {

    private static final String INTERNAL_PREFIX = "/internal/v1/";

    private final ServiceIdentityVerifier verifier;

    public ServiceIdentityFilter(ServiceIdentityVerifier verifier) {
        this.verifier = verifier;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path == null || !path.startsWith(INTERNAL_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String assertion = request.getHeader(ServiceIdentityVerifier.ASSERTION_HEADER);
        try {
            ServiceIdentity identity = verifier.verify(assertion);
            ServiceIdentityContext.set(identity);
            filterChain.doFilter(request, response);
        } catch (PlatformException ex) {
            writeError(response, ex.code(), ex.httpStatus(), ex.getMessage());
        } finally {
            ServiceIdentityContext.clear();
        }
    }

    private static void writeError(HttpServletResponse response, String code, int status, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        String traceId = TraceContext.currentOrGenerate();
        String safeMessage = ErrorCode.SERVICE_IDENTITY_REJECTED.equals(code)
                ? "Service identity rejected." : message;
        response.getWriter().write("{\"error\":{\"code\":\"" + code + "\",\"message\":\""
                + safeMessage + "\",\"details\":{\"errors\":[]}},\"traceId\":\"" + traceId + "\"}");
    }
}