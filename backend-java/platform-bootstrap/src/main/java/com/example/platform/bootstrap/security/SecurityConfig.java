package com.example.platform.bootstrap.security;

import com.example.platform.security.application.AuthenticationService;
import com.example.platform.security.domain.AccessTokenService;
import com.example.platform.security.infrastructure.JwtAuthenticationFilter;
import com.example.platform.security.infrastructure.service.ServiceIdentityFilter;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Spring Security 配置（JWT 无状态认证）。
 *
 * <p>设计依据：ARCH-002 §11「身份认证与授权」；安全设计 §1「浏览器→Java 公网」。
 *
 * <p>硬边界：
 * <ul>
 *   <li>无状态（STATELESS）——不建立 HTTP Session（Bearer 存浏览器内存）；</li>
 *   <li>默认拒绝任何未认证请求（authenticated()）；</li>
 *   <li>公开端点：健康探针、OpenAPI 文档、{@code POST /api/v1/auth/login}；</li>
 *   <li>Bearer JWT 过滤器：校验签名/有效期/issuer/audience/用户状态/租户状态/authEpoch，
 *       成功后 principal = {@code SecurityPrincipal}、authorities = 当前权限码；</li>
 *   <li>未认证 → 401；已认证但无权限（@PreAuthorize）→ 403；</li>
 *   <li>方法级授权：{@code @PreAuthorize("hasAuthority('tenant:create')")} 等。</li>
 * </ul>
 *
 * <p>⚠️ 不信任客户端自报 tenantId / X-User-Id / X-Tenant-Id 头（AI-RULE-SEC-004）。
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    /** 无需认证即可访问的端点（健康探针、文档、登录）。 */
    private static final String[] PUBLIC_PATHS = {
            "/actuator/health",
            "/actuator/info",
            "/v3/api-docs/**",
            "/swagger-ui/**",
            "/swagger-ui.html",
            "/api/v1/auth/login",
            "/api/v1/auth/refresh"
    };

    /** 内部 API（仅服务身份断言；不走浏览器 JWT）。 */
    private static final String INTERNAL_PATHS = "/internal/v1/**";

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            ObjectProvider<AccessTokenService> tokenServiceProvider,
            ObjectProvider<AuthenticationService> authenticationServiceProvider,
            ObjectProvider<ServiceIdentityFilter> serviceIdentityFilterProvider) throws Exception {
        AccessTokenService tokenService = tokenServiceProvider.getIfAvailable();
        AuthenticationService authenticationService = authenticationServiceProvider.getIfAvailable();
        if (tokenService != null && authenticationService != null) {
            http.addFilterBefore(new JwtAuthenticationFilter(tokenService, authenticationService),
                    UsernamePasswordAuthenticationFilter.class);
        }
        ServiceIdentityFilter serviceIdentityFilter = serviceIdentityFilterProvider.getIfAvailable();
        if (serviceIdentityFilter != null) {
            http.addFilterBefore(serviceIdentityFilter, UsernamePasswordAuthenticationFilter.class);
        }
        return http
                // 公网 API 无浏览器会话态；CSRF 关闭以配合 stateless（Bearer 非 Cookie）
                .csrf(csrf -> csrf.disable())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(PUBLIC_PATHS).permitAll()
                        // 内部 API 由 ServiceIdentityFilter 校验服务身份（fail-closed）；不用 JWT
                        .requestMatchers(INTERNAL_PATHS).permitAll()
                        .anyRequest().authenticated())
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                // 未认证 → 401（ARCH-002 §17：未认证 401 / 无权限 403）；缺入口点时 Spring 默认 403
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) ->
                                response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "UNAUTHORIZED"))
                        .accessDeniedHandler((request, response, accessDeniedException) ->
                                response.sendError(HttpServletResponse.SC_FORBIDDEN, "ACCESS_DENIED")))
                .build();
    }
}