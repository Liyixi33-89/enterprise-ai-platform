# Document / Embedding / Retrieval / RAG设计

Java管理知识库元数据/权限/生命周期，Python执行所有处理与检索。Embedding/重排经ModelGateway，不经LangGraph包装整套KB业务。

## 1. 上传与处理

Java授权上传→文件签名/MIME/大小上限/对象隔离→DocumentVersion+Task+Outbox→Python扫描/解析/清洗→切片→Embedding→generation索引→核验manifest→Java激活→可检索。

初值20MiB/单文件、处理deadline/页数/解压比/条目限制；扫描服务不可用fail-closed。**首期格式以 `PRD-04` §6.1 为准：PDF/DOCX/DOC/TXT/Markdown/HTML/CSV**；扫描PDF无文本返回OCR_REQUIRED。**OCR 优先级以 `PRD-04` §6.1 为准：扫描版 PDF OCR = P1、图片 OCR = P1、表格结构 OCR = P2**（原「P2 OCR/多模态」表述已按需求真源更正，见 `DEP-ARCH-046`）。解析器禁止外网/宏/外部实体、独立CPU/内存/临时空间限额。

文档处理步骤保存stage/attempt/error，不用100%上传进度代表READY。解析保留真实PDF页码（1起）、其他格式标题/段落locator，无页码用null不伪造。

## 2. 切分与版本

P0定长token重叠/段落，P1递归/标题/语义/父子分块。profile=modelVersion+dimensions+metric+tokenizer+chunkPolicyHash；overlap满足0≤overlap<chunkSize≤Embedding模型上限。

原文证据不能被LLM改写后替代；清洗映射到原locator。DocumentVersion与indexGeneration分开，generation绑定固定profile。维度变化建新物理Vector索引，不混维度；仅READY且Java激活的document/generation可检索。

构建新generation期间先封锁该KB变更（首版清晰策略），核验chunk数/hash与向量后报告READY。Java决定激活，Python切检索投影；执行时授权响应绑定当前有效generation，避免丢激活事件读取旧权限。删除先Java撤权再Python清理ACK，旧向量存在也不能召回。

## 3. Pipeline与分期

```text
Query + Conversation
 → 当前Java授权/KB与profile核验
 → Query预处理（改写/多Query为P1）
 → ModelGateway Embedding
 → Retrieval mandatory filter + optional Metadata Filter
 → 向量TopK（P1 BM25/混合召回）
 → 去重/阈值
 → 可选Rerank Provider（P1）
 → ContextAssembly / Token预算 / 证据键
 → ModelGateway Chat
 → CitationVerifier
 → 答案 + 原文证据 + 阶段timings
```

默认P0向量引用闭环，P1混合/Rerank/多库/改写目标能力保留但不显示伪已启用阶段。GraphRAG/多跳/多模态后续独立排期。

## 4. 检索权限是强制条件

MandatoryFilter由服务器生成tenant、ACL允许文档/版本、有效generation、资源当前状态，用户/模型只能额外添加受控metadata eq/in/range，不能移除强制过滤。

在ANN前WHERE/RLS或安全分区执行授权过滤；HNSW窄ACL可能不足TopK，用精确搜索或有界迭代，不扩大权限凑数。召回后与输出前再核验Javaepoch/原资源权限是第二防线，不可替代前置过滤。

同tenant不等于全部可读。无证据返回INSUFFICIENT；当前原型空ACL全tenant可见与后过滤要在迁移时重新定义，不能直接用于企业私有数据。

## 5. Context与引用

本次检索产生S1..Sn/evidenceId，map绑定documentVersion/chunk/profile/locator/原文。模型只可引用map内键；未知键拒绝或明确未验证，不从模型解析出“新文档来源”。答案生成与excerpt原文分开展示。

预算=window-system/user/history/tool tokens-outputReserve-margin；历史按完整tool call/result对裁剪，证据按相关性选取并保存实际Contexthash/截断原因。过预算明确拒绝/降级，不能整段静默丢证据后自信生成。

Java授权的开发者可通过代理查看retrieval记录/Context/耗时，但仍需原文ACL；撤权停止后续正文/引用输出，已发送内容不能追回。

## 6. 质量与验收

固定≥30正例+10无证据/越权问题：Recall@5≥0.80、引用键合法率100%、人工证据支持率≥0.90（限定样本/模型/profile，非通用准确率承诺）。P1比较Embedding/切片/混合/Rerank的MRR/NDCG/faithfulness。

故障点：部分向量写成功后宕机、profile错误、窄ACL、删除并发、generation切换、对象扫描失败、幻觉引用/预算超限、撤权。现有哈希向量/简化reranker只能单测，不替代真实质量与权限验收。
