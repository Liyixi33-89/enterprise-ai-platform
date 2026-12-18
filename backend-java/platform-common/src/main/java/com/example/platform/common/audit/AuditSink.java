package com.example.platform.common.audit;

/**
 * 审计事件写入端口（common 契约；由 platform-audit 实现）。
 *
 * <p>为什么在 common：业务模块（tenant 等）产生审计事件，但按模块依赖表业务模块
 * 不依赖 platform-audit；以 common 端口解耦，由 bootstrap 装配实现。
 */
public interface AuditSink {

    void record(AuditEvent event);
}