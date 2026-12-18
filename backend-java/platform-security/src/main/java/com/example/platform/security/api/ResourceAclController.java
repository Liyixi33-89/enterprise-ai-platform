package com.example.platform.security.api;

import com.example.platform.common.api.ApiResponse;
import com.example.platform.common.error.ErrorCode;
import com.example.platform.common.error.PlatformException;
import com.example.platform.common.identity.AuthenticatedActor;
import com.example.platform.security.application.acl.ResourceAclService;
import com.example.platform.security.domain.acl.AclEntryCommand;
import com.example.platform.security.domain.acl.ResourceAclEntry;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/**
 * 资源 ACL 管理 API（/api/v1/resources/{type}/{id}/acl）。
 *
 * <p>契约：contracts/openapi/java-platform/public-v1.yaml（getResourceAcl / putResourceAcl）；
 * API契约 §2「管理者可操作，同tenant，不能自授越权」；API契约 L46（type 白名单）。
 *
 * <p>⚠️ 租户与操作者取自已认证主体（JWT），不接收客户端自报；
 * 方法级授权要求 {@code role:update}（资源 ACL 属授权管理，暂以角色管理权限兜底——
 * 种子权限目录暂无独立 acl 权限码，见范围限制）。
 *
 * <p>PUT 为整体替换；If-Match 缺失 428 COMMON_PRECONDITION_REQUIRED，不匹配 412 COMMON_VERSION_MISMATCH；
 * 成功响应带 ETag 头供下次条件请求。
 */
@RestController
@RequestMapping("/api/v1/resources")
public class ResourceAclController {

    private final ResourceAclService service;

    public ResourceAclController(ResourceAclService service) {
        this.service = service;
    }

    @GetMapping("/{type}/{id}/acl")
    @PreAuthorize("hasAuthority('role:view')")
    public ResponseEntity<ApiResponse<AclResponse>> get(
            @PathVariable("type") String type,
            @PathVariable("id") String id) {
        AuthenticatedActor actor = actor();
        ResourceAclService.AclView view = service.list(actor.tenantId(), type, id);
        return ResponseEntity.ok()
                .header("ETag", view.etag())
                .body(ApiResponse.of(AclResponse.from(view)));
    }

    @PutMapping("/{type}/{id}/acl")
    @PreAuthorize("hasAuthority('role:update')")
    public ResponseEntity<ApiResponse<AclResponse>> put(
            @PathVariable("type") String type,
            @PathVariable("id") String id,
            @RequestHeader(name = "If-Match", required = false) String ifMatch,
            @Valid @RequestBody PutAclRequest request) {
        AuthenticatedActor actor = actor();
        List<AclEntryCommand> commands = request.entries().stream()
                .map(AclEntryRequest::toCommand)
                .toList();
        ResourceAclService.AclView view = service.replace(
                actor.tenantId(), type, id, commands, ifMatch, actor.userId());
        return ResponseEntity.ok()
                .header("ETag", view.etag())
                .body(ApiResponse.of(AclResponse.from(view)));
    }

    private static AuthenticatedActor actor() {
        Authentication authentication =
                org.springframework.security.core.context.SecurityContextHolder
                        .getContext().getAuthentication();
        if (authentication == null
                || !(authentication.getPrincipal() instanceof AuthenticatedActor actor)) {
            throw new PlatformException(ErrorCode.UNAUTHORIZED, 401, "Authentication required.");
        }
        return actor;
    }

    /** PUT body：整体替换的 ACL 条目集合。 */
    public record PutAclRequest(
            @NotEmpty @Valid List<AclEntryRequest> entries) {
    }

    /** 单条 ACL 条目。 */
    public record AclEntryRequest(
            @NotBlank @Pattern(regexp = "^(USER|ROLE)$") String subjectType,
            @NotBlank @Pattern(regexp = "^[1-9][0-9]*$") String subjectId,
            @NotBlank String permissionCode,
            @NotBlank @Pattern(regexp = "^(ALLOW|DENY)$") String effect,
            @Pattern(regexp = "^(ACTIVE|DISABLED)$") String status,
            Instant validFrom,
            Instant validUntil) {

        AclEntryCommand toCommand() {
            try {
                return new AclEntryCommand(subjectType, Long.parseLong(subjectId), permissionCode,
                        effect, status, validFrom, validUntil);
            } catch (NumberFormatException ex) {
                throw new PlatformException(ErrorCode.COMMON_INVALID_ARGUMENT, 400,
                        "subjectId must be a positive integer string.");
            }
        }
    }

    /** ACL 响应（含 ETag 版本与条目）。 */
    public record AclResponse(
            String type,
            String resourceId,
            String etag,
            List<AclEntryView> entries) {

        static AclResponse from(ResourceAclService.AclView view) {
            return new AclResponse(view.type(), view.resourceId(), view.etag(),
                    view.entries().stream().map(AclEntryView::from).toList());
        }
    }

    /** ACL 条目视图（id 为字符串；时间为 ISO-8601）。 */
    public record AclEntryView(
            String aclId,
            String subjectType,
            String subjectId,
            String permissionCode,
            String effect,
            String status,
            String validFrom,
            String validUntil,
            long rowVersion) {

        static AclEntryView from(ResourceAclEntry e) {
            return new AclEntryView(
                    String.valueOf(e.id()), e.subjectType(), String.valueOf(e.subjectId()),
                    e.permissionCode(), e.effect(), e.status(),
                    e.validFrom() == null ? null : e.validFrom().toString(),
                    e.validUntil() == null ? null : e.validUntil().toString(),
                    e.rowVersion());
        }
    }
}