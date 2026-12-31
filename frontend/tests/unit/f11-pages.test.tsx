import { beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ProviderPage } from '@/features/provider/ProviderPage';
import { KnowledgePage } from '@/features/knowledge/KnowledgePage';
import { PromptPage } from '@/features/prompt/PromptPage';
import { setAccessToken } from '@/services/api-client';

interface Call {
  readonly url: string;
  readonly method: string;
  readonly headers: Record<string, string>;
  readonly body: unknown;
}

function mockJson(handler: (call: Call) => { status?: number; body: unknown }) {
  const calls: Call[] = [];
  const fetchMock = vi.fn(async (input: unknown, init?: RequestInit) => {
    const url = String(input);
    const method = init?.method ?? 'GET';
    const headers = (init?.headers ?? {}) as Record<string, string>;
    const body = init?.body ? JSON.parse(init.body as string) : undefined;
    const call: Call = { url, method, headers, body };
    calls.push(call);
    const out = handler(call);
    const status = out.status ?? 200;
    return {
      ok: status < 400,
      status,
      headers: new Headers({ 'Content-Type': 'application/json' }),
      text: async () => JSON.stringify(out.body),
    } as unknown as Response;
  });
  vi.stubGlobal('fetch', fetchMock);
  return calls;
}

const PROVIDER = {
  providerId: '1',
  code: 'openai-main',
  name: 'OpenAI 主账号',
  providerType: 'OPENAI_COMPATIBLE',
  baseUrl: 'https://api.openai.com/v1',
  apiProtocol: 'OPENAI_CHAT',
  authType: 'API_KEY',
  status: 'DRAFT',
  description: null,
  rowVersion: 3,
};

describe('F1.1 ProviderPage（走 Java /api/v1）', () => {
  beforeEach(() => {
    setAccessToken('jwt');
    vi.unstubAllGlobals();
  });

  it('加载 /api/v1/providers 与 /api/v1/models 并展示', async () => {
    const calls = mockJson((call) => {
      if (call.url.startsWith('/api/v1/providers')) {
        return { body: { data: { items: [PROVIDER], total: 1, page: 1, size: 100 }, traceId: 't' } };
      }
      return { body: { data: { items: [], total: 0, page: 1, size: 100 }, traceId: 't' } };
    });
    render(<ProviderPage />);
    await waitFor(() => expect(screen.getByText('openai-main')).toBeInTheDocument());
    expect(calls.every((c) => c.url.startsWith('/api/v1/'))).toBe(true);
    expect(calls.some((c) => c.url.startsWith('/api/v1/providers?'))).toBe(true);
    expect(calls.some((c) => c.url.startsWith('/api/v1/models?'))).toBe(true);
    expect(screen.getByText('供应商列表（共 1）')).toBeInTheDocument();
  });

  it('激活供应商使用 If-Match（rowVersion）', async () => {
    const calls = mockJson((call) => {
      if (call.method === 'POST' && call.url.endsWith('/activate')) {
        return { body: { data: { ...PROVIDER, status: 'ACTIVE', rowVersion: 4 }, traceId: 't' } };
      }
      if (call.url.startsWith('/api/v1/providers')) {
        return { body: { data: { items: [PROVIDER], total: 1, page: 1, size: 100 }, traceId: 't' } };
      }
      return { body: { data: { items: [], total: 0, page: 1, size: 100 }, traceId: 't' } };
    });
    render(<ProviderPage />);
    await waitFor(() => expect(screen.getByText('openai-main')).toBeInTheDocument());
    await userEvent.click(screen.getByRole('button', { name: /激\s*活/ }));
    await waitFor(() => expect(calls.some((c) => c.url.endsWith('/activate'))).toBe(true));
    const activate = calls.find((c) => c.url.endsWith('/activate')) as Call;
    expect(activate.headers['If-Match']).toBe('"3"');
  });

  it('412 版本冲突展示错误码（不静默覆盖）', async () => {
    mockJson((call) => {
      if (call.method === 'POST' && call.url.endsWith('/activate')) {
        return {
          status: 412,
          body: { error: { code: 'COMMON_VERSION_MISMATCH', message: 'version mismatch' }, traceId: 't' },
        };
      }
      if (call.url.startsWith('/api/v1/providers')) {
        return { body: { data: { items: [PROVIDER], total: 1, page: 1, size: 100 }, traceId: 't' } };
      }
      return { body: { data: { items: [], total: 0, page: 1, size: 100 }, traceId: 't' } };
    });
    render(<ProviderPage />);
    await waitFor(() => expect(screen.getByText('openai-main')).toBeInTheDocument());
    await userEvent.click(screen.getByRole('button', { name: /激\s*活/ }));
    await waitFor(() =>
      expect(screen.getByText(/COMMON_VERSION_MISMATCH/)).toBeInTheDocument(),
    );
  });
});

describe('F1.1 KnowledgePage（检索经 Java 授权）', () => {
  beforeEach(() => {
    setAccessToken('jwt');
    vi.unstubAllGlobals();
  });

  const KB = {
    kbId: '9',
    code: 'policy-kb',
    name: '制度库',
    description: null,
    profileVersion: 'v1',
    profileHash: 'a'.repeat(64),
    activeGenerationId: 'gen-1',
    status: 'ACTIVE',
    generationRevision: 2,
    rowVersion: 1,
  };

  it('检索请求只带 query/topK/mode（Java 生成 Mandatory Filter）', async () => {
    const calls = mockJson((call) => {
      if (call.url.endsWith('/search')) {
        return {
          body: {
            data: {
              retrievalRunId: 'r-1',
              generationId: 'gen-1',
              status: 'OK',
              authorizationEpoch: 2,
              evidences: [
                {
                  evidenceId: 'E1',
                  chunkId: 'c1',
                  documentId: 'd1',
                  documentVersionId: 'v1',
                  title: '差旅报销政策',
                  content: '住宿上限 600 元',
                  contentHash: 'h',
                  locator: { pageNumber: 1 },
                  score: 0.91,
                },
              ],
              context: {
                context: '[E1] 住宿上限 600 元',
                contextHash: 'ch',
                tokenCount: 12,
                evidenceIds: ['E1'],
                truncatedEvidenceIds: [],
                truncationReason: null,
              },
              evidenceMap: [{ evidenceId: 'E1' }],
              filterSummary: { authorizedDocuments: 1 },
              profile: { profileVersion: 'v1' },
              timings: { totalMs: 8 },
              queryHash: 'qh',
            },
            traceId: 't',
          },
        };
      }
      if (call.url.includes('/documents')) {
        return { body: { data: { items: [], total: 0, page: 1, size: 100 }, traceId: 't' } };
      }
      return { body: { data: { items: [KB], total: 1, page: 1, size: 100 }, traceId: 't' } };
    });

    render(<KnowledgePage />);
    await waitFor(() => expect(screen.getByText('policy-kb')).toBeInTheDocument());
    await userEvent.click(screen.getByText('policy-kb'));
    await userEvent.type(screen.getByPlaceholderText(/检索问题/), '住宿标准多少钱');
    await userEvent.click(screen.getByRole('button', { name: /检\s*索/ }));

    await waitFor(() => expect(screen.getByText('差旅报销政策')).toBeInTheDocument());
    const search = calls.find((c) => c.url.endsWith('/search')) as Call;
    expect(search.url).toBe('/api/v1/knowledge-bases/9/search');
    expect(Object.keys(search.body as Record<string, unknown>).sort()).toEqual([
      'mode',
      'query',
      'topK',
    ]);
    // 展示实际 Context 与 Evidence
    expect(screen.getByText('[E1] 住宿上限 600 元')).toBeInTheDocument();
    expect(screen.getByText('r-1')).toBeInTheDocument();
  });

  it('403 空授权集合时展示服务端错误码', async () => {
    mockJson((call) => {
      if (call.url.endsWith('/search')) {
        return {
          status: 403,
          body: {
            error: { code: 'KB_RETRIEVAL_EMPTY_AUTHORIZATION', message: 'no authorized documents' },
            traceId: 't',
          },
        };
      }
      if (call.url.includes('/documents')) {
        return { body: { data: { items: [], total: 0, page: 1, size: 100 }, traceId: 't' } };
      }
      return { body: { data: { items: [KB], total: 1, page: 1, size: 100 }, traceId: 't' } };
    });
    render(<KnowledgePage />);
    await waitFor(() => expect(screen.getByText('policy-kb')).toBeInTheDocument());
    await userEvent.click(screen.getByText('policy-kb'));
    await userEvent.type(screen.getByPlaceholderText(/检索问题/), 'q');
    await userEvent.click(screen.getByRole('button', { name: /检\s*索/ }));
    await waitFor(() =>
      expect(screen.getByText(/KB_RETRIEVAL_EMPTY_AUTHORIZATION/)).toBeInTheDocument(),
    );
  });
});

describe('F1.1 PromptPage（走 Java /api/v1/prompts）', () => {
  beforeEach(() => {
    setAccessToken('jwt');
    vi.unstubAllGlobals();
  });

  it('加载列表与版本，发布携带 If-Match', async () => {
    const calls = mockJson((call) => {
      if (call.method === 'POST' && call.url.endsWith('/publish')) {
        return {
          body: {
            data: {
              versionId: '11',
              promptId: '5',
              version: 1,
              versionLabel: null,
              templateFormat: 'PLAIN',
              schemaVersion: null,
              definitionHash: null,
              status: 'PUBLISHED',
              publishedAt: null,
              rowVersion: 2,
            },
            traceId: 't',
          },
        };
      }
      if (call.url.endsWith('/versions')) {
        return {
          body: {
            data: [
              {
                versionId: '11',
                promptId: '5',
                version: 1,
                versionLabel: null,
                templateFormat: 'PLAIN',
                schemaVersion: null,
                definitionHash: null,
                status: 'DRAFT',
                publishedAt: null,
                rowVersion: 1,
              },
            ],
            traceId: 't',
          },
        };
      }
      return {
        body: {
          data: {
            items: [
              {
                promptId: '5',
                code: 'rag-answer',
                name: 'RAG 回答',
                promptType: 'RAG_ANSWER',
                publishedVersionId: null,
                status: 'ACTIVE',
                description: null,
                rowVersion: 1,
              },
            ],
            total: 1,
            page: 1,
            size: 100,
          },
          traceId: 't',
        },
      };
    });

    render(<PromptPage />);
    await waitFor(() => expect(screen.getByText('rag-answer')).toBeInTheDocument());
    await userEvent.click(screen.getByText('rag-answer'));
    await waitFor(() => expect(screen.getByRole('button', { name: /发\s*布/ })).toBeInTheDocument());
    await userEvent.click(screen.getByRole('button', { name: /发\s*布/ }));
    await waitFor(() => expect(calls.some((c) => c.url.endsWith('/publish'))).toBe(true));
    const publish = calls.find((c) => c.url.endsWith('/publish')) as Call;
    expect(publish.headers['If-Match']).toBe('"1"');
    expect(publish.url).toBe('/api/v1/prompts/5/versions/11/publish');
  });
});