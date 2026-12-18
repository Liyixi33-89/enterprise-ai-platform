import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError, hasAccessToken, legacyRequest, request, setAccessToken } from '@/services/api-client';

function mockFetch(status: number, body: string, headers: Record<string, string> = {}) {
  const response = {
    ok: status < 400,
    status,
    headers: new Headers(headers),
    text: async () => body,
  } as unknown as Response;
  const spy = vi.fn(async () => response);
  vi.stubGlobal('fetch', spy);
  return spy;
}

describe('api-client', () => {
  beforeEach(() => {
    setAccessToken(null);
    vi.unstubAllGlobals();
  });

  it('无令牌时不发 Authorization', async () => {
    const spy = mockFetch(200, '{"data":{}}');
    expect(hasAccessToken()).toBe(false);
    await request('/chat');
    const [, init] = spy.mock.calls[0] as unknown as [string, RequestInit];
    expect((init.headers as Record<string, string>).Authorization).toBeUndefined();
  });

  it('带令牌与幂等键', async () => {
    setAccessToken('abc');
    const spy = mockFetch(200, '{}');
    await request('/chat', { method: 'POST', body: { message: 'hi' }, idempotencyKey: 'k1' });
    const [, init] = spy.mock.calls[0] as unknown as [string, RequestInit];
    const headers = init.headers as Record<string, string>;
    expect(headers.Authorization).toBe('Bearer abc');
    expect(headers['Idempotency-Key']).toBe('k1');
  });

  it('204 返回 undefined', async () => {
    setAccessToken('abc');
    mockFetch(204, '');
    await expect(request('/memory/1', { method: 'DELETE' })).resolves.toBeUndefined();
  });

  it('结构化错误映射为 ApiError', async () => {
    setAccessToken('abc');
    mockFetch(503, JSON.stringify({ error: { code: 'MODEL_NOT_CONFIGURED', message: '未配置' } }));
    await expect(request('/chat', { method: 'POST', body: {} })).rejects.toSatisfy(
      (error: unknown) =>
        error instanceof ApiError && error.code === 'MODEL_NOT_CONFIGURED' && error.retryable,
    );
  });

  it('非结构化错误回落为 UNEXPECTED_RESPONSE', async () => {
    setAccessToken('abc');
    mockFetch(500, '<html>boom</html>');
    await expect(request('/chat')).rejects.toSatisfy(
      (error: unknown) => error instanceof ApiError && error.code === 'UNEXPECTED_RESPONSE',
    );
  });

  it('query 跳过 undefined', async () => {
    const spy = mockFetch(200, '[]');
    await request('/prompts', { query: { version: 1, extra: undefined } });
    const [url] = spy.mock.calls[0] as unknown as [string];
    expect(url).toBe('/api/v1/prompts?version=1');
  });

  it('默认基址为 Java 公网网关 /api/v1', async () => {
    const spy = mockFetch(200, '{"data":{},"traceId":"t"}');
    await request('/auth/me');
    const [url] = spy.mock.calls[0] as unknown as [string];
    expect(url).toBe('/api/v1/auth/me');
  });

  it('legacyRequest 走原型 Python 前缀 /api/v1/ai', async () => {
    const spy = mockFetch(200, '[]');
    await legacyRequest('/tools');
    const [url] = spy.mock.calls[0] as unknown as [string];
    expect(url).toBe('/api/v1/ai/tools');
  });
});