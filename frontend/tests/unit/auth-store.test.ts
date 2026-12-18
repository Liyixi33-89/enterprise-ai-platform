import { beforeEach, describe, expect, it, vi } from 'vitest';
import { hasAccessToken, setAccessToken } from '@/services/api-client';
import { useAuthStore } from '@/stores/auth-store';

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

const USER = {
  userId: '100',
  tenantId: '7',
  roles: ['TENANT_ADMIN'],
  permissions: ['tenant:view', 'tenant:update'],
  authEpoch: 3,
  authorizationEpoch: 12,
};

describe('auth-store', () => {
  beforeEach(() => {
    setAccessToken(null);
    useAuthStore.setState({ user: null, token: null, loading: false });
    vi.unstubAllGlobals();
  });

  it('登录成功设置内存令牌与用户', async () => {
    mockFetch(200, {
      data: { accessToken: 'jwt-abc', refreshToken: '', expiresIn: 1800, user: USER },
      traceId: 't',
    });
    await useAuthStore.getState().login('alice', 'secret');
    expect(useAuthStore.getState().token).toBe('jwt-abc');
    expect(useAuthStore.getState().user?.userId).toBe('100');
    expect(hasAccessToken()).toBe(true);
  });

  it('登录请求投递到 Java 网关 /api/v1/auth/login', async () => {
    const spy = mockFetch(200, {
      data: { accessToken: 'jwt-abc', refreshToken: '', expiresIn: 1800, user: USER },
      traceId: 't',
    });
    await useAuthStore.getState().login('alice', 'secret', '7');
    const [url, init] = spy.mock.calls[0] as unknown as [string, RequestInit];
    expect(url).toBe('/api/v1/auth/login');
    expect(JSON.parse(init.body as string)).toEqual({
      username: 'alice',
      password: 'secret',
      tenantId: '7',
    });
  });

  it('登录失败清空令牌并抛出 ApiError', async () => {
    mockFetch(401, { error: { code: 'UNAUTHORIZED', message: 'Authentication required.' }, traceId: 't' });
    await expect(useAuthStore.getState().login('alice', 'wrong')).rejects.toSatisfy(
      (e: unknown) => e instanceof Error && e.message === 'Authentication required.',
    );
    expect(useAuthStore.getState().token).toBeNull();
    expect(hasAccessToken()).toBe(false);
  });

  it('登出清除令牌与用户', async () => {
    mockFetch(200, {
      data: { accessToken: 'jwt-abc', refreshToken: '', expiresIn: 1800, user: USER },
      traceId: 't',
    });
    await useAuthStore.getState().login('alice', 'secret');
    useAuthStore.getState().logout();
    expect(useAuthStore.getState().token).toBeNull();
    expect(useAuthStore.getState().user).toBeNull();
    expect(hasAccessToken()).toBe(false);
  });

  it('can 按权限码判断', async () => {
    mockFetch(200, {
      data: { accessToken: 'jwt-abc', refreshToken: '', expiresIn: 1800, user: USER },
      traceId: 't',
    });
    await useAuthStore.getState().login('alice', 'secret');
    expect(useAuthStore.getState().can('tenant:create')).toBe(false);
    expect(useAuthStore.getState().can('tenant:view')).toBe(true);
  });

  it('fetchMe 从 /auth/me 刷新用户信息', async () => {
    setAccessToken('jwt-abc');
    const spy = mockFetch(200, { data: USER, traceId: 't' });
    await useAuthStore.getState().fetchMe();
    const [url] = spy.mock.calls[0] as unknown as [string];
    expect(url).toBe('/api/v1/auth/me');
    expect(useAuthStore.getState().user?.roles).toEqual(['TENANT_ADMIN']);
  });
});