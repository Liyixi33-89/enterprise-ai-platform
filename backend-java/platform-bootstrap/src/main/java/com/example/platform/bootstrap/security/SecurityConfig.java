package com.example.platform.bootstrap.security;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Spring Security 基线配置（骨架态）。
 *
 * <p>设计依据：ARCH-002 §11「身份认证与授权」；安全设计 §1「浏览器→Java 公网」。
 *
 * <p>⚠️ 当前为 <b>M0.2 骨架</b>，只落实以下硬边界：
 * <ul>
 *   <li>无状态（STATELESS）——不建立 HTTP Session（Token 只存内存，见安全设计 §5）；</li>
 *   <li>默认拒绝任何未认证请求（authenticated()）；</li>
 *   <li>仅放行健康探针与 OpenAPI 文档（/actuator/health、/v3/api-docs、/swagger-ui/**）；</li>
 *   <li>关闭表单登录/HTTP Basic 的默认行为，后续由 Spring Security + JWT 资源服务器替换。</li>
 * </ul>
 *
 * <p>⚠️ 尚未实现：JWT 校验、tenantId 解析（禁止客户端自报）、AuthEpoch / PermissionEpoch、
 * 资源 ACL 与 RBAC —— 属 M1.1 / M1.2 任务卡。
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    /** 无需认证即可访问的端点（仅健康探针与文档）。 */
    private static final String[] PUBLIC_PATHS = {
            "/actuator/health",
            "/actuator/info",
            "/v3/api-docs/**",
            "/swagger-ui/**",
            "/swagger-ui.html"
    };

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http
                // 公网 API 无浏览器会话态；CSRF 关闭以配合 stateless（后续 JWT 方案同样不使用 Cookie 会话）
                .csrf(csrf -> csrf.disable())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(PUBLIC_PATHS).permitAll()
                        .anyRequest().authenticated())
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                // 未认证 → 401（ARCH-002 §17：未认证 401 / 无权限 403）；
                // 缺入口点时 Spring Security 默认返回 403，与契约不一致。
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) ->
                                response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "UNAUTHORIZED"))
                        .accessDeniedHandler((request, response, accessDeniedException) ->
                                response.sendError(HttpServletResponse.SC_FORBIDDEN, "ACCESS_DENIED")))
                .build();
    }
}