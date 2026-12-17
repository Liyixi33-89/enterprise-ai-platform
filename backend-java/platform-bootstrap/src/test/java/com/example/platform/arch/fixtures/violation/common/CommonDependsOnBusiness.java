package com.example.platform.arch.fixtures.violation.common;

import com.example.platform.arch.fixtures.violation.business.BizClass;

/**
 * 故意违规反例（ArchUnit 必须拦住）：
 * common 依赖业务模块（违反 ARCH-002 §3.3 / §6.2「Common 不承载业务逻辑」）。
 */
public class CommonDependsOnBusiness {

    public Object biz() {
        return new BizClass();
    }
}