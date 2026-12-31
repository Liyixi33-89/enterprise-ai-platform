/**
 * Query Key 工厂（ARCH-004 §8.4 缓存隔离）。
 *
 * 每个 key 都带 `tenantId`（服务端数据的租户维度）；身份/权限变化时另行清空整个缓存，
 * key 隔离只是第二道防线。
 */

export interface QueryIdentity {
  readonly tenantId: string;
  readonly userId: string;
}

export const queryKeys = {
  /** 当前会话用户信息 */
  currentUser: (id: QueryIdentity) => ['tenant', id.tenantId, 'user', id.userId, 'me'] as const,

  tenants: () => ['platform', 'tenants'] as const,

  providers: (id: QueryIdentity) => ['tenant', id.tenantId, 'providers'] as const,
  provider: (id: QueryIdentity, providerId: string) =>
    ['tenant', id.tenantId, 'provider', providerId] as const,

  prompts: (id: QueryIdentity) => ['tenant', id.tenantId, 'prompts'] as const,
  promptVersions: (id: QueryIdentity, promptId: string) =>
    ['tenant', id.tenantId, 'prompt', promptId, 'versions'] as const,

  knowledgeBases: (id: QueryIdentity) => ['tenant', id.tenantId, 'knowledge-bases'] as const,
  documents: (id: QueryIdentity, kbId: string) =>
    ['tenant', id.tenantId, 'knowledge-base', kbId, 'documents'] as const,

  agents: (id: QueryIdentity) => ['tenant', id.tenantId, 'agents'] as const,
  agentVersions: (id: QueryIdentity, agentId: string) =>
    ['tenant', id.tenantId, 'agent', agentId, 'versions'] as const,

  tools: (id: QueryIdentity) => ['tenant', id.tenantId, 'tools'] as const,
  workflows: (id: QueryIdentity) => ['tenant', id.tenantId, 'workflows'] as const,

  executions: (id: QueryIdentity) => ['tenant', id.tenantId, 'executions'] as const,
  execution: (id: QueryIdentity, runId: string) =>
    ['tenant', id.tenantId, 'execution', runId] as const,

  evaluations: (id: QueryIdentity) => ['tenant', id.tenantId, 'evaluations'] as const,
  usage: (id: QueryIdentity) => ['tenant', id.tenantId, 'usage'] as const,
} as const;
