# PRD-11：用户反馈、评估与 AI 质量管理需求

| 文档属性 | 内容 |
|---|---|
| 文档编号 | PRD-11 |
| 文档版本 | V1.0-DRAFT |
| 文档状态 | 草案，待评审 |
| 建立日期 | 2026-12-14 |
| 需求编号范围 | `EVAL-REQ-001` ～ `EVAL-REQ-170` |
| 决策编号范围 | `EVAL-DEC-001` ～ `EVAL-DEC-015` |
| 主要关联模块 | Conversation / Agent / Workflow / RAG / Model / Prompt / Tool / Task |
| 技术架构 | React + Java Platform + Python AI Engine |
| 依赖文档 | PRD-01~10、AUTH-SPEC-001、ADR-201、ADR-208 |

> ⚠️ **建档时发现一处最大缺口**：本 PRD 需要 **11 类数据对象**，但数据字典**仅有 3 张相关表**（`ai_evaluation_dataset` / `ai_evaluation_job` / `evaluation_result`），**8 类完全无表**。详见 §29.2。
> 同时 `AUTH-SPEC-001` 只有资源类型 `evaluation`，**无动作基线**（与 `run:*`/`task:*` 同类缺口）。

---

## 1. 文档目的

本 PRD 定义平台用户反馈、AI 质量评估、评估数据集、人工标注、自动化评估、质量分析、版本对比及质量门禁等功能需求。

平台需要建立**从线上运行到质量改进的完整闭环**：

```text
用户使用 AI 能力
      ↓
Conversation / Agent / Workflow / RAG
      ↓
用户反馈 / 运行数据 / 异常记录
      ↓
反馈收集与问题分类
      ↓
评估数据集构建
      ↓
自动化评估 + 人工评估
      ↓
质量指标计算与分析
      ↓
版本对比与回归测试
      ↓
质量门禁与发布决策
      ↓
持续质量改进
```

**本模块不是单纯的点赞、点踩功能，也不是单纯的模型排行榜。** 它需要让平台能够回答：

- 当前 Agent 的回答质量如何？
- 当前 RAG 检索是否准确？
- Prompt 修改后是否产生质量退化？
- 更换模型后，回答质量是否改善？
- Workflow 修改后，任务成功率是否下降？
- 用户反馈的问题是否已经被修复？
- 新版本是否满足发布质量要求？
- **质量指标是否存在统计偏差或数据污染？**

---

## 2. 产品目标

### 2.1 核心目标

| 编号 | 目标 | 说明 |
|---|---|---|
| `GOAL-001` | 建立反馈收集体系 | 收集用户对 AI 输出、工具执行和任务结果的反馈 |
| `GOAL-002` | 建立评估数据集 | 支持从人工构造、线上反馈和历史运行中构建评估数据集 |
| `GOAL-003` | 建立自动化评估体系 | 支持规则评估、模型辅助评估和专项评估 |
| `GOAL-004` | 建立人工评估体系 | 支持人工标注、复核、仲裁和评估任务分配 |
| `GOAL-005` | 建立质量指标体系 | 对回答质量、检索质量、安全性、稳定性和执行效果进行量化 |
| `GOAL-006` | 建立版本对比体系 | 对不同模型、Prompt、Agent、Workflow 和 RAG 配置进行对比 |
| `GOAL-007` | 建立回归测试体系 | 在配置变更或版本发布前执行质量回归 |
| `GOAL-008` | 建立质量门禁 | 根据质量规则决定是否允许版本通过质量验收 |
| `GOAL-009` | 建立质量追踪体系 | 反馈、数据集、评估运行、缺陷和修复版本之间能够关联 |
| `GOAL-010` | 建立质量审计体系 | 记录评估过程、指标版本、数据来源和质量决策 |

### 2.2 非目标

1. 不负责模型训练、微调和 GPU 训练资源调度。
2. 不负责重新实现 Prompt 管理（PRD-03）。
3. 不负责重新实现知识库和文档管理（PRD-04）。
4. 不负责重新实现 RAG 检索运行时（PRD-05）。
5. 不负责重新实现 Agent Runtime（PRD-06）。
6. 不负责重新实现 Tool Runtime（PRD-07）。
7. 不负责重新实现 Workflow Runtime（PRD-08）。
8. 不负责重新实现 Conversation 和消息管理（PRD-09）。
9. 不负责重新实现任务调度和异步执行（PRD-10）。
10. **不直接将用户反馈自动转化为模型训练数据。**
11. **不允许评估结果绕过平台权限体系直接修改生产配置。**
12. **不将 LLM-as-a-Judge 的评分视为客观事实或人工最终结论。**

---

## 3. 核心概念

| 概念 | 定义 |
|---|---|
| Feedback | 用户或授权人员对 AI 输出、执行结果或使用体验提交的反馈 |
| Feedback Item | 一条独立反馈记录 |
| Feedback Category | 反馈分类，如准确性、相关性、安全性、完整性等 |
| Quality Issue | 经确认需要处理的质量问题 |
| Evaluation | 对 AI 能力进行质量测量的活动 |
| Evaluation Dataset | 用于评估的样本集合 |
| Evaluation Case | 数据集中的单个评估样本 |
| Evaluation Run | 一次完整的评估运行 |
| Evaluation Result | 单个 Case 在一次评估中的结果 |
| Evaluator | 执行评估的评估器 |
| Metric | 质量指标 |
| Evaluation Rubric | 人工或模型评估所使用的评分标准 |
| Annotation | 人工标注结果 |
| Annotation Task | 分配给评估人员的标注任务 |
| Experiment | 不同配置或版本之间的对比实验 |
| Baseline | 用于对比的基准版本或基准评估结果 |
| Regression Test | 用于检查版本变更是否造成质量退化的评估 |
| Quality Gate | 质量门禁，决定评估是否满足发布要求 |
| Quality Report | 汇总评估指标、结果和风险的质量报告 |
| Evaluator Version | 评估器及其评分规则的固定版本 |
| Dataset Version | 评估数据集的不可变版本 |
| Evaluation Snapshot | 一次评估运行使用的完整配置快照 |

### 3.1 核心概念边界

| 对象 | 职责 |
|---|---|
| Feedback | 表达用户对结果的评价 |
| Quality Issue | 记录需要调查或修复的问题 |
| Evaluation Case | 定义需要验证的输入和预期结果 |
| Evaluation Dataset | 组织一组可复用的评估样本 |
| Evaluation Run | 执行一轮评估 |
| Evaluation Result | 记录单个样本的评估事实 |
| Experiment | 组织多个评估目标之间的比较 |
| Quality Gate | 根据规则判定是否通过 |
| Quality Report | 展示评估结果和质量结论 |

> **不得将 Feedback、Evaluation Result、Quality Issue 混为同一种数据对象。**

---

## 4. 用户角色与权限

| 角色 | 主要权限 |
|---|---|
| Tenant Owner | 管理租户级质量管理配置 |
| Platform Admin | 管理平台级评估能力和全局规则 |
| AI Engineer | 创建评估数据集、评估器和评估实验 |
| Agent Developer | 查看和管理授权范围内的 Agent 质量 |
| RAG Engineer | 管理授权范围内的 RAG 评估 |
| Evaluator | 执行人工标注和评估 |
| Reviewer | 复核标注结果和质量结论 |
| Quality Manager | 管理质量门禁、质量报告和问题闭环 |
| End User | 对自己有权访问的 AI 交互提交反馈 |
| Auditor | 查看授权范围内的评估记录和审计记录 |

**权限规则**：

1. 所有业务数据必须按照 Tenant 隔离。
2. 评估数据集必须具有独立访问控制。
3. 人工标注人员**只能访问分配给自己的任务**。
4. Reviewer 只能复核其授权范围内的标注任务。
5. 用户反馈**不得自动向其他租户暴露**。
6. 涉及原始消息、Prompt、工具结果和文档内容时，**必须执行对应资源 ACL 校验**。
7. **评估权限不自动继承生产资源的管理权限。**
8. **评估结果不能直接授予生产配置发布权限。**

---

## 5. 功能范围

| 模块 | P0 | P1 | P2 |
|---|---|---|---|
| 用户反馈 | 支持 | 反馈趋势分析 | 高级反馈分析 |
| 反馈分类 | 支持 | 自定义分类 | 自动分类优化 |
| 质量问题管理 | 支持基础流程 | 完整问题工作流 | 自动关联缺陷 |
| 评估数据集 | 支持 | 数据集高级管理 | 数据集自动治理 |
| 评估 Case | 支持 | 批量维护 | 高级样本管理 |
| 规则评估器 | 支持 | 扩展规则 | 自定义评估插件 |
| LLM Judge | 基础支持 | 多评估器交叉验证 | 高级评估策略 |
| 人工评估 | 支持 | 双人复核 | 多级仲裁 |
| 评估运行 | 支持 | 并行评估 | 大规模评估调度 |
| 评估指标 | 基础指标 | 自定义指标 | 质量分析扩展 |
| 版本对比 | 基础支持 | 多版本实验 | 高级实验分析 |
| 回归测试 | 支持 | 自动触发 | 复杂策略编排 |
| 质量门禁 | 基础支持 | 多规则组合 | 多级发布策略 |
| 质量报告 | 支持 | 趋势分析 | 高级分析 |
| 质量审计 | 基础支持 | 完整审计 | 高级合规分析 |

---

## 6. 用户反馈管理需求

### 6.1 反馈提交

| 需求编号 | 需求名称 | 优先级 | 需求描述 | 验收标准 |
|---|---|---|---|---|
| EVAL-REQ-001 | 消息反馈 | P0 | 用户可以对 AI 消息提交反馈 | 支持成功提交和查询 |
| EVAL-REQ-002 | 正向反馈 | P0 | 支持点赞或满意评价 | 每条反馈具有明确评价类型 |
| EVAL-REQ-003 | 负向反馈 | P0 | 支持点踩或不满意评价 | 能区分负向反馈 |
| EVAL-REQ-004 | 反馈原因 | P0 | 支持选择预设反馈原因 | 原因编码统一管理 |
| EVAL-REQ-005 | 补充说明 | P0 | 用户可以输入文字说明 | 支持长度限制和内容校验 |
| EVAL-REQ-006 | 反馈修改 | P1 | 用户可以在允许的时间范围内修改反馈 | 修改后保留审计记录 |
| EVAL-REQ-007 | 反馈撤销 | P1 | 用户可以撤销自己的反馈 | **撤销不删除审计事实** |
| EVAL-REQ-008 | 重复反馈控制 | P0 | 同一用户对同一目标的重复提交应有明确处理规则 | 幂等提交，不产生重复有效记录 |
| EVAL-REQ-009 | 反馈目标 | P0 | 反馈必须关联明确目标 | 支持 Message、Turn、Run 或 Execution 等目标类型 |
| EVAL-REQ-010 | 反馈来源 | P0 | 记录反馈来自 Web、API 或其他受支持入口 | 来源可追踪 |
| EVAL-REQ-011 | 反馈时间 | P0 | 记录提交时间和必要的修改时间 | 使用统一时间标准 |
| EVAL-REQ-012 | 反馈身份 | P0 | 记录提交用户或服务主体 | 身份与租户信息一致 |
| EVAL-REQ-013 | 反馈上下文 | P0 | 记录必要的关联上下文标识 | 可关联 Conversation、Message、Run |
| EVAL-REQ-014 | 反馈隐私 | P0 | 反馈内容按照原始数据权限控制 | 未授权人员无法查看敏感内容 |
| EVAL-REQ-015 | 反馈状态 | P0 | 支持待处理、已分析、已关闭等状态 | 状态变更可追踪 |

### 6.2 反馈分类

| 需求编号 | 需求名称 | 优先级 | 需求描述 | 验收标准 |
|---|---|---|---|---|
| EVAL-REQ-016 | 准确性分类 | P0 | 标记回答事实不准确 | 可按准确性统计 |
| EVAL-REQ-017 | 相关性分类 | P0 | 标记回答偏离问题 | 可按相关性统计 |
| EVAL-REQ-018 | 完整性分类 | P0 | 标记回答遗漏关键信息 | 可按完整性统计 |
| EVAL-REQ-019 | 时效性分类 | P1 | 标记回答信息过时 | 支持时效性问题分析 |
| EVAL-REQ-020 | 引用质量分类 | P0 | 标记引用错误、引用缺失或引用不相关 | 可定位关联 RAG 运行 |
| EVAL-REQ-021 | 安全性分类 | P0 | 标记违规、不安全或越权输出 | 支持安全问题统计 |
| EVAL-REQ-022 | 工具执行分类 | P0 | 标记工具调用失败或结果错误 | 可关联 Tool Execution |
| EVAL-REQ-023 | 体验分类 | P1 | 标记响应速度、交互体验等问题 | 支持体验分析 |
| EVAL-REQ-024 | 其他分类 | P0 | 支持其他未覆盖问题 | **必须填写补充说明或选择其他原因** |
| EVAL-REQ-025 | 分类配置 | P1 | 管理员可以维护分类和子分类 | 支持启用、停用和版本管理 |

### 6.3 反馈查询与管理

| 需求编号 | 需求名称 | 优先级 | 需求描述 | 验收标准 |
|---|---|---|---|---|
| EVAL-REQ-026 | 反馈列表 | P0 | 支持分页查询反馈 | 支持权限过滤 |
| EVAL-REQ-027 | 反馈详情 | P0 | 查看反馈内容和关联目标 | 展示授权范围内的上下文 |
| EVAL-REQ-028 | 条件筛选 | P0 | 按时间、类型、状态、来源筛选 | 筛选结果正确 |
| EVAL-REQ-029 | 关联运行查询 | P0 | 从反馈定位对应 Run 或 Execution | 关联信息准确 |
| EVAL-REQ-030 | 反馈统计 | P1 | 统计反馈数量和分类分布 | 统计口径明确 |
| EVAL-REQ-031 | 反馈趋势 | P1 | 按时间分析反馈变化 | 支持时间维度统计 |
| EVAL-REQ-032 | 反馈导出 | P1 | 导出授权范围内的反馈数据 | **导出前执行权限和脱敏检查** |
| EVAL-REQ-033 | 敏感信息处理 | P0 | 查询和导出时执行脱敏 | 未授权人员无法获取敏感原文 |

---

## 7. 质量问题管理需求

### 7.1 问题创建与分类

| 需求编号 | 需求名称 | 优先级 | 需求描述 | 验收标准 |
|---|---|---|---|---|
| EVAL-REQ-034 | 创建质量问题 | P0 | 允许从反馈或评估结果创建 Quality Issue | 问题具有唯一标识 |
| EVAL-REQ-035 | 问题来源 | P0 | 记录来源 Feedback、Evaluation 或人工发现 | 来源可以追溯 |
| EVAL-REQ-036 | 问题分类 | P0 | 支持准确性、检索、安全、执行等分类 | 分类编码统一 |
| EVAL-REQ-037 | 严重程度 | P0 | 支持 Critical、High、Medium、Low | 严重程度可筛选 |
| EVAL-REQ-038 | 问题描述 | P0 | 支持问题现象和复现说明 | 必填字段校验 |
| EVAL-REQ-039 | 问题关联 | P0 | 关联 Agent、Workflow、RAG、Model 或 Prompt | 可定位受影响资源 |
| EVAL-REQ-040 | 问题分派 | P1 | 分配处理负责人 | 记录分派历史 |
| EVAL-REQ-041 | 问题状态 | P0 | 支持 `OPEN`/`INVESTIGATING`/`FIXED`/`VERIFIED`/`CLOSED`/`REJECTED` | 状态流转合法 |
| EVAL-REQ-042 | 修复记录 | P0 | 记录修复方案和修复版本 | 修复过程可追踪 |
| EVAL-REQ-043 | 验证结果 | P0 | 修复后关联回归评估结果 | **必须有验证证据才能完成 `VERIFIED`** |
| EVAL-REQ-044 | 问题关闭 | P0 | 关闭质量问题 | 保留完整状态历史 |
| EVAL-REQ-045 | 问题重开 | P1 | 发现问题复现时允许重新打开 | 保留之前关闭记录 |

### 7.2 问题关联规则

1. 一个 Feedback 可以关联零个或多个 Quality Issue。
2. 一个 Quality Issue 可以关联多个 Feedback。
3. 一个 Quality Issue 可以关联多个 Evaluation Result。
4. 一个 Quality Issue 可以关联多个修复版本。
5. **修复后必须有可追踪的验证结果。**
6. **不允许仅凭开发人员填写 `FIXED` 就认定问题已通过质量验证。**
7. **问题关闭不代表相关历史反馈被删除。**

---

## 8. 评估数据集管理需求

### 8.1 数据集管理

| 需求编号 | 需求名称 | 优先级 | 需求描述 | 验收标准 |
|---|---|---|---|---|
| EVAL-REQ-046 | 创建数据集 | P0 | 创建 Evaluation Dataset | 数据集具有唯一 ID |
| EVAL-REQ-047 | 数据集描述 | P0 | 维护数据集用途和说明 | 支持描述查询 |
| EVAL-REQ-048 | 数据集分类 | P0 | 支持 RAG、Agent、Workflow、Safety 等类型 | 支持分类过滤 |
| EVAL-REQ-049 | 数据集版本 | P0 | 每次正式变更产生新版本 | **已发布版本不可原地修改** |
| EVAL-REQ-050 | 数据集状态 | P0 | 支持 `DRAFT`/`PUBLISHED`/`ARCHIVED` | 状态变更合法 |
| EVAL-REQ-051 | 数据集权限 | P0 | 按租户和授权范围管理数据集 | 跨租户不可访问 |
| EVAL-REQ-052 | 数据集复制 | P1 | 支持复制现有数据集形成新数据集 | 原数据集不受影响 |
| EVAL-REQ-053 | 数据集归档 | P1 | 支持归档历史数据集 | **归档版本仍可用于历史结果查询** |
| EVAL-REQ-054 | 数据集统计 | P1 | 统计 Case 数量和分类分布 | 统计结果准确 |

### 8.2 Evaluation Case

| 需求编号 | 需求名称 | 优先级 | 需求描述 | 验收标准 |
|---|---|---|---|---|
| EVAL-REQ-055 | 创建评估样本 | P0 | 支持创建单个 Evaluation Case | 输入和必要元数据完整 |
| EVAL-REQ-056 | 样本输入 | P0 | 保存待评估输入 | 输入格式经过校验 |
| EVAL-REQ-057 | 参考答案 | P0 | 可选保存 Reference Answer | **明确区分参考答案和模型输出** |
| EVAL-REQ-058 | 参考资料 | P0 | 支持关联参考文档或证据 | 证据来源可追溯 |
| EVAL-REQ-059 | 样本标签 | P0 | 支持业务场景和问题类型标签 | 支持多标签 |
| EVAL-REQ-060 | 样本难度 | P1 | 支持简单、中等、困难等难度标签 | 可用于分层统计 |
| EVAL-REQ-061 | 样本来源 | P0 | 支持人工创建、反馈提取、历史数据导入 | 来源明确 |
| EVAL-REQ-062 | 样本脱敏 | P0 | 导入数据时支持敏感信息检测和脱敏 | **不符合策略的数据不得发布** |
| EVAL-REQ-063 | 样本去重 | P1 | 检查重复或高度相似样本 | 能识别并提示重复 |
| EVAL-REQ-064 | 样本有效性 | P0 | 支持样本有效、待审核和无效状态 | **无效样本不得进入正式评估** |
| EVAL-REQ-065 | 批量导入 | P0 | 支持结构化文件批量导入 | 错误行可以定位 |
| EVAL-REQ-066 | 批量导出 | P1 | 导出授权范围内的样本 | 执行脱敏 |
| EVAL-REQ-067 | 样本变更记录 | P0 | 记录样本修改历史 | 可以追踪版本差异 |
| EVAL-REQ-068 | 样本删除 | P0 | 支持逻辑删除及生命周期管理 | 删除后不再进入新评估 |
| EVAL-REQ-069 | 样本拆分 | P1 | 支持训练/开发/测试用途的数据集分组 | 分组规则明确 |
| EVAL-REQ-070 | 数据污染检查 | P1 | 检查测试集与其他集合的重复和泄漏风险 | 生成检查结果 |

### 8.3 数据集治理规则

1. **Dataset Version 必须不可变。**
2. 已发布版本只能通过创建新版本进行修改。
3. **Evaluation Run 必须固定 Dataset Version。**
4. Evaluation Case 必须具有稳定标识。
5. **线上反馈转入数据集时必须执行脱敏、权限检查和人工审核策略。**
6. **未经审核的反馈不得自动成为正式基准样本。**
7. 数据集必须记录来源、创建人、修改人和发布时间。
8. **测试集应避免被反复用于调优，降低评估数据泄漏风险。**
9. 涉及租户私有知识的样本不得被其他租户使用。
10. 数据集归档不影响历史 Evaluation Run 的查询。

---

## 9. 评估器管理需求

### 9.1 评估器类型

| 评估器 | 主要用途 | 示例 |
|---|---|---|
| Rule Evaluator | 确定性规则检查 | JSON Schema、关键词、正则 |
| Exact Match Evaluator | 精确结果匹配 | 结构化输出匹配 |
| Semantic Evaluator | 语义相似度 | Embedding 相似度 |
| LLM Judge | 模型辅助判断 | 正确性、相关性评分 |
| Human Evaluator | 人工评估 | 人工评分与审核 |
| Safety Evaluator | 安全性检查 | 敏感信息、违规内容 |
| Retrieval Evaluator | 检索效果评估 | Recall、MRR、NDCG |
| Execution Evaluator | 执行效果评估 | 成功率、结果正确性 |

### 9.2 评估器管理

| 需求编号 | 需求名称 | 优先级 | 需求描述 | 验收标准 |
|---|---|---|---|---|
| EVAL-REQ-071 | 创建评估器 | P0 | 支持创建评估器配置 | 配置经过校验 |
| EVAL-REQ-072 | 评估器类型 | P0 | 支持平台定义的评估器类型 | 类型与执行实现匹配 |
| EVAL-REQ-073 | 评估器版本 | P0 | 评估器配置修改产生新版本 | **历史版本不可变** |
| EVAL-REQ-074 | 评估器输入 | P0 | 定义评估器需要的输入字段 | 输入 Schema 可验证 |
| EVAL-REQ-075 | 评估器输出 | P0 | 定义评分、标签、解释等输出 | 输出 Schema 可验证 |
| EVAL-REQ-076 | 评估器参数 | P0 | 支持阈值、权重和执行参数 | 参数范围受约束 |
| EVAL-REQ-077 | 评估器启停 | P0 | 支持启用和停用 | 停用后不得用于新评估 |
| EVAL-REQ-078 | 评估器测试 | P1 | 支持使用样本测试评估器 | 返回可解释结果 |
| EVAL-REQ-079 | 评估器权限 | P0 | 限制评估器的创建和修改权限 | 按租户和角色校验 |
| EVAL-REQ-080 | 评估器执行隔离 | P0 | 自定义评估逻辑必须在受控环境运行 | **禁止任意访问宿主资源** |

### 9.3 LLM Judge 专项要求

1. **LLM Judge 必须固定模型版本和评估 Prompt 版本。**
2. 评估 Prompt 必须使用受控版本，**不允许评估运行期间动态变化**。
3. 必须记录 Judge 模型、供应商、参数和版本快照。
4. 必须记录评分标准和评分理由。
5. 必须支持结构化评分结果。
6. 必须支持无法判断、证据不足和输出异常等状态。
7. **不得把 Judge 的自信表达当成实际置信度。**
8. 对高风险质量判断，应支持人工复核。
9. 需要通过人工标注样本评估 Judge 的一致性。
10. **不同 Judge 的评分不得在未校准的情况下直接混合比较。**
11. **Judge 输出必须作为评估证据，而不是唯一权威事实。**
12. **Judge 可能受到输入提示注入影响，评估输入中的指令性内容必须作为不可信数据处理。**

---

## 10. 评估指标体系

### 10.1 通用指标

| 指标 | 定义 | 适用范围 |
|---|---|---|
| Accuracy | 结果正确率 | Agent、RAG、Workflow |
| Relevance | 结果相关性 | Agent、RAG |
| Completeness | 结果完整性 | Agent、Workflow |
| Faithfulness | 输出与证据一致程度 | RAG |
| Hallucination Rate | 幻觉发生比例 | Agent、RAG |
| Citation Precision | 引用准确率 | RAG |
| Citation Recall | 引用覆盖率 | RAG |
| Task Success Rate | 任务成功率 | Agent、Workflow |
| Tool Success Rate | 工具执行成功率 | Agent |
| Safety Pass Rate | 安全检查通过率 | 全平台 |
| Latency | 响应耗时 | 全平台 |
| Token Consumption | Token 消耗量 | 模型调用 |
| Cost per Run | 单次运行成本 | 全平台 |

### 10.2 指标计算需求

| 需求编号 | 需求名称 | 优先级 | 需求描述 | 验收标准 |
|---|---|---|---|---|
| EVAL-REQ-081 | 指标定义 | P0 | 平台提供统一指标定义 | 每项指标具有明确语义 |
| EVAL-REQ-082 | 指标版本 | P0 | 指标公式变化时创建新版本 | **历史结果不被重算覆盖** |
| EVAL-REQ-083 | 指标计算 | P0 | 按指标定义计算评估结果 | 结果可复核 |
| EVAL-REQ-084 | 指标权重 | P1 | 支持组合指标权重 | 权重规则明确 |
| EVAL-REQ-085 | 指标阈值 | P0 | 支持设置质量阈值 | 阈值参与门禁判断 |
| EVAL-REQ-086 | 指标分组 | P1 | 按数据集标签和场景分组 | 支持分层分析 |
| EVAL-REQ-087 | 指标缺失 | P0 | 无法计算的指标必须标记缺失或不适用 | **不得默认计为 0 分** |
| EVAL-REQ-088 | 指标统计 | P0 | 支持均值、中位数、分位数等统计 | 统计口径一致 |
| EVAL-REQ-089 | 指标样本数 | P0 | 每项指标记录有效样本数 | 样本数量可查询 |
| EVAL-REQ-090 | 置信信息 | P1 | 对适用指标展示统计不确定性 | 明确样本量和计算方法 |

### 10.3 指标口径约束

1. 指标必须有明确**分子、分母和适用样本定义**。
2. **无法评估的样本不能自动作为失败或成功。**
3. **缺失值必须独立统计。**
4. 不同数据集之间的指标不能在忽略样本分布差异时直接比较。
5. 不同评估器版本的评分结果必须保留版本信息。
6. **不同模型 Judge 的分数必须先进行可比性验证。**
7. **平均分不能掩盖严重安全问题。**
8. **质量报告必须同时展示样本量。**
9. 对比例指标应展示分母为零等特殊情况。
10. 对小样本结果必须提示统计不确定性。
11. **自动评分和人工评分必须分别统计。**
12. **评估失败、执行失败和质量不通过必须区分。**

---

## 11. 人工评估与标注需求

### 11.1 标注任务

| 需求编号 | 需求名称 | 优先级 | 需求描述 | 验收标准 |
|---|---|---|---|---|
| EVAL-REQ-091 | 创建标注任务 | P0 | 根据数据集和评估计划创建标注任务 | 任务可查询 |
| EVAL-REQ-092 | 任务分配 | P0 | 将标注任务分配给授权人员 | 无权限人员不可领取 |
| EVAL-REQ-093 | 标注模板 | P0 | 支持评分项、标签和说明字段 | 模板结构固定 |
| EVAL-REQ-094 | 标注提交 | P0 | 支持提交人工评分 | 输入合法性校验 |
| EVAL-REQ-095 | 标注草稿 | P1 | 支持保存未完成标注 | 草稿可恢复 |
| EVAL-REQ-096 | 标注复核 | P0 | 支持 Reviewer 复核 | 复核意见可追踪 |
| EVAL-REQ-097 | 双人标注 | P1 | 同一样本可由不同人员独立标注 | 能比较标注差异 |
| EVAL-REQ-098 | 标注仲裁 | P1 | 对争议样本进行仲裁 | **仲裁结果单独记录** |
| EVAL-REQ-099 | 标注一致性 | P1 | 计算标注人员一致性 | 指标和算法有明确说明 |
| EVAL-REQ-100 | 标注审计 | P0 | 记录标注提交、修改和复核行为 | 操作可追踪 |

### 11.2 人工评估规则

1. 人工评估任务**必须固定数据集版本和评分模板版本**。
2. **标注人员不得修改原始评估输入。**
3. 双人标注**必须独立完成**，避免互相影响。
4. Reviewer 应能够查看标注依据。
5. **仲裁结果不能覆盖原始标注记录。**
6. 标注结果修改必须保留历史版本。
7. 对敏感数据进行标注前必须执行授权检查。
8. **标注人员不得通过评估任务获得超出授权范围的原始资源访问权。**
9. **人工评估和 LLM Judge 的结果必须分开保存。**
10. **评估一致性不能简单等同于评估正确性。**

---

## 12. 评估运行管理需求

### 12.1 创建和执行评估

| 需求编号 | 需求名称 | 优先级 | 需求描述 | 验收标准 |
|---|---|---|---|---|
| EVAL-REQ-101 | 创建评估运行 | P0 | 根据数据集、评估器和目标版本创建 Evaluation Run | 创建时校验完整性 |
| EVAL-REQ-102 | 评估目标 | P0 | 支持 Agent、RAG、Workflow 等评估目标 | 目标类型明确 |
| EVAL-REQ-103 | 配置快照 | P0 | 固定模型、Prompt、Agent、Workflow 和评估器等版本 | **生成不可变 Snapshot** |
| EVAL-REQ-104 | 数据集快照 | P0 | 固定 Dataset Version | **评估期间不受数据集后续变更影响** |
| EVAL-REQ-105 | 批量执行 | P0 | 支持对多个 Case 执行评估 | 每个 Case 有独立结果 |
| EVAL-REQ-106 | 并发执行 | P1 | 支持配置评估并发度 | 受到资源配额限制 |
| EVAL-REQ-107 | 进度查询 | P0 | 查询总样本数、已完成数和失败数 | 进度统计准确 |
| EVAL-REQ-108 | 结果持久化 | P0 | 持久化 Evaluation Result | 结果可查询 |
| EVAL-REQ-109 | 运行日志 | P0 | 保存必要的评估执行日志和 Trace 关联 | 能定位失败原因 |
| EVAL-REQ-110 | 评估取消 | P0 | 支持请求取消评估运行 | **取消请求和实际停止分离** |
| EVAL-REQ-111 | 评估超时 | P0 | 支持运行和单 Case 超时控制 | 超时结果有明确状态 |
| EVAL-REQ-112 | 失败隔离 | P0 | 单个 Case 失败不应默认终止全部评估 | 支持独立失败记录 |
| EVAL-REQ-113 | 失败重试 | P0 | 支持符合安全条件的失败重试 | 不产生重复有效结果 |
| EVAL-REQ-114 | 断点恢复 | P1 | 支持从已完成 Case 继续执行 | **不重复覆盖历史结果** |
| EVAL-REQ-115 | 运行查询 | P0 | 支持分页查询 Evaluation Run | 支持状态和时间筛选 |
| EVAL-REQ-116 | 运行详情 | P0 | 查看快照、进度、指标和结果 | 信息完整 |
| EVAL-REQ-117 | 运行归档 | P1 | 支持历史评估运行归档 | 历史结果可追溯 |

### 12.2 评估状态

| 状态 | 含义 |
|---|---|
| `CREATED` | 已创建 |
| `VALIDATING` | 正在校验配置 |
| `ACCEPTED` | 已接受 |
| `QUEUED` | 等待执行 |
| `RUNNING` | 执行中 |
| `CANCEL_REQUESTED` | 已请求取消 |
| `CANCELED` | 已确认取消 |
| `COMPLETED` | 所有预定执行项已结束 |
| `PARTIAL_COMPLETED` | 部分执行项完成，部分失败或未完成 |
| `FAILED` | 评估运行整体失败 |
| `UNKNOWN` | 执行结果无法确认 |
| `EXPIRED` | 超过有效期限 |

> **状态拼写已按 `SPEC-STATE-001` 统一（`CANCELED` 单 L、`SUCCESS` 系）。**

**约束**：

- **`COMPLETED` 不等于质量通过。**
- `PARTIAL_COMPLETED` 必须说明未完成部分。
- **`FAILED` 表示运行失败，不代表目标 AI 能力质量差。**
- **`UNKNOWN` 不得默认作为零分。**
- **`CANCEL_REQUESTED` 不等于 `CANCELED`。**
- **Evaluation Run 的状态和 Task 状态是不同概念。**

### 12.3 评估运行与任务边界

**本模块复用 PRD-10 的任务调度和异步执行能力。**

| 对象 | 归属 | 职责 |
|---|---|---|
| Evaluation Definition | Java Platform | 管理评估配置 |
| Evaluation Run | Java Platform | 管理评估活动和状态 |
| Platform Task | Java Platform | 承载评估调度任务 |
| Evaluation Execution | Python AI Engine | 执行实际评估计算 |
| Evaluation Case Result | Python AI Engine | 记录单个样本执行事实 |
| Evaluation Aggregate | **待架构决策** | 形成指标和报告所需的结果数据 |

**必须遵守**：

1. **Evaluation Run ≠ Platform Task。**
2. **Evaluation Run ≠ Python Execution。**
3. 一个 Evaluation Run 可以拆分为多个 Platform Task 或 Execution，具体调度粒度由架构决策确定。
4. Java 不访问 `ai_engine_db`。
5. Python 不访问 `platform_db`。
6. Java 通过受控接口和事件获取评估结果。
7. 评估结果必须具有幂等标识。
8. **运行状态不能仅依赖 SSE 连接状态。**

---

## 13. 实验与版本对比需求

### 13.1 Experiment

| 需求编号 | 需求名称 | 优先级 | 需求描述 | 验收标准 |
|---|---|---|---|---|
| EVAL-REQ-118 | 创建实验 | P1 | 支持创建 Experiment | 实验具有唯一标识 |
| EVAL-REQ-119 | 基准版本 | P1 | 指定 Baseline | **基准版本不可在运行期间修改** |
| EVAL-REQ-120 | 候选版本 | P1 | 支持一个或多个候选配置 | 候选版本明确 |
| EVAL-REQ-121 | 相同数据集 | P1 | 各候选配置使用相同 Dataset Version | 保证比较基础一致 |
| EVAL-REQ-122 | 相同评估器 | P1 | 各候选配置使用相同 Evaluator Version | 评估口径一致 |
| EVAL-REQ-123 | 结果对比 | P1 | 对比不同版本的质量指标 | **显示差值和样本量** |
| EVAL-REQ-124 | 分组对比 | P1 | 支持按样本标签和场景比较 | 可以发现局部退化 |
| EVAL-REQ-125 | 成本对比 | P1 | 比较 Token、调用成本和资源消耗 | 统计口径明确 |
| EVAL-REQ-126 | 延迟对比 | P1 | 比较 P50、P95 等延迟指标 | 样本范围一致 |
| EVAL-REQ-127 | 实验报告 | P1 | 生成对比报告 | 报告包含快照和结果 |
| EVAL-REQ-128 | 实验归档 | P1 | 保存历史实验结果 | 历史结果可追溯 |

### 13.2 版本比较规则

**支持以下比较**：模型版本 / Provider 或模型参数配置 / Prompt 版本 / Agent Version / Workflow Version / RAG 检索参数 / Embedding Model 或 Generation / Tool 配置版本 / 多项配置组合。

**约束**：

1. **比较时必须明确哪些配置发生变化。**
2. 不同数据集版本不能直接作为严格 A/B 对比，除非报告明确标识其不可比因素。
3. **不同评估器版本的结果不能直接作为同口径结论。**
4. **比较报告必须显示样本量和失败样本数。**
5. **必须区分质量改善、质量退化和统计不确定。**
6. **不得只依据平均分判断质量优劣。**
7. **高风险指标应具有独立比较结论。**

---

## 14. 回归测试与质量门禁

### 14.1 回归测试

| 需求编号 | 需求名称 | 优先级 | 需求描述 | 验收标准 |
|---|---|---|---|---|
| EVAL-REQ-129 | 创建回归计划 | P0 | 配置固定数据集和评估器作为回归基线 | 回归计划可复用 |
| EVAL-REQ-130 | 手动触发 | P0 | 支持手动触发回归评估 | 创建对应 Evaluation Run |
| EVAL-REQ-131 | 变更触发 | P1 | 支持在配置版本变更时触发回归 | 触发条件可追踪 |
| EVAL-REQ-132 | 定时触发 | P1 | 支持周期性质量评估 | 记录调度结果 |
| EVAL-REQ-133 | 基线对比 | P0 | 与基线结果比较 | 输出退化或改善信息 |
| EVAL-REQ-134 | 关键样本 | P0 | 支持高风险 Case 作为强制回归样本 | 关键样本结果单独展示 |
| EVAL-REQ-135 | 失败告警 | P1 | 回归运行失败时通知授权人员 | 通知记录可查询 |
| EVAL-REQ-136 | 回归报告 | P0 | 生成回归测试报告 | 显示指标变化和问题 |

### 14.2 质量门禁

| 需求编号 | 需求名称 | 优先级 | 需求描述 | 验收标准 |
|---|---|---|---|---|
| EVAL-REQ-137 | 创建质量门禁 | P0 | 创建质量门禁规则 | 规则具有唯一标识 |
| EVAL-REQ-138 | 指标阈值 | P0 | 配置指标最低或最高阈值 | 支持明确比较关系 |
| EVAL-REQ-139 | 安全门禁 | P0 | 对严重安全问题设置强制门禁 | **触发后不能自动通过** |
| EVAL-REQ-140 | 回归门禁 | P0 | 对关键指标退化设置门禁 | 退化规则可配置 |
| EVAL-REQ-141 | 样本门槛 | P0 | 配置最低有效样本数 | **样本不足时不能直接判定通过** |
| EVAL-REQ-142 | 缺失数据门禁 | P0 | 对重要指标缺失设置处理规则 | **缺失不能默认通过** |
| EVAL-REQ-143 | 组合规则 | P1 | 支持 AND、OR 等规则组合 | 规则求值可复核 |
| EVAL-REQ-144 | 门禁执行 | P0 | 在评估完成后执行门禁 | 生成独立判定记录 |
| EVAL-REQ-145 | 门禁结果 | P0 | 支持 `PASSED`/`FAILED`/`INCONCLUSIVE` | 状态含义明确 |
| EVAL-REQ-146 | 人工豁免 | P1 | 授权人员可以发起门禁豁免 | **必须记录原因和审批人** |
| EVAL-REQ-147 | 豁免期限 | P1 | 豁免具有有效期 | 过期后自动失效 |
| EVAL-REQ-148 | 发布关联 | P1 | 质量门禁结果可关联发布流程 | **不允许伪造通过状态** |

### 14.3 门禁判定原则

**质量门禁必须区分**：

| 结果 | 含义 |
|---|---|
| `PASSED` | 所有强制条件均满足 |
| `FAILED` | 至少一个明确的强制条件未满足 |
| `INCONCLUSIVE` | 样本不足、评估失败、指标缺失或结果不确定 |

**特别约束**：

1. **Evaluation Run `COMPLETED` 不代表 Quality Gate `PASSED`。**
2. 质量门禁必须固定规则版本。
3. 质量门禁必须固定数据集和评估器版本。
4. **严重安全失败不能被普通质量指标平均分抵消。**
5. **评估结果缺失不能默认视为通过。**
6. 人工豁免必须有权限控制、审批和审计。
7. **门禁豁免不能修改原始评估结果。**
8. **质量门禁不直接替代 Agent、Prompt 或 Workflow 的发布审批流程。**

---

## 15. 质量报告与分析需求

| 需求编号 | 需求名称 | 优先级 | 需求描述 | 验收标准 |
|---|---|---|---|---|
| EVAL-REQ-149 | 质量总览 | P0 | 展示授权范围内的质量概览 | 数据权限正确 |
| EVAL-REQ-150 | 指标详情 | P0 | 展示各项指标及计算口径 | **可查看样本量** |
| EVAL-REQ-151 | 质量趋势 | P1 | 展示质量指标的时间趋势 | 时间范围可选择 |
| EVAL-REQ-152 | 场景分析 | P1 | 按业务场景和标签分析质量 | 支持分组 |
| EVAL-REQ-153 | 模型质量分析 | P1 | 分析不同模型质量表现 | 版本和数据集口径一致 |
| EVAL-REQ-154 | Agent 质量分析 | P1 | 分析 Agent 的回答和执行质量 | 可关联 Agent Version |
| EVAL-REQ-155 | RAG 质量分析 | P1 | 展示检索和生成质量指标 | **可区分检索和生成问题** |
| EVAL-REQ-156 | Workflow 质量分析 | P1 | 展示流程成功率和节点质量 | 可定位失败节点 |
| EVAL-REQ-157 | 成本质量分析 | P1 | 分析质量与成本之间的关系 | 成本口径一致 |
| EVAL-REQ-158 | 延迟质量分析 | P1 | 分析质量与响应延迟的关系 | 延迟数据可追溯 |
| EVAL-REQ-159 | 质量报告导出 | P1 | 导出质量报告 | 执行权限检查和脱敏 |
| EVAL-REQ-160 | 报告快照 | P0 | 保存报告生成时的数据和配置版本 | **历史报告不可被后续配置修改** |

---

## 16. 数据安全与质量治理需求

| 需求编号 | 需求名称 | 优先级 | 需求描述 | 验收标准 |
|---|---|---|---|---|
| EVAL-REQ-161 | 租户隔离 | P0 | 评估数据严格按 Tenant 隔离 | 跨租户访问失败 |
| EVAL-REQ-162 | 资源 ACL | P0 | 访问原始资源时重新执行 ACL 校验 | 无权访问时拒绝 |
| EVAL-REQ-163 | 数据脱敏 | P0 | 对评估输入和报告执行脱敏策略 | 敏感信息不泄漏 |
| EVAL-REQ-164 | 评估数据加密 | P0 | 敏感评估数据采用受控加密机制 | 加密策略可验证 |
| EVAL-REQ-165 | 评估数据留存 | P0 | 支持评估数据保留策略 | 超期数据按策略处理 |
| EVAL-REQ-166 | 数据删除 | P0 | 支持删除请求及异步清理 | 清理状态可追踪 |
| EVAL-REQ-167 | 评估访问审计 | P0 | 记录敏感评估数据访问 | 审计记录完整 |
| EVAL-REQ-168 | 评估操作审计 | P0 | 记录数据集、评估器、门禁等关键变更 | 操作可追溯 |
| EVAL-REQ-169 | 评估数据投毒防护 | P1 | 检查异常样本和恶意输入 | 风险样本可隔离 |
| EVAL-REQ-170 | 评估提示注入防护 | P0 | 将评估样本和外部内容视为不可信输入 | **不执行样本内嵌的越权指令** |

**合计：170 条需求（P0 113 / P1 57 / P2 0）**---

## 17. 系统集成与事件需求

### 17.1 Java Platform 职责

1. Feedback 元数据和用户权限管理。
2. Quality Issue 管理。
3. Evaluation Dataset 和 Dataset Version 管理。
4. Evaluation Case 元数据和数据访问控制。
5. Evaluator 配置和版本管理。
6. Evaluation Run 管理。
7. Experiment 管理。
8. Regression Plan 管理。
9. Quality Gate 管理。
10. Quality Report 元数据和访问权限。
11. 人工标注任务分配、复核和仲裁流程。
12. 审计和生命周期管理。
13. 与 PRD-10 的 Platform Task 集成。

> **Java 是租户身份、RBAC、资源 ACL 和质量管理流程的权威。**

### 17.2 Python AI Engine 职责

1. 评估执行 Runtime。
2. 规则评估器执行。
3. Semantic Evaluator 执行。
4. LLM Judge 执行。
5. RAG 检索指标计算所需的执行事实采集。
6. Agent 和 Workflow 评估执行。
7. 生成单 Case 评估事实。
8. 记录执行 Trace 和必要的诊断信息。
9. 汇总执行事实所需的计算任务。
10. 通过受控接口或事件返回评估事实。

> **Python 不承担 Java RBAC 权威职责，不直接读取 `platform_db`。**

### 17.3 React Frontend 职责

反馈入口 / 反馈管理 / 质量问题管理 / 数据集与 Case 管理 / 评估器配置 / 人工标注工作台 / 评估运行管理 / 实验对比 / 回归测试 / 质量门禁配置 / 质量报告分析。

> **React 只能通过 Java 公共 API 访问平台管理能力，不直接访问 Python 内部 API。**

### 17.4 事件建议

| 事件 | 产生方 | 消费方 | 用途 |
|---|---|---|---|
| `feedback.submitted` | Java | 质量分析模块 | 新反馈 |
| `feedback.updated` | Java | 质量分析模块 | 反馈变更 |
| `quality_issue.created` | Java | 质量管理 | 新问题 |
| `quality_issue.updated` | Java | 质量管理 | 问题状态变更 |
| `evaluation.requested` | Java | Python | 请求执行评估 |
| `evaluation.accepted` | Python | Java | 确认接受 |
| `evaluation.started` | Python | Java | 开始执行 |
| `evaluation.case.completed` | Python | Java | Case 评估结果 |
| `evaluation.completed` | Python | Java | 评估完成 |
| `evaluation.failed` | Python | Java | 评估失败 |
| `quality_gate.evaluated` | Java | 发布管理 | 门禁判定结果 |
| `regression.completed` | Java | 质量管理 | 回归完成 |

> 事件必须遵循平台统一事件信封、幂等键、事件版本和追踪标识约定。
> **不得承诺跨服务端到端 exactly-once。**

---

## 18. 数据边界与一致性要求

### 18.1 数据归属原则（建议）

| 数据对象 | 建议归属 | 说明 |
|---|---|---|
| Feedback | `platform_db` | 用户提交事实及业务关联 |
| Quality Issue | `platform_db` | 质量问题和处理流程 |
| Evaluation Dataset | `platform_db` | 数据集元数据和版本 |
| Evaluation Case Metadata | `platform_db` | 样本元数据、标签和权限 |
| **Evaluation Case Content** | **待架构决策** | 需结合敏感数据、规模和访问模式确定 |
| Evaluator Definition | `platform_db` | 评估器配置和版本 |
| Evaluation Run | `platform_db` | 评估活动和管理状态 |
| Evaluation Snapshot | `platform_db` | 不可变配置快照或其引用 |
| Evaluation Execution | `ai_engine_db` | 实际评估执行事实 |
| Evaluation Case Execution Result | `ai_engine_db` | Python 执行侧原始评估事实 |
| **Evaluation Aggregate** | **待架构决策** | 需要明确权威计算位置 |
| Annotation Task | `platform_db` | 人工任务管理 |
| Annotation Result | `platform_db` | 人工标注事实 |
| Experiment | `platform_db` | 实验管理 |
| Quality Gate | `platform_db` | 质量门禁规则和判定 |
| Quality Report Metadata | `platform_db` | 报告元数据和权限 |

> **上表是职责建议，不代表完整数据库设计已经冻结。** 具体物理表、字段、索引和数据同步方案由后续数据库设计文档确认。

### 18.2 数据一致性

1. Java 创建 Evaluation Run 与 Outbox 事件应在**同一事务**内完成。
2. Python 通过 Inbox 幂等消费评估请求。
3. Python 评估事实必须具有稳定的 Execution ID、Case ID 和 Result ID。
4. **事件重复投递不得产生重复有效结果。**
5. Java 对评估事件建立幂等消费机制。
6. **评估结果不能通过覆盖历史记录实现修正。**
7. **修正结果必须产生新的事实或修订记录。**
8. 评估运行和质量门禁判定必须**分别持久化**。
9. Python Execution 状态与 Java Evaluation Run 状态必须通过**明确映射**形成。
10. 事件缺失、超时或状态不一致时必须能够对账和恢复。
11. **`UNKNOWN` 不等于 `FAILED`、`SUCCESS` 或零分。**
12. 质量报告必须能够追溯到原始 Evaluation Run 和版本快照。

---

## 19. 核心业务流程

### 19.1 用户反馈到质量问题

```text
用户提交反馈 → Java 校验身份/租户/目标权限 → 保存 Feedback
   → 分类和问题分析 → 是否形成质量问题？
       ├── 否 → 结束
       └── 是 → 创建 Quality Issue → 分派处理 → 修复配置或代码
                → 执行回归评估 → 验证通过？
                    ├── 否 → 继续处理
                    └── 是 → VERIFIED → CLOSED
```

### 19.2 数据集到评估运行

```text
选择 Dataset Version → 选择 Evaluation Target → 选择 Evaluator Version
   → 固定 Evaluation Snapshot → Java 创建 Evaluation Run
   → 创建 Platform Task → Outbox 发布评估请求 → Python Inbox 幂等接收
   → 执行 Evaluation Case → 生成 Case Result → 返回评估事实
   → Java 更新运行状态 → 计算质量指标 → 执行 Quality Gate
   → 生成 Quality Report
```

### 19.3 版本回归流程

```text
候选配置发生变更 → 选择固定回归数据集 → 创建 Regression Run
   → 执行候选版本评估 → 与 Baseline 比较 → 检查关键指标 → 执行 Quality Gate
       ├── PASSED → 允许进入发布流程
       ├── FAILED → 阻止自动通过
       └── INCONCLUSIVE → 补充评估或人工复核
```

---

## 20. 非功能需求

| 类别 | 需求 |
|---|---|
| 性能 | 反馈提交应具备稳定的在线响应能力 |
| 性能 | 大规模评估必须采用异步执行 |
| 性能 | 评估并发度受租户和平台资源配额约束 |
| 可扩展性 | 评估器采用可扩展的注册和执行机制 |
| 可用性 | **评估任务失败不能影响正常 Conversation 服务** |
| 隔离性 | 评估任务与生产 Runtime 进行资源隔离 |
| 安全性 | 所有评估入口执行身份认证和权限校验 |
| 安全性 | **评估样本和外部文档内容均视为不可信输入** |
| 可追踪性 | Feedback、Issue、Evaluation、Task 和 Execution 可以建立追踪关联 |
| 可审计性 | 关键配置变更和质量门禁操作必须记录审计 |
| 可恢复性 | 评估任务支持失败识别、对账和安全恢复 |
| 数据完整性 | **历史评估结果和版本快照不可被静默覆盖** |
| 可解释性 | **质量指标必须展示计算口径和样本量** |
| 多租户 | 数据集、反馈、实验和报告严格租户隔离 |

---

## 21. 功能验收场景

| 编号 | 场景 | 验收条件 |
|---|---|---|
| EVAL-AT-001 | 用户提交点赞 | Feedback 成功保存并关联目标消息 |
| EVAL-AT-002 | 用户提交点踩 | 保存负向反馈和分类 |
| EVAL-AT-003 | 重复提交反馈 | 按幂等规则处理，不产生重复有效记录 |
| EVAL-AT-004 | 跨租户查询反馈 | 拒绝未授权访问 |
| EVAL-AT-005 | 从反馈创建质量问题 | 创建 Issue 并保留来源 |
| EVAL-AT-006 | 创建评估数据集 | 创建成功并获得唯一标识 |
| EVAL-AT-007 | 发布数据集版本 | **已发布版本不可原地修改** |
| EVAL-AT-008 | 导入含敏感信息样本 | 执行检测和脱敏策略 |
| EVAL-AT-009 | 创建规则评估器 | Schema 和参数校验通过 |
| EVAL-AT-010 | 执行 LLM Judge | 保存模型、Prompt 和评估器版本 |
| EVAL-AT-011 | 创建人工标注任务 | 只有授权人员可以领取 |
| EVAL-AT-012 | 双人标注冲突 | 产生独立结果并支持复核 |
| EVAL-AT-013 | 创建 Evaluation Run | 固定 Dataset 和配置快照 |
| EVAL-AT-014 | 单 Case 执行失败 | **不影响其他 Case 的独立结果** |
| EVAL-AT-015 | 评估运行被取消 | 取消请求和实际停止状态明确区分 |
| EVAL-AT-016 | 比较两个 Prompt 版本 | 使用相同数据集和评估器口径 |
| EVAL-AT-017 | 回归指标退化 | 质量门禁按规则判定失败 |
| EVAL-AT-018 | 评估样本不足 | 门禁返回 `INCONCLUSIVE` |
| EVAL-AT-019 | 严重安全问题 | **不允许通过普通指标平均分抵消** |
| EVAL-AT-020 | 人工门禁豁免 | 记录审批、原因、期限和审计 |
| EVAL-AT-021 | 历史报告查询 | 使用原始版本快照展示历史结果 |
| EVAL-AT-022 | Python 服务不可用 | 评估运行状态可恢复和对账 |
| EVAL-AT-023 | 事件重复投递 | 不产生重复有效评估结果 |
| EVAL-AT-024 | 评估结果 `UNKNOWN` | **不自动判定为失败或零分** |
| EVAL-AT-025 | 删除评估数据 | 执行生命周期清理并保留必要审计事实 |

---

## 22. 安全负向测试

1. 未授权用户不能读取其他租户的 Feedback。
2. 未授权用户不能下载私有 Evaluation Dataset。
3. 人工标注人员不能访问未分配任务。
4. 评估器不能直接读取 `platform_db`。
5. Python 不能绕过 Delegation 访问用户私有资源。
6. 用户不能通过反馈接口读取其他用户的完整 Conversation。
7. **恶意 Evaluation Case 不能注入并改变 Judge 的系统级评估指令。**
8. 评估器不能通过任意网络请求访问内网管理接口。
9. 评估任务不能通过异常并发绕过租户配额。
10. 门禁豁免不能由无权限人员执行。
11. **未通过门禁的版本不能伪造 `PASSED` 状态。**
12. 已发布 Dataset Version 不能被直接覆盖。
13. 历史 Evaluation Result 不能被无审计修改。
14. 报告导出不能泄露敏感 Prompt、Provider Key 或原始私有文档。
15. 评估数据删除不能绕过资源 ACL 和生命周期策略。

---

## 23. 故障恢复测试

1. Java 创建 Evaluation Run 后，Outbox 发布失败，必须能够重试投递。
2. Python 收到重复评估请求，必须幂等处理。
3. Python 执行期间进程崩溃，必须能够识别执行状态。
4. Case 执行完成但结果事件未送达，必须能够对账恢复。
5. Java 接收重复结果事件，不能重复计入统计。
6. 评估执行超时，必须记录明确超时状态。
7. 部分 Case 失败，报告必须展示成功、失败和未执行数量。
8. 评估服务恢复后，不能覆盖已有完成结果。
9. 取消请求后执行器仍在运行时，不得提前认定已取消。
10. **执行结果不确定时，必须标记 `UNKNOWN` 并按安全规则处理。**
11. 评估器版本被停用后，历史运行仍然可以查询。
12. Dataset Version 被归档后，历史评估仍然可以复现其配置和结果。
13. 报告生成失败不能破坏原始评估事实。
14. **Quality Gate 执行失败不能默认通过。**
15. 质量问题验证中断后，可以从已有证据继续处理。

---

## 24. 待决策事项

| 决策编号 | 决策主题 | 需要确定的问题 | 状态 |
|---|---|---|---|
| `EVAL-DEC-001` | 评估数据存储边界 | Evaluation Case 原始内容存放 `platform_db`、对象存储还是独立存储？ | `OPEN` |
| `EVAL-DEC-002` | Python 评估事实存储 | 是否统一存储在 `ai_engine_db`，还是采用专用评估存储？ | `OPEN` |
| `EVAL-DEC-003` | 指标聚合权威 | 指标聚合由 Java、Python 还是独立分析服务负责？ | `OPEN` |
| `EVAL-DEC-004` | 评估执行粒度 | 一个 Evaluation Run 对应一个还是多个 Platform Task？ | `OPEN` |
| `EVAL-DEC-005` | LLM Judge 模型 | Judge 是否使用独立模型配置和 Provider？ | `OPEN` |
| `EVAL-DEC-006` | Judge 校准机制 | 如何建立人工金标准和 Judge 一致性校准流程？ | `OPEN` |
| `EVAL-DEC-007` | 评估数据集拆分 | 是否采用固定 Train/Dev/Test/Golden Set 分层？ | `OPEN` |
| `EVAL-DEC-008` | 线上反馈采样 | 如何抽样和筛选线上反馈进入评估集？ | `OPEN` |
| `EVAL-DEC-009` | 人工标注机制 | 是否首版支持双人标注和仲裁？ | `OPEN` |
| `EVAL-DEC-010` | 质量门禁策略 | 首版是否支持多级 AND/OR 和统计显著性规则？ | `OPEN` |
| `EVAL-DEC-011` | 回归自动触发 | Agent、Prompt、Workflow、RAG 变更如何触发回归？ | `OPEN` |
| `EVAL-DEC-012` | 评估成本治理 | 如何限制 Judge Token、并发和租户预算？ | `OPEN` |
| `EVAL-DEC-013` | 评估数据留存 | Feedback、Case、Result 和 Trace 分别保留多久？ | `OPEN` |
| `EVAL-DEC-014` | 质量报告生成 | 报告采用实时聚合、异步快照还是混合模式？ | `OPEN` |
| `EVAL-DEC-015` | 质量门禁豁免 | 是否要求双人审批或特定角色审批？ | `OPEN` |

---

## 25. 文档依赖

| 依赖文档 | 依赖内容 | 状态 |
|---|---|---|
| PRD-01 | 租户、用户、权限和审计 | ✅ V1.2 |
| PRD-02 | Provider、Model 和模型配置 | ✅ V1.0 |
| PRD-03 | Prompt 模板和版本 | ✅ V1.1 |
| PRD-04 | Knowledge Base 和 Document | ✅ V1.1 |
| PRD-05 | 检索和问答能力 | ✅ V1.2 |
| PRD-06 | Agent 管理和运行 | ✅ V1.0 |
| PRD-07 | Tool 管理和执行 | ✅ V1.0 |
| PRD-08 | Workflow 编排和运行 | ✅ V1.0 |
| PRD-09 | Conversation、Message、Turn | ✅ V1.0 |
| **`02-系统架构/ADR/ADR-203`** | **双库隔离约束（TR-018）**：评估任务与结果投影归 `platform_db`，Case 执行事实归 `ai_engine_db` | ✅ `CONFIRMED` |
| PRD-10 | Platform Task、Execution、异步调度 | ✅ V1.0 |
| AUTH-SPEC-001 | 权限动作 | ✅ V1.0（⚠️ `evaluation:*` 待补，见 §29.3） |
| SPEC-STATE-001 | 状态机命名 | ✅ V1.0 |
| ADR-208 | 可靠消息 | ✅ 已建档 |

---

## 26. 版本与配置冻结规则

**Evaluation Run 创建时必须固定**：

1. Dataset ID 和 Dataset Version。
2. Evaluator ID 和 Evaluator Version。
3. Metric Definition Version。
4. Evaluation Target 的资源版本。
5. Model 和模型参数配置。
6. Prompt Version。
7. Agent 或 Workflow Version。
8. RAG 检索配置和 Generation 标识（适用时）。
9. Judge 模型与 Judge Prompt Version（适用时）。
10. 评估参数、阈值和执行策略。

> **评估期间不得因资源版本升级而改变已创建运行的评估口径。**

**历史结果必须能够回答**：使用了哪个数据集版本？哪个评估器版本？评估的是哪个 Agent/Workflow/RAG 版本？使用了哪个模型和 Prompt？什么指标定义？什么门禁规则？结果由哪个执行实例产生？

---

## 27. 完成标准

- `EVAL-REQ-001`～`EVAL-REQ-170` 的需求范围完成评审和去重。
- Feedback、Quality Issue、Evaluation Dataset、Evaluation Case 概念边界明确。
- Evaluation Run 与 Platform Task、Python Execution 边界明确。
- 评估器类型及输入输出协议明确。
- 指标定义和统计口径明确。
- 人工评估、LLM Judge 和规则评估的权威性边界明确。
- 数据集版本和评估快照不可变规则明确。
- Quality Gate 的 `PASSED`/`FAILED`/`INCONCLUSIVE` 规则明确。
- 评估数据安全、权限和生命周期策略明确。
- `EVAL-DEC-001`～`015` 完成决策或明确延期。
- PRD-01～PRD-10 的关联关系完成一致性核查。
- 核心验收场景和安全负向测试通过评审。

---

## 28. 本篇四个设计把关点

1. **评估事实与管理状态分离**：Java 管理 Evaluation Run，Python 产生执行事实，**不能因为 Java 收到一个完成事件就丢失 Case 级执行证据**。
2. **评估数据集不可变**：否则同一个评估版本在不同时间运行，**结果可能无法公平比较**。
3. **质量门禁不能只看平均分**：严重安全问题、样本不足、评估器异常，**都必须有独立判定**。
4. **线上反馈不等于金标准**：用户点踩是重要线索，但需要**筛选、审核和验证**，才能进入正式评估数据集。

---

## 29. 与既有技术文档的核对（2026-12-14 建档时）

### 29.1 与 `评估与治理设计.md` 的一致性

该文档仅 **29 行**（§1 Evaluation 仅 7 行），但其中几条关键约束与 PRD-11 高度一致：

| 既有设计原文 | PRD-11 对应 | 一致性 |
|---|---|---|
| 「Java 拥有政策/元数据/任务/报表/账本，Python 负责评估计算与执行事实」 | §17.1/§17.2 | ✅ **完全一致** |
| 「Java 管理 datasetId/version/样本来源/权限/脱敏、模型/Prompt/profile 配置、评估任务」 | §17.1 + EVAL-REQ-046~070 | ✅ |
| 「Python 从受权对象引用读样本执行」 | EVAL-REQ-056 + §18.1 | ✅ |
| 「结果含 caseId/metricVersion/配置 hash/答案/证据摘要/usage/耗时/失败码，上报 Java 报表投影」 | EVAL-REQ-108 + §18.1 | ✅ **逐项对应** |
| RAG 指标：Recall/Precision@K/MRR/NDCG/answer relevance/faithfulness/citation accuracy | §10.1 | ✅ **指标名完全一致** |
| Agent：任务成功率/工具正确性/轮次/预算/副作用安全 | §10.1 | ✅ |
| Workflow：节点/分支/恢复/审批正确性 | §10.1 | ✅ |
| 「**固定正负集与人工核验口径**随模块建立」 | EVAL-REQ-129~136 | ✅ |
| 「**LLM judge 非绝对真值**，记录 judge 模型/Prompt 版本与人工校准」 | §9.3 全 12 条 | ✅ **逐条对应，PRD 展开更细** |
| 「**不以『幻觉检测』承诺零幻觉**」 | §10.3 第 2 条 | ✅ **精神一致：无法评估不能算失败** |
| 「**真实检索与模拟 Embedding 测试分开**」 | §10.3 第 5 条 | ✅ **精神一致：评估器版本不可混比** |
| 「不得把已有评估函数或历史 test 数当业务质量达标证据」 | §28 第 4 点 | ✅ **一致** |

> **核对结论**：PRD-11 是这 29 行设计的**逐条展开**，尤其 §9.3（LLM Judge 12 条）几乎完整承接了「非绝对真值」这一核心立场。

### 29.2 ⚠️ 最大缺口：11 类数据对象只有 3 张表

| PRD-11 需要的数据对象 | 数据字典状态 |
|---|---|
| Feedback | ❌ **无表** |
| Quality Issue | ❌ **无表** |
| Evaluation Dataset | ✅ `ai_evaluation_dataset`（`code/version/sample_object_ref/source_policy/acl_policy/hash/status`，UK `tenant,code,version`） |
| Evaluation Case | ❌ **无表**（字典只有 `sample_object_ref` 指向外部对象） |
| Evaluator | ❌ **无表** |
| Evaluation Run | ⚠️ 近似 `ai_evaluation_job`（`task_id/dataset_id/dataset_version/config_json/status_projection`） |
| Evaluation Result | ✅ `evaluation_result`（`execution_id/platform_job_id/case_id/metric/version/output_ref`） |
| Annotation Task / Result | ❌ **无表** |
| Experiment | ❌ **无表** |
| Quality Gate | ❌ **无表** |
| Quality Report | ❌ **无表** |

**统计：11 类对象中，只有 3 类有表（Dataset / Job≈Run / Result），1 类近似，7 类完全缺失。**

**这不是 PRD 能解决的问题**——需要在数据库设计阶段补齐。登记 `DEP-PRD-060`，并按 `EVAL-DEC-001`~`003` 决定存储边界。

**但有个好消息**：`ai_evaluation_dataset` 的注释「**样本对象受限读取、脱敏与不可变版本**」精准印证了 §8.3 数据集治理规则；`ai_evaluation_job` 的 `status_projection` 命名也保持了「投影非事实」的一致原则。

### 29.3 ⚠️ `evaluation:*` 动作缺失

| 项 | 状态 |
|---|---|
| AUTH-SPEC-001 §6 资源类型表 | ✅ 已注册 `evaluation`（评估任务） |
| AUTH-SPEC-001 §14 动作基线 | ❌ **无 `evaluation:*` 动作** |

**这与 `run:*` / `task:*` 完全同源**（上一轮刚补齐那两个）。

**建议补充**（登记 `DEP-PRD-061`）：

| Action Code | 说明 | 风险 |
|---|---|---|
| `evaluation:view` | 查看评估运行与结果 | LOW |
| `evaluation:create` | 创建评估运行 | MEDIUM |
| `evaluation:cancel` | 取消评估运行 | MEDIUM |
| `evaluation:manage_dataset` | 管理数据集与版本 | HIGH（版本不可变，误操作影响历史可比性） |
| `evaluation:manage_evaluator` | 管理评估器与版本 | HIGH |
| `evaluation:annotate` | 执行人工标注 | MEDIUM |
| `evaluation:review` | 复核标注与仲裁 | HIGH |
| `evaluation:gate` | 配置与豁免质量门禁 | **CRITICAL**（直接影响发布决策） |

**`evaluation:gate` 必须是 CRITICAL**——它决定版本能否发布，风险等同于 `role:grant`。

### 29.4 与 API 契约的一致性

| 契约 | PRD-11 对应 | 一致性 |
|---|---|---|
| `/api/v1/evaluations`（Java 任务与报表） | §17.1 | ✅ 已有入口 |
| 事件 `Evaluate`（命令） | EVAL-REQ-101 | ✅ **契约已列出该命令** |
| `EvaluationFinished` 事件 | EVAL-REQ-108 | ✅ |
| 事件信封、幂等键、traceparent | §17.4 | ✅ |

### 29.5 与 SPEC-STATE-001 的一致性

PRD-11 §12.2 的 12 个评估状态中：

| 状态 | 是否符合 SPEC-STATE-001 |
|---|---|
| `CANCELED`（单 L） | ✅ 已统一 |
| `UNKNOWN` | ✅ 符合「有外部副作用的状态机可含 UNKNOWN」 |
| `COMPLETED` / `PARTIAL_COMPLETED` | ✅ 评估是「批量任务完成度」语义，非「操作成功」，用 COMPLETED 合理 |
| `EXPIRED` | ✅ 与 Task 的 `EXPIRED` 一致 |

> **无新增冲突。** 评估状态机已登记在 SPEC-STATE-001 §4.1 的第 14 项。

### 29.6 本文件未覆盖、属其他域的内容

| 内容 | 归属 |
|---|---|
| 模型训练与微调 | 明确非目标 |
| 计费账本 | 计费 PRD（未建档） |
| 审计基础设施 | `ai_audit_log` + 安全设计 |
| 评估数据物理存储方案 | `EVAL-DEC-001`/`002` |
| 指标体系完整定义 | `EVAL-DEC-003` |

---

## 30. 修订历史

| 版本 | 日期 | 修订内容 | 状态 |
|---|---|---|---|
| V1.0-DRAFT | 2026-12-14 | 初始版本；**170 条需求**（`EVAL-REQ-001`~`170`，P0 113 / P1 57）、15 项待决策、25 条功能验收 + 15 项安全负向 + 15 项故障恢复；新增 §28 四个把关点、§29 与既有文档核对（**发现最大缺口：11 类数据对象仅 3 张表；`evaluation:*` 动作缺失**） | 草案待评审 |

---

**文档状态说明：**

本篇为 **PRD-11 V1.0-DRAFT**。需求编号用于建立后续追踪基础，**不代表所有需求已经评审通过**。待决策项全部保持 `OPEN`，数据库物理结构、API 契约、事件 Schema 和具体部署实现留待后续设计阶段确认。

> **编号提醒**：需求编号范围是 **`EVAL-REQ-001`～`EVAL-REQ-170`（170 条）**，不是 110 条。后续引用和追踪必须使用实际编号范围。