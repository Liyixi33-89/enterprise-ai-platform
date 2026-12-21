package com.example.platform.task.application.runtime;

import java.util.Optional;

/**
 * Run 绑定只读查询（task 模块公开 Application API；供 integration 适配事件校验）。
 *
 * <p>跨模块协作按 ARCH-002 §6.2：调用方定义需求、被调用模块提供公开 Application API；
 * 不直接访问 task 的 Mapper / Repository。
 */
public interface RunBindingQuery {

    /** 读取 Run 绑定（taskId 可空；manifestHash 用于绑定校验）。 */
    Optional<RunBinding> find(long tenantId, long runId);

    /** Run 绑定视图。 */
    record RunBinding(long runId, Long taskId, String manifestHash) {
    }
}