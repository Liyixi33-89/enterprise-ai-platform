package com.example.platform.security.application.service;

import com.example.platform.security.domain.service.ServiceIdentity;

/**
 * 当前请求的已认证服务身份（由服务身份过滤器写入，请求结束清理）。
 *
 * <p>放在 application 层（而非 infrastructure）：其他模块的 api 层读取调用方身份时
 * 不得依赖 infrastructure（ARCH-002 §4.1/§4.2）。
 */
public final class ServiceIdentityContext {

    private static final ThreadLocal<ServiceIdentity> CURRENT = new ThreadLocal<>();

    private ServiceIdentityContext() {
    }

    public static void set(ServiceIdentity identity) {
        CURRENT.set(identity);
    }

    public static ServiceIdentity current() {
        return CURRENT.get();
    }

    public static ServiceIdentity require() {
        ServiceIdentity identity = CURRENT.get();
        if (identity == null) {
            throw new IllegalStateException("service identity not authenticated");
        }
        return identity;
    }

    public static void clear() {
        CURRENT.remove();
    }
}