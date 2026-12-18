/**
 * 统一 HTTP 传输层。
 *
 * 约定：ID 为字符串；时间 UTC ISO-8601；错误结构 { error: { code, message, details } }。
 * Bearer 仅保存在内存，不写入 localStorage/sessionStorage/URL。
 */

export interface ApiErrorBody {
  readonly code: string;
  readonly message: string;
  readonly details?: Readonly<Record<string, unknown>>;
}

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly traceId: string | undefined;

  constructor(status: number, body: ApiErrorBody, traceId: string | undefined) {
    super(body.message);
    this.name = 'ApiError';
    this.status = status;
    this.code = body.code;
    this.traceId = traceId;
  }

  get retryable(): boolean {
    return this.status === 408 || this.status === 429 || this.status >= 500;
  }
}

let bearerToken: string | null = null;

export function setAccessToken(token: string | null): void {
  bearerToken = token;
}

export function hasAccessToken(): boolean {
  return bearerToken !== null;
}

export interface RequestOptions {
  readonly method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  readonly body?: unknown;
  readonly query?: Readonly<Record<string, string | number | boolean | undefined>>;
  readonly signal?: AbortSignal;
  readonly idempotencyKey?: string;
  /** 覆盖请求基址（默认 {@link API_BASE}）。 */
  readonly base?: string;
}

/**
 * Java 公网 API 网关根（浏览器唯一入口；API契约 §1「公网只到 Java /api/v1/**」）。
 */
export const API_BASE = '/api/v1';

/**
 * 遗留 Python 原型 API 前缀（`/api/v1/ai/**`）。
 *
 * <p>⚠️ 仅供尚未迁移到 Java 的五个原型页面（对话/RAG/Prompt/工具/监控）过渡使用；
 * 新页面一律走 {@link API_BASE}（Java 网关）。Java 端点落地后应逐页迁移并删除。
 */
export const LEGACY_AI_BASE = '/api/v1/ai';

function buildUrl(path: string, query: RequestOptions['query'], base: string): string {
  const url = `${base}${path}`;
  if (!query) {
    return url;
  }
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(query)) {
    if (value !== undefined) {
      params.set(key, String(value));
    }
  }
  const search = params.toString();
  return search ? `${url}?${search}` : url;
}

export async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }
  if (bearerToken !== null) {
    headers.Authorization = `Bearer ${bearerToken}`;
  }
  if (options.idempotencyKey) {
    headers['Idempotency-Key'] = options.idempotencyKey;
  }

  const response = await fetch(buildUrl(path, options.query, options.base ?? API_BASE), {
    method: options.method ?? 'GET',
    headers,
    ...(options.body === undefined ? {} : { body: JSON.stringify(options.body) }),
    ...(options.signal ? { signal: options.signal } : {}),
    credentials: 'same-origin',
  });

  const traceId = response.headers.get('X-Trace-Id') ?? undefined;
  if (response.status === 204) {
    return undefined as T;
  }

  const text = await response.text();
  const payload: unknown = text ? safeParse(text) : undefined;

  if (!response.ok) {
    throw new ApiError(response.status, normalizeError(payload), traceId);
  }
  return payload as T;
}

/**
 * 遗留 Python 原型 API 请求（`/api/v1/ai/**`）。
 *
 * <p>⚠️ 仅限尚未迁移到 Java 的五个原型页面使用；新代码必须用 {@link request}（Java 网关）。
 */
export function legacyRequest<T>(path: string, options: RequestOptions = {}): Promise<T> {
  return request<T>(path, { ...options, base: LEGACY_AI_BASE });
}

/** Java 公网 API 单资源响应信封（API契约 §1：`{data, traceId}`）。 */
export interface ApiEnvelope<T> {
  readonly data: T;
  readonly traceId: string;
}

/**
 * 调用 Java 公网 API 并解包 `{data, traceId}`，返回 `data`。
 *
 * <p>新页面一律使用本方法（或 {@link requestData} 的分页版本），不要直接用 {@link request}
 * 拿裸 body；`traceId` 用于与日志关联（错误时由 {@link ApiError#traceId} 携带）。
 */
export async function requestData<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const envelope = await request<ApiEnvelope<T>>(path, options);
  if (envelope === undefined || envelope === null || !('data' in envelope)) {
    throw new ApiError(200, { code: 'UNEXPECTED_RESPONSE', message: '服务返回了缺少 data 的响应' }, undefined);
  }
  return envelope.data;
}

function safeParse(text: string): unknown {
  try {
    return JSON.parse(text);
  } catch {
    return undefined;
  }
}

function normalizeError(payload: unknown): ApiErrorBody {
  if (payload && typeof payload === 'object' && 'error' in payload) {
    const raw = (payload as { error?: unknown }).error;
    if (raw && typeof raw === 'object') {
      const candidate = raw as Partial<ApiErrorBody>;
      if (typeof candidate.code === 'string' && typeof candidate.message === 'string') {
        return {
          code: candidate.code,
          message: candidate.message,
          ...(candidate.details ? { details: candidate.details } : {}),
        };
      }
    }
  }
  return { code: 'UNEXPECTED_RESPONSE', message: '服务返回了无法识别的错误结构' };
}
