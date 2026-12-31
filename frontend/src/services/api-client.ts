/**
 * 统一 HTTP 传输层（ARCH-004 §7）。
 *
 * 约定：ID 为字符串；时间 UTC ISO-8601；错误结果 `{ error: { code, message, details } }` + `traceId`。
 * Bearer 仅保存在内存，不写入 localStorage / sessionStorage / URL（AI-RULE-FE-005/006）。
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

  /** 仅表示服务端可安全重试；UNKNOWN 副作用类（202/409）不可据此重发写操作。 */
  get retryable(): boolean {
    return this.status === 408 || this.status === 429 || this.status >= 500;
  }

  /** 并发版本冲突（If-Match 不匹配）——必须保留本地草稿，禁止覆盖服务端更新。 */
  get versionConflict(): boolean {
    return this.status === 412 || this.status === 428;
  }

  /** 会话失效（旧身份响应必须被丢弃）。 */
  get sessionExpired(): boolean {
    return this.status === 401;
  }
}

let bearerToken: string | null = null;
/** 身份代次（authEpoch / 登录 / 登出 递增）——用于丢弃旧身份的迟到响应。 */
let identityGeneration = 0;

export function setAccessToken(token: string | null): void {
  if (bearerToken !== token) {
    identityGeneration += 1;
  }
  bearerToken = token;
}

export function hasAccessToken(): boolean {
  return bearerToken !== null;
}

/** 当前身份代次；用于判断响应是否属于已经失效的身份。 */
export function getIdentityGeneration(): number {
  return identityGeneration;
}

/** 主动推进身份代次（退出登录/切换租户/撤权时调用，使在途响应全部作废）。 */
export function invalidateIdentity(): number {
  identityGeneration += 1;
  return identityGeneration;
}

export interface RequestOptions {
  readonly method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  readonly body?: unknown;
  readonly query?: Readonly<Record<string, string | number | boolean | undefined>>;
  readonly signal?: AbortSignal;
  readonly idempotencyKey?: string;
  /** 并发版本控制：父对象 rowVersion 的 ETag（`If-Match`）。 */
  readonly ifMatch?: string;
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
 * <p>⚠️ 仅限尚未迁移的五个原型页过渡使用；新页面一律走 {@link API_BASE}（Java 网关）。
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

/** 响应因身份变化而作废时抛出的专用错误（调用方应静默丢弃，不提示用户）。 */
export class StaleIdentityError extends Error {
  constructor() {
    super('响应属于已失效的身份，已丢弃');
    this.name = 'StaleIdentityError';
  }
}

export async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const generation = identityGeneration;
  const tokenAtSend = bearerToken;
  const headers: Record<string, string> = { Accept: 'application/json' };
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }
  if (tokenAtSend !== null) {
    headers.Authorization = `Bearer ${tokenAtSend}`;
  }
  if (options.idempotencyKey) {
    headers['Idempotency-Key'] = options.idempotencyKey;
  }
  if (options.ifMatch) {
    headers['If-Match'] = options.ifMatch;
  }

  let response: Response;
  try {
    response = await fetch(buildUrl(path, options.query, options.base ?? API_BASE), {
      method: options.method ?? 'GET',
      headers,
      ...(options.body === undefined ? {} : { body: JSON.stringify(options.body) }),
      ...(options.signal ? { signal: options.signal } : {}),
      credentials: 'same-origin',
    });
  } catch (cause) {
    if (generation !== identityGeneration) {
      throw new StaleIdentityError();
    }
    throw cause;
  }

  // ⚠️ 身份在请求在途期间发生变化（登出/切换租户/权限 epoch 变更）：
  //    旧身份的响应必须丢弃，禁止写入任何缓存（F0.1「401 旧响应丢弃」）。
  if (generation !== identityGeneration || tokenAtSend !== bearerToken) {
    throw new StaleIdentityError();
  }

  const traceId = response.headers.get('X-Trace-Id') ?? undefined;
  if (response.status === 204) {
    return undefined as T;
  }

  const text = await response.text();
  const payload: unknown = text ? safeParse(text) : undefined;

  if (generation !== identityGeneration || tokenAtSend !== bearerToken) {
    throw new StaleIdentityError();
  }

  if (!response.ok) {
    throw new ApiError(response.status, normalizeError(payload), traceId);
  }
  return payload as T;
}

/**
 * 遗留 Python 原型 API 请求（`/api/v1/ai/**`）。
 *
 * <p>⚠️ 仅限尚未迁移的五个原型页使用；新代码必须用 {@link request}（Java 网关）。
 */
export function legacyRequest<T>(path: string, options: RequestOptions = {}): Promise<T> {
  return request<T>(path, { ...options, base: LEGACY_AI_BASE });
}

/** Java 公网 API 单资源响应信封（API契约 §1：`{data, traceId}`）。 */
export interface ApiEnvelope<T> {
  readonly data: T;
  readonly traceId: string;
}

export async function requestData<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const envelope = await request<ApiEnvelope<T>>(path, options);
  if (envelope === undefined || envelope === null || !('data' in envelope)) {
    throw new ApiError(200, { code: 'UNEXPECTED_RESPONSE', message: '服务返回了缺少 data 的响应' }, undefined);
  }
  return envelope.data;
}

/** 分页响应（API契约 §1：`{data:{items,total,page,size},traceId}`）。 */
export interface PageData<T> {
  readonly items: readonly T[];
  readonly total: number;
  readonly page: number;
  readonly size: number;
}

export function requestPage<T>(
  path: string,
  options: RequestOptions = {},
): Promise<PageData<T>> {
  return requestData<PageData<T>>(path, options);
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

/**
 * 处理 412 版本冲突的标准动作（ARCH-004 §7.7）：
 * 保留本地草稿，不覆盖服务端；返回给 UI 的提示与可执行动作。
 */
export interface DraftConflict {
  readonly keepLocalDraft: true;
  readonly notify: string;
  readonly action: 'RELOAD_AND_MERGE';
  readonly status: 412 | 428;
}

export function asDraftConflict(error: ApiError): DraftConflict | null {
  if (!error.versionConflict) {
    return null;
  }
  return {
    keepLocalDraft: true,
    notify:
      error.status === 428
        ? '缺少并发版本条件（If-Match），已补发请求并保留本地草稿。'
        : '该资源已被他人修改，本地草稿已保留，请重载后人工合并。',
    action: 'RELOAD_AND_MERGE',
    status: error.status === 428 ? 428 : 412,
  };
}