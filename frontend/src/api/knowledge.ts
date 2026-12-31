/**
 * 知识库 / 文档 / 检索 API 服务（F1.1；CONTRACT-012）。
 *
 * 检索必须由 Java 生成 Mandatory Filter（授权文档集合等），浏览器只传 query/topK；
 * 页面不得自报 tenant / ACL / generation。
 */
import { requestData, type PageData } from '@/services/api-client';

export interface KnowledgeBaseView {
  readonly kbId: string;
  readonly code: string;
  readonly name: string;
  readonly description: string | null;
  readonly profileVersion: string;
  readonly profileHash: string;
  readonly activeGenerationId: string | null;
  readonly status: string;
  readonly generationRevision: number;
  readonly rowVersion: number;
}

export interface DocumentView {
  readonly documentId: string;
  readonly kbId: string;
  readonly name: string;
  readonly description: string | null;
  readonly activeVersionId: string | null;
  readonly status: string;
  readonly deletedAt: string | null;
  readonly rowVersion: number;
}

export interface DocumentVersionView {
  readonly versionId: string;
  readonly documentId: string;
  readonly version: number;
  readonly objectKey: string;
  readonly sha256: string;
  readonly fileSize: number;
  readonly mime: string;
  readonly status: string;
  readonly rowVersion: number;
}

export interface EvidenceView {
  readonly evidenceId: string;
  readonly chunkId: string;
  readonly documentId: string;
  readonly documentVersionId: string;
  readonly title: string;
  readonly content: string;
  readonly contentHash: string;
  readonly locator: Readonly<Record<string, unknown>>;
  readonly score: number;
}

export interface RetrievalContext {
  readonly context: string;
  readonly contextHash: string;
  readonly tokenCount: number;
  readonly evidenceIds: readonly string[];
  readonly truncatedEvidenceIds: readonly string[];
  readonly truncationReason: string | null;
}

export interface RetrievalOutcome {
  readonly retrievalRunId: string;
  readonly generationId: string;
  readonly status: string;
  readonly authorizationEpoch: number;
  readonly evidences: readonly EvidenceView[];
  readonly context: RetrievalContext;
  readonly evidenceMap: readonly Readonly<Record<string, unknown>>[];
  readonly filterSummary: Readonly<Record<string, unknown>>;
  readonly profile: Readonly<Record<string, unknown>>;
  readonly timings: Readonly<Record<string, unknown>>;
  readonly queryHash: string;
}

export const knowledgeApi = {
  list: (page = 1, size = 50) =>
    requestData<PageData<KnowledgeBaseView>>('/knowledge-bases', { query: { page, size } }),

  create: (
    code: string,
    name: string,
    description: string,
    profileVersion: string,
    profileHash: string,
  ) =>
    requestData<KnowledgeBaseView>('/knowledge-bases', {
      method: 'POST',
      body: { code, name, description, profileVersion, profileHash },
    }),

  documents: (kbId: string, page = 1, size = 50) =>
    requestData<PageData<DocumentView>>(`/knowledge-bases/${kbId}/documents`, {
      query: { page, size },
    }),

  createDocument: (kbId: string, name: string, description: string) =>
    requestData<DocumentView>(`/knowledge-bases/${kbId}/documents`, {
      method: 'POST',
      body: { name, description },
    }),

  activateGeneration: (kbId: string, generationId: string, expectedGenerationRevision: number) =>
    requestData<KnowledgeBaseView>(`/knowledge-bases/${kbId}/active-generation`, {
      method: 'POST',
      body: { generationId, expectedGenerationRevision },
    }),

  /** 登记文档版本（对象存储引用 + sha256；处理由 Python 执行）。 */
  createDocumentVersion: (
    documentId: string,
    objectKey: string,
    sha256: string,
    fileSize: number,
    mime: string,
    originalFilename: string,
  ) =>
    requestData<DocumentVersionView>(`/documents/${documentId}/versions`, {
      method: 'POST',
      body: { objectKey, sha256, fileSize, mime, originalFilename },
    }),

  documentVersions: (documentId: string) =>
    requestData<readonly DocumentVersionView[]>(`/documents/${documentId}/versions`),

  search: (kbId: string, query: string, topK: number, mode: 'execute' | 'test') =>
    requestData<RetrievalOutcome>(`/knowledge-bases/${kbId}/search`, {
      method: 'POST',
      body: { query, topK, mode },
    }),
};