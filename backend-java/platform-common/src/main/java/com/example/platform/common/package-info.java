/**
 * platform-common：通用类型、Clock、错误模型、基础契约。
 *
 * <p>设计依据：docs/04-Java后端架构/ARCH-002-Java-Platform详细架构.md §3.3。
 *
 * <p>边界（ARCH-002 §3.3）：
 * <ul>
 *   <li>允许：基础 ID 类型 / Clock 抽象 / 通用分页结构 / 统一错误类型 / 通用时间类型 /
 *       事件元数据 / Trace 上下文 / 通用 Result 类型。</li>
 *   <li>禁止：任何业务模块 Entity / 业务 Repository / 业务 Service / 数据库 Mapper /
 *       Provider SDK / LLM SDK / Redis 业务实现 / 具体 MQ Producer / 跨模块万能工具类。</li>
 * </ul>
 */
package com.example.platform.common;