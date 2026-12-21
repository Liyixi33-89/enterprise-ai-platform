# 双后端 ER 图（目标逻辑模型）

字段/约束真源为 [数据字典](数据字典.md)。两库关系分别绘制，箭头表达逻辑关联；库内ref均带tenant复合键。跨库ID/多态对象只有API验证的弱引用，不画成数据库外键。

## 1. platform_db：管理/治理

```mermaid
erDiagram
  sys_tenant ||--o{ sys_tenant_member : owns
  sys_user ||--o{ sys_tenant_member : belongs
  sys_tenant ||--o{ sys_member_invitation : owns
  sys_role ||--o{ sys_member_invitation : invites_as
  sys_tenant_member ||--o{ sys_member_invitation : inviter_or_accepter
  sys_tenant ||--o{ sys_role : owns
  sys_tenant ||--o{ sys_permission : owns
  sys_tenant_member ||--o{ sys_user_role : holds
  sys_role ||--o{ sys_user_role : binds
  sys_role ||--o{ sys_role_permission : grants
  sys_permission ||--o{ sys_role_permission : grants
  sys_tenant ||--o{ sys_resource_acl : owns
  sys_tenant ||--o{ ai_provider_config : owns
  ai_provider_config ||--o{ ai_api_key : secures
  ai_provider_config ||--o{ ai_model_config : exposes
  ai_model_config ||--o{ ai_model_version : versions
  sys_tenant ||--o{ ai_model_route : defines
  sys_tenant ||--o{ ai_prompt : owns
  ai_prompt ||--o{ ai_prompt_version : versions
  sys_tenant ||--o{ ai_knowledge_base : owns
  ai_knowledge_base ||--o{ ai_document : contains
  ai_document ||--o{ ai_document_version : versions
  sys_tenant ||--o{ ai_agent_config : owns
  ai_agent_config ||--o{ ai_agent_version : versions
  ai_model_version ||--o{ ai_agent_version : binds
  ai_prompt_version ||--o{ ai_agent_version : binds
  ai_agent_version ||--o{ ai_agent_tool : grants
  ai_agent_version ||--o{ ai_agent_knowledge : grants
  ai_knowledge_base ||--o{ ai_agent_knowledge : binds
  ai_tool_config ||--o{ ai_tool_version : versions
  ai_tool_version ||--o{ ai_agent_tool : binds
  sys_tenant ||--o{ ai_workflow_config : owns
  ai_workflow_config ||--o{ ai_workflow_version : versions
  sys_user ||--o{ ai_conversation : owns
  ai_agent_config ||--o{ ai_conversation : serves
  sys_user ||--o{ platform_task : requests
  platform_task ||--o{ ai_evaluation_job : schedules
  sys_tenant ||--o{ ai_evaluation_dataset : owns
  ai_evaluation_dataset ||--o{ ai_evaluation_job : evaluates
  ai_model_version ||--o{ ai_usage_record : priced
  sys_user o|--o{ ai_audit_log : actor
  sys_user ||--o{ ai_approval : decides
  ai_tool_version ||--o{ ai_approval : authorizes
  ai_approval ||--o{ ai_approval_decision : records
  ai_approval ||--o| ai_approval_consumption : consumed_by
  sys_tenant ||--o{ platform_outbox : owns
  sys_tenant ||--o{ platform_inbox : owns
  sys_tenant ||--o{ sys_organization : owns
  sys_organization ||--o{ sys_organization : parents
  sys_organization ||--o{ sys_user_organization : contains
  sys_tenant_member ||--o{ sys_user_organization : joins
  sys_user ||--o{ auth_session : authenticates
  auth_session ||--o{ auth_refresh_token : rotates
  sys_tenant ||--o{ auth_delegation_issuance : issues
  sys_user ||--o{ auth_delegation_issuance : delegates
  auth_delegation_issuance ||--o| auth_delegation_revocation : revokes
  platform_task ||--o{ platform_run : spawns
  platform_run ||--o| platform_run_projection : projects
  ai_approval_policy ||--o{ ai_approval : governs
  ai_audit_log ||--o{ ai_audit_access_record : audited_by
  ai_conversation ||--o{ ai_message : contains
  ai_usage_record ||--o{ ai_billing_charge : itemizes
  ai_billing_charge ||--o{ ai_billing_adjustment : adjusts
  ai_price_version ||--o{ ai_usage_record : prices
  ai_billing_plan ||--o{ ai_usage_record : applies
  sys_tenant ||--o{ ai_budget_account : owns
  ai_budget_account ||--o{ ai_budget_reservation : reserves
  ai_budget_reservation ||--o| ai_budget_settlement : settles
  ai_usage_record ||--o| ai_budget_settlement : settled_by
  ai_usage_record ||--o{ ai_usage_correction : corrects
  sys_tenant ||--o{ ai_bill_import : imports
  ai_bill_import ||--o{ ai_bill_record : contains
  ai_bill_import ||--o{ ai_bill_reconciliation : reconciles
  ai_bill_record ||--o{ ai_bill_reconciliation : matched_by
  ai_usage_record ||--o{ ai_bill_reconciliation : referenced_by
  ai_workflow_version ||--o{ ai_workflow_node : defines
  ai_workflow_version ||--o{ ai_workflow_edge : connects
  sys_tenant ||--o{ platform_file : owns
  platform_file ||--o{ platform_file_version : versions
  platform_file ||--o{ platform_file_upload_session : uploads
  platform_file ||--o{ platform_file_deletion_job : deletes
  sys_tenant ||--o{ platform_storage_object : stores
  sys_tenant ||--o{ platform_storage_policy : governs
  sys_tenant ||--o{ api_client : owns
  api_client ||--o{ api_client_credential : authenticates
  api_client ||--o{ api_permission_scope : scopes
  sys_tenant ||--o{ integration_connection : owns
  integration_connection ||--o{ integration_connection_version : versions
  sys_tenant ||--o{ mcp_server_connection : owns
  mcp_server_connection ||--o{ mcp_discovered_tool : discovers
  ai_tool_version ||--o{ mcp_discovered_tool : promotes_to
  sys_tenant ||--o{ ops_service_metadata : owns
  ops_service_metadata ||--o{ ops_sli_definition : defines
  ops_sli_definition ||--o{ ops_slo_definition : targets
  ops_alert_rule ||--o{ ops_alert_instance : fires
  ops_alert_rule ||--o{ ops_alert_rule_version : versions
  ops_alert_instance ||--o{ ops_alert_event : logs
  ops_incident ||--o{ ops_incident_alert_link : links
  ops_alert_instance ||--o{ ops_incident_alert_link : linked
  ops_notification_policy ||--o{ ops_notification_delivery : routes
  integration_connection_version ||--o{ external_call_record : invoked_by
  api_client ||--o{ external_call_record : calls
  platform_run ||--|| ai_manifest : freezes
  sys_tenant ||--o{ ai_validation_receipt : owns
```

发布指针published_version_id不能引用另一主对象的版本；JSON内Workflow/路由资源引用由Java按tenant验证，不靠ER自动保证。

## 2. ai_engine_db：执行/索引

```mermaid
erDiagram
  engine_execution ||--o{ engine_step : records
  engine_execution ||--o{ engine_checkpoint : checkpoints
  engine_execution ||--o{ document_processing_task : processes
  document_chunk ||--o{ embedding_record : embeds
  engine_execution o|--o{ retrieval_record : retrieves
  engine_execution ||--o| agent_execution : runs
  agent_execution ||--o{ agent_execution_step : records
  engine_step ||--o{ agent_execution_step : implements
  engine_execution ||--o{ tool_execution : invokes
  engine_execution ||--o| workflow_execution : runs
  workflow_execution ||--o{ workflow_node_execution : records
  engine_step ||--o{ workflow_node_execution : implements
  conversation_context ||--o{ engine_message : holds
  conversation_context o|--o{ memory_record : scopes
  engine_execution ||--o{ evaluation_result : evaluates
  engine_execution ||--o{ engine_usage_event : measures
  engine_execution ||--o{ engine_event : streams
  engine_execution ||--o{ engine_outbox : emits
  engine_inbox ||--o{ engine_execution : commands
  engine_execution ||--o{ engine_attempt : attempts
  engine_execution ||--o{ engine_artifact : produces
  rag_generation ||--o{ rag_generation_document : includes
  rag_generation ||--o{ rag_index_build : builds
  rag_generation ||--o{ document_chunk : owns
  rag_index_profile ||--o{ embedding_record : profiles
  rag_index_profile ||--o{ rag_generation : anchors
```

engine_inbox与execution为按command/run的逻辑关联，正式约束按数据字典实施；不是依赖inbox存在就永不恢复任务。document_chunk的Java文档/KB/profile以及conversation_context的Java会话都是弱引用，不建立跨库FK。

## 3. 跨服务关系与生命周期

| 管理对象 | 执行对象 | 协作协议 |
|---|---|---|
| platform_task.run_id | engine_execution.run_id | manifest/hash、command去重、事件投影与对账 |
| ai_document_version | document_chunk/embedding_record | documentVersion/profile/generation、READY/Activate、Delete ACK |
| ai_agent_version/ai_tool_version | agent_execution/tool_execution | 冻结绑定与实时授权；审批票据参数hash/一次消费 |
| ai_workflow_version | workflow_execution | validate回执绑定definitionHash、原版本恢复 |
| ai_conversation | conversation_context/engine_message/memory_record | Java所有权+保留/删除，Python存正文/上下文 |
| ai_approval / ai_approval_decision / ai_approval_consumption | （仅 platform_db 内） | 决策与消费分离；一次性审批在 platform_db 内 CAS，不跨库 |
| ai_evaluation_job | evaluation_result | dataset/version授权、结果摘要上报 |
| ai_usage_record | engine_usage_event | callId/attempt至少一次去重入账，UNKNOWN可补报 |

共享Postgres实例不共享账号；真实权限/DDL/向量维度/删除恢复必须集成测试，ER不能证明隔离已实现。
