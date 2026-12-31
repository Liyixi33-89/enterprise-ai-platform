import { beforeEach, describe, expect, it, vi } from 'vitest';
import { queryClient } from '@/app/query-client';
import { queryKeys } from '@/api/query-keys';
import { hasAccessToken, setAccessToken } from '@/services/api-client';
import { useAuthStore } from '@/stores/auth-store';
import { registerSessionCleanup, sessionCleanupCount } from '@/stores/session-cleanup';

const USER_A = {
  userId: '100',
  tenantId: '7',
  roles: ['TENANT_ADMIN'],
  permissions: ['tenant:view', 'prompt:update'],
  authEpoch: 3,
  authorizationEpoch: 12,
};

function mockFetch(status: number, body: unknown) {
  const response = {
    ok: status < 400,
    status,
    headers: new Headers({ 'Content-Type': 'application/json' }),
    text: async () => JSON.stringify(body),
  } as unknown as Response;
  const spy = vi.fn(async () => response);
  vi.stubGlobal('fetch', spy);
  return spy;
}

function seedCache(): void {
  queryClient.setQueryData(queryKeys.prompts({ tenantId: '7', userId: '100' }), [{ id: '1' }]);
  queryClient.setQueryData(queryKeys.agentVersions({ tenantId: '7', userId: '100' }, 'a1'), []);
}

describe('身份缓存隔离（ARCH-004 §6.3/§6.5/§8.4）', () => {
  beforeEach(() => {
    setAccessToken(null);
    useAuthStore.setState({ user: null, token: null, loading: false });
    queryClient.clear();
    vi.unstubAllGlobals();
  });

  it('Query Key 含租户维度，不同租户不共享缓存', () => {
    const a = queryKeys.prompts({ tenantId: '7', userId: '100' });
    const b = queryKeys.prompts({ tenantId: '8', userId: '100' });
    expect(a).not.toEqual(b);
    expect(a).toContain('7');
    expect(queryKeys.execution({ tenantId: '7', userId: '100' }, 'r1')).toContain('7');
  });

  it('登出清理 Query Cache + 令牌 + 注册的临时状态', async () => {
    mockFetch(200, {
      data: { accessToken: 'jwt-a', refreshToken: '', expiresIn: 1800, user: USER_A },
      traceId: 't',
    });
    await useAuthStore.getState().login('alice', 'secret');
    seedCache();
    expect(queryClient.getQueryCache().getAll().length).toBeGreaterThan(0);

    const cleanup = vi.fn();
    registerSessionCleanup(cleanup);

    useAuthStore.getState().logout();

    expect(queryClient.getQueryCache().getAll()).toHaveLength(0);
    expect(useAuthStore.getState().token).toBeNull();
    expect(hasAccessToken()).toBe(false);
    expect(cleanup).toHaveBeenCalledTimes(1);
    expect(sessionCleanupCount()).toBe(0);
  });

  it('权限 epoch 变化时清理缓存（撤权后不展示旧数据）', async () => {
    setAccessToken('jwt-a');
    useAuthStore.setState({ user: USER_A, token: 'jwt-a', loading: false });
    seedCache();
    expect(queryClient.getQueryCache().getAll().length).toBeGreaterThan(0);

    // 服务端返回授权 epoch 递增 → 权限上下文已变化
    mockFetch(200, {
      data: { ...USER_A, authorizationEpoch: 13, permissions: ['tenant:view'] },
      traceId: 't',
    });
    await useAuthStore.getState().fetchMe();
    expect(queryClient.getQueryCache().getAll()).toHaveLength(0);
    expect(useAuthStore.getState().can('prompt:update')).toBe(false);
  });

  it('权限 epoch 未变化时 fetchMe 不清空缓存', async () => {
    setAccessToken('jwt-a');
    useAuthStore.setState({ user: USER_A, token: 'jwt-a', loading: false });
    seedCache();
    mockFetch(200, { data: { ...USER_A, roles: ['TENANT_ADMIN', 'AUDITOR'] }, traceId: 't' });
    await useAuthStore.getState().fetchMe();
    expect(queryClient.getQueryCache().getAll().length).toBeGreaterThan(0);
  });

  it('invalidateSession 执行与登出同等的 6 步清理', () => {
    setAccessToken('jwt-a');
    useAuthStore.setState({ user: USER_A, token: 'jwt-a', loading: false });
    seedCache();
    const cleanup = vi.fn();
    registerSessionCleanup(cleanup);
    useAuthStore.getState().invalidateSession();
    expect(cleanup).toHaveBeenCalledTimes(1);
    expect(queryClient.getQueryCache().getAll()).toHaveLength(0);
    expect(useAuthStore.getState().user).toBeNull();
  });

  it('重新登录前清理上一次身份的残留缓存', async () => {
    setAccessToken('jwt-old');
    useAuthStore.setState({ user: USER_A, token: 'jwt-old', loading: false });
    seedCache();
    mockFetch(200, {
      data: { accessToken: 'jwt-new', refreshToken: '', expiresIn: 1800, user: { ...USER_A, userId: '200' } },
      traceId: 't',
    });
    await useAuthStore.getState().login('bob', 'secret');
    expect(queryClient.getQueryCache().getAll()).toHaveLength(0);
    expect(useAuthStore.getState().token).toBe('jwt-new');
  });
});