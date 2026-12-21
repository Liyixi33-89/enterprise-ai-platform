/**
 * platform-inbox 基础设施组件 infrastructure 层：platform_inbox 物理表的唯一维护方
 * （MyBatis Mapper + {@code InboxPort} 实现）。
 *
 * <p>设计依据：ARCH-002 §7.2 / ARCH-005 §3.1（Inbox 归属消费方；物理表由平台 Inbox
 * 基础设施组件唯一维护，业务模块经 common 端口 {@code InboxPort} 写入，禁止直接操作表）。
 */
package com.example.platform.inbox.infrastructure;