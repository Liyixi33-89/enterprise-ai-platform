/**
 * Prompt API 服务（F1.1；CONTRACT-013）。
 *
 * 版本不可变；发布/回滚/停用需 If-Match；渲染由 Java 转发 Python 校验变量。
 */
import { requestData, type PageData } from '@/services/api-client';

export interface PromptView {
  readonly promptId: string;
  readonly code: string;
  readonly name: string;
  readonly promptType: string;
  readonly publishedVersionId: string | null;
  readonly status: string;
  readonly description: string | null;
  readonly rowVersion: number;
}

export interface PromptVersionView {
  readonly versionId: string;
  readonly promptId: string;
  readonly version: number;
  readonly versionLabel: string | null;
  readonly templateFormat: string;
  readonly schemaVersion: string | null;
  readonly definitionHash: string | null;
  readonly status: string;
  readonly publishedAt: string | null;
  readonly rowVersion: number;
}

export interface RenderPromptResult {
  readonly messages: unknown;
  readonly renderedHash: string;
  readonly tokenEstimate: number;
  readonly truncated: boolean;
}

export const promptsApi = {
  list: (page = 1, size = 50) =>
    requestData<PageData<PromptView>>('/prompts', { query: { page, size } }),

  create: (code: string, name: string, promptType: string, description: string) =>
    requestData<PromptView>('/prompts', {
      method: 'POST',
      body: { code, name, promptType, description },
    }),

  get: (promptId: string) => requestData<PromptView>(`/prompts/${promptId}`),

  versions: (promptId: string) =>
    requestData<readonly PromptVersionView[]>(`/prompts/${promptId}/versions`),

  createVersion: (
    promptId: string,
    template: string,
    variables: string,
    versionLabel: string,
    templateFormat = 'PLAIN',
  ) =>
    requestData<PromptVersionView>(`/prompts/${promptId}/versions`, {
      method: 'POST',
      body: { templateFormat, template, variables, versionLabel },
    }),

  publish: (promptId: string, versionId: string, rowVersion: number) =>
    requestData<PromptVersionView>(`/prompts/${promptId}/versions/${versionId}/publish`, {
      method: 'POST',
      ifMatch: `"${rowVersion}"`,
    }),

  revoke: (promptId: string, versionId: string, rowVersion: number) =>
    requestData<PromptVersionView>(`/prompts/${promptId}/versions/${versionId}/revoke`, {
      method: 'POST',
      ifMatch: `"${rowVersion}"`,
    }),

  disable: (promptId: string, rowVersion: number) =>
    requestData<PromptView>(`/prompts/${promptId}/disable`, {
      method: 'POST',
      ifMatch: `"${rowVersion}"`,
    }),

  render: (promptId: string, versionId: string, values: Record<string, unknown>) =>
    requestData<RenderPromptResult>(`/prompts/${promptId}/versions/${versionId}/render`, {
      method: 'POST',
      body: { values },
    }),
};