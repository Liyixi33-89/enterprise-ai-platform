package com.example.platform.tenant.domain;

import java.util.List;
import java.util.Optional;

/**
 * 租户仓储 Port（domain 定义，infrastructure 实现；ARCH-002 §4.4）。
 *
 * <p>表所有权：仅读写本模块拥有的 {@code sys_tenant}（ARCH-002 §7.2）。
 */
public interface TenantRepository {

    boolean existsByCode(String code);

    Optional<Tenant> findByCode(String code);

    Optional<Tenant> findById(long id);

    /** 插入新租户（初始状态 PENDING），返回生成的主键。 */
    long insert(NewTenant tenant);

    List<Tenant> findAll(int limit, int offset);

    long count();
}