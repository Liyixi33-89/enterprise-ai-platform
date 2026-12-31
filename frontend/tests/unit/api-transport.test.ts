import { beforeEach, describe, expect, it, vi } from 'vitest';
import {
  ApiError,
  asDraftConflict,
  getIdentityGeneration,
  invalidateIdentity,
  request,
  requestData,
  setAccessToken,
  StaleIdentityError,
} from '@/services/api-client';

interface Deferred {
  resolve: (value: Response) => void;
}

function deferredFetch(): { spy: ReturnType<typeof vi.fn>; gates: Deferred[] } {
  const gates: Deferred[] = [];
  const spy = vi.fn(
    () =>
      new Promise<Response>((resolve) => {
        gates.push({ resolve });
      }),
  );
  vi.stubGlobal('fetch', spy);
  return { spy, gates };
}

function jsonResponse(status: number, body: unknown, headers: Record<string, string> = {}): Response {
  return {
    ok: status < 400,
    status,
    headers: new Headers(headers),
    text: async () => JSON.stringify(body),
  } as unknown as Response;
}

describe('api-client transport（F0.1）', () => {
  beforeEach(() => {
    setAccessToken(null);
    vi.unstubAllGlobals();
  });

  it('身份变化后到达的旧响应被丢弃（StaleIdentityError）', async () => {
    setAccessToken('token-a');
    const { gates } = deferredFetch();
    const pending = request('/tenants');
    // 请求在途期间用户登出（令牌清空 → 身份代次递增）
    setAccessToken(null);
    gates[0]?.resolve(jsonResponse(200, { data: { items: [] }, traceId: 't' }));
    await expect(pending).rejects.toBeInstanceOf(StaleIdentityError);
  });

  it('切换租户/重新登录后旧身份响应同样作废', async () => {
    setAccessToken('token-a');
    const before = getIdentityGeneration();
    const { gates } = deferredFetch();
    const pending = request('/auth/me');
    setAccessToken('token-b');
    expect(getIdentityGeneration()).toBeGreaterThan(before);
    gates[0]?.resolve(jsonResponse(200, { data: { userId: '1' }, traceId: 't' }));
    await expect(pending).rejects.toBeInstanceOf(StaleIdentityError);
  });

  it('主动 invalidateIdentity 使在途响应作废（撤权场景）', async () => {
    setAccessToken('token-a');
    const { gates } = deferredFetch();
    const pending = request('/prompts');
    invalidateIdentity();
    gates[0]?.resolve(jsonResponse(200, { data: [], traceId: 't' }));
    await expect(pending).rejects.toBeInstanceOf(StaleIdentityError);
  });

  it('If-Match 头随请求发出（并发版本控制）', async () => {
    setAccessToken('t');
    const { spy, gates } = deferredFetch();
    const pending = request('/prompts/1/versions', { method: 'POST', body: {}, ifMatch: '"12"' });
    gates[0]?.resolve(jsonResponse(200, { data: {}, traceId: 't' }));
    await pending;
    const [, init] = spy.mock.calls[0] as unknown as [string, RequestInit];
    expect((init.headers as Record<string, string>)['If-Match']).toBe('"12"');
  });

  it('412 版本冲突保留本地草稿并提示重载合并', async () => {
    setAccessToken('t');
    vi.stubGlobal(
      'fetch',
      vi.fn(async () =>
        jsonResponse(412, {
          error: { code: 'COMMON_VERSION_MISMATCH', message: 'version mismatch' },
          traceId: 't',
        }),
      ),
    );
    try {
      await request('/prompts/1', { method: 'PUT', body: {}, ifMatch: '"1"' });
      throw new Error('应抛出 412');
    } catch (cause) {
      expect(cause).toBeInstanceOf(ApiError);
      const error = cause as ApiError;
      expect(error.status).toBe(412);
      expect(error.versionConflict).toBe(true);
      const conflict = asDraftConflict(error);
      expect(conflict?.keepLocalDraft).toBe(true);
      expect(conflict?.action).toBe('RELOAD_AND_MERGE');
      expect(conflict?.notify).toContain('本地草稿已保留');
    }
  });

  it('428 缺少并发条件同样走草稿冲突处理', async () => {
    setAccessToken('t');
    vi.stubGlobal(
      'fetch',
      vi.fn(async () =>
        jsonResponse(428, { error: { code: 'COMMON_PRECONDITION_REQUIRED', message: 'need If-Match' }, traceId: 't' }),
      ),
    );
    await expect(request('/prompts/1', { method: 'PUT', body: {} })).rejects.toSatisfy(
      (error: unknown) => error instanceof ApiError && asDraftConflict(error)?.status === 428,
    );
  });

  it('401 标记 sessionExpired 供上层触发会话失效清理', async () => {
    setAccessToken('t');
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => jsonResponse(401, { error: { code: 'UNAUTHORIZED', message: 'x' }, traceId: 't' })),
    );
    await expect(request('/auth/me')).rejects.toSatisfy(
      (error: unknown) => error instanceof ApiError && error.sessionExpired,
    );
  });

  it('requestData 解包 {data,traceId} 信封', async () => {
    setAccessToken('t');
    vi.stubGlobal('fetch', vi.fn(async () => jsonResponse(200, { data: { id: '9' }, traceId: 't' })));
    await expect(requestData<{ id: string }>('/tenants/9')).resolves.toEqual({ id: '9' });
  });
});