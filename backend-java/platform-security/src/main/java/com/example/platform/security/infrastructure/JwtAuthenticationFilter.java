package com.example.platform.security.infrastructure;

import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.security.application.AuthenticationService;
import com.example.platform.security.domain.AccessTokenClaims;
import com.example.platform.security.domain.AccessTokenService;
import com.example.platform.security.domain.SecurityPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 访问令牌认证过滤器（Bearer JWT → SecurityContext）。
 *
 * <p>设计依据：ARCH-002 §11.1「Java 验证：Token 签名 / 有效期 / Issuer / Audience /
 * 用户状态 / 租户状态 / AuthEpoch」。
 *
 * <p>行为：
 * <ul>
 *   <li>无 Authorization 头 → 直接放行（由 Spring Security 决定 401/403）；</li>
 *   <li>令牌无效（签名/issuer/audience/格式）→ 401 UNAUTHORIZED（JSON 错误体）；</li>
 *   <li>令牌过期 → 401 AUTH_TOKEN_EXPIRED（区别于重新登录）；</li>
 *   <li>用户/成员/租户不满足或 epoch 已变 → 401 UNAUTHORIZED（要求重新登录）；</li>
 *   <li>成功 → principal = {@link SecurityPrincipal}，authorities = 当前 DB 权限码。</li>
 * </ul>
 *
 * <p>⚠️ 不读取 X-User-Id / X-Tenant-Id 等自报头（AI-RULE-SEC-004）。
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String AUTH_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";

    private final AccessTokenService tokenService;
    private final AuthenticationService authenticationService;

    public JwtAuthenticationFilter(AccessTokenService tokenService,
                                   AuthenticationService authenticationService) {
        this.tokenService = tokenService;
        this.authenticationService = authenticationService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader(AUTH_HEADER);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }
        String token = header.substring(BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            filterChain.doFilter(request, response);
            return;
        }
        try {
            AccessTokenClaims claims = tokenService.verify(token);
            Optional<SecurityPrincipal> principalOpt = authenticationService.loadPrincipal(claims);
            if (principalOpt.isEmpty()) {
                writeError(response, ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
                return;
            }
            SecurityPrincipal principal = principalOpt.get();
            Set<String> permissions = authenticationService.permissionsOf(principal);
            List<SimpleGrantedAuthority> authorities = permissions.stream()
                    .map(SimpleGrantedAuthority::new)
                    .toList();
            var authentication = new UsernamePasswordAuthenticationToken(
                    principal, null, authorities);
            SecurityContextHolder.getContext().setAuthentication(authentication);
            filterChain.doFilter(request, response);
        } catch (AccessTokenService.TokenExpiredException ex) {
            writeError(response, ErrorCode.AUTH_TOKEN_EXPIRED, 401, "Access token expired.");
        } catch (AccessTokenService.TokenInvalidException ex) {
            writeError(response, ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        } catch (PlatformException ex) {
            writeError(response, ex.code(), ex.httpStatus(), ex.getMessage());
        }
    }

    private static void writeError(HttpServletResponse response, String code, int status, String message)
            throws IOException {
        SecurityContextHolder.clearContext();
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        String traceId = com.example.platform.common.TraceContext.currentOrGenerate();
        String body = "{\"error\":{\"code\":\"" + code + "\",\"message\":\"" + message
                + "\",\"details\":{\"errors\":[]}},\"traceId\":\"" + traceId + "\"}";
        response.getWriter().write(body);
    }
}