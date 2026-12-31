/**
 * Provider / Model API 服务（F1.1；CONTRACT-013 §17.1）。
 *
 * 全部经 Java 公网 API（`/api/v1`）；页面不直接拼 URL、不自行实现鉴权。
 * 并发控制：更新/启停/发布必须带 `If-Match: "<rowVersion>"`（412/428 由 transport 统一处理）。
 */
import { requestData, type PageData } from '@/services/api-client';

export interface ProviderView {
  readonly providerId: string;
  readonly code: string;
  readonly name: string;
  readonly providerType: string;
  readonly baseUrl: string | null;
  readonly apiProtocol: string;
  readonly authType: string;
  readonly status: string;
  readonly description: string | null;
  readonly rowVersion: number;
}

export interface ModelView {
  readonly modelId: string;
  readonly providerId: string;
  readonly code: string;
  readonly name: string | null;
  readonly modelCode: string;
  readonly modelFamily: string | null;
  readonly modelType: string;
  readonly publishedVersionId: string | null;
  readonly status: string;
  readonly rowVersion: number;
}

export interface ModelVersionView {
  readonly versionId: string;
  readonly modelId: string;
  readonly version: number;
  readonly versionLabel: string | null;
  readonly capabilities: string;
  readonly profile: string | null;
  readonly priceVersion: string | null;
  readonly status: string;
  readonly definitionHash: string | null;
  readonly publishedAt: string | null;
  readonly rowVersion: number;
}

export interface ApiKeyView {
  readonly apiKeyId: string;
  readonly providerId: string;
  readonly keyName: string;
  readonly purpose: string;
  readonly maskedValue: string;
  readonly fingerprint: string;
  readonly hasKey: boolean;
  readonly status: string;
  readonly rowVersion: number;
}

export interface CreateProviderInput {
  readonly code: string;
  readonly name: string;
  readonly providerType: string;
  readonly baseUrl: string;
  readonly apiProtocol: string;
  readonly authType: string;
  readonly description: string;
}

export interface CreateModelInput {
  readonly providerId: string;
  readonly code: string;
  readonly name: string;
  readonly modelCode: string;
  readonly modelFamily: string;
  readonly modelType: string;
  readonly description: string;
}

export interface CreateModelVersionInput {
  readonly versionLabel: string;
  readonly capabilities: string;
  readonly profile: string;
  readonly priceVersion: string;
}

export const providersApi = {
  list: (page = 1, size = 50) =>
    requestData<PageData<ProviderView>>('/providers', { query: { page, size } }),

  create: (input: CreateProviderInput) =>
    requestData<ProviderView>('/providers', { method: 'POST', body: input }),

  update: (providerId: string, rowVersion: number, input: Partial<CreateProviderInput>) =>
    requestData<ProviderView>(`/providers/${providerId}`, {
      method: 'PUT',
      body: input,
      ifMatch: `"${rowVersion}"`,
    }),

  activate: (providerId: string, rowVersion: number) =>
    requestData<ProviderView>(`/providers/${providerId}/activate`, {
      method: 'POST',
      ifMatch: `"${rowVersion}"`,
    }),

  disable: (providerId: string, rowVersion: number) =>
    requestData<ProviderView>(`/providers/${providerId}/disable`, {
      method: 'POST',
      ifMatch: `"${rowVersion}"`,
    }),

  listApiKeys: (providerId: string) =>
    requestData<readonly ApiKeyView[]>(`/providers/${providerId}/api-keys`),

  createApiKey: (providerId: string, keyName: string, purpose: string, apiKey: string) =>
    requestData<ApiKeyView>(`/providers/${providerId}/api-keys`, {
      method: 'POST',
      body: { keyName, purpose, apiKey },
    }),

  revokeApiKey: (providerId: string, apiKeyId: string, rowVersion: number) =>
    requestData<ApiKeyView>(`/providers/${providerId}/api-keys/${apiKeyId}/revoke`, {
      method: 'POST',
      ifMatch: `"${rowVersion}"`,
    }),
};

export const modelsApi = {
  list: (providerId?: string, page = 1, size = 50) =>
    requestData<PageData<ModelView>>('/models', {
      query: { providerId: providerId ?? undefined, page, size },
    }),

  create: (input: CreateModelInput) =>
    requestData<ModelView>('/models', {
      method: 'POST',
      body: { ...input, providerId: input.providerId },
    }),

  versions: (modelId: string) =>
    requestData<readonly ModelVersionView[]>(`/models/${modelId}/versions`),

  createVersion: (modelId: string, input: CreateModelVersionInput) =>
    requestData<ModelVersionView>(`/models/${modelId}/versions`, { method: 'POST', body: input }),

  publishVersion: (modelId: string, versionId: string, rowVersion: number) =>
    requestData<ModelVersionView>(`/models/${modelId}/versions/${versionId}/publish`, {
      method: 'POST',
      ifMatch: `"${rowVersion}"`,
    }),
};