import { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Button,
  Card,
  Col,
  Input,
  InputNumber,
  Row,
  Select,
  Space,
  Table,
  Tag,
  Typography,
} from 'antd';
import { ApiError } from '@/services/api-client';
import {
  knowledgeApi,
  type DocumentVersionView,
  type DocumentView,
  type KnowledgeBaseView,
  type RetrievalOutcome,
} from '@/api/knowledge';

const STATUS_COLOR: Record<string, string> = {
  ACTIVE: 'success',
  BUILDING: 'processing',
  DISABLED: 'default',
  DELETING: 'warning',
  DELETED: 'default',
};

/**
 * 知识库、文档与检索调试（F1.1；CONTRACT-012）。
 *
 * - 知识库/文档状态以 Java 服务端为准（READY 等由服务端判定，前端不臆测）；
 * - 检索由 Java 生成 Mandatory Filter（授权文档集合），页面只传 query/topK/mode；
 * - 展示真实 Evidence / Context / timings，不做静态数据兜底。
 */
export function KnowledgePage() {
  const [bases, setBases] = useState<readonly KnowledgeBaseView[]>([]);
  const [documents, setDocuments] = useState<readonly DocumentView[]>([]);
  const [selectedKb, setSelectedKb] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const [kbCode, setKbCode] = useState('');
  const [kbName, setKbName] = useState('');
  const [profileVersion, setProfileVersion] = useState('v1');
  const [profileHash, setProfileHash] = useState('a'.repeat(64));

  const [docName, setDocName] = useState('');
  const [selectedDoc, setSelectedDoc] = useState<string | null>(null);
  const [docVersions, setDocVersions] = useState<readonly DocumentVersionView[]>([]);
  const [objectKey, setObjectKey] = useState('');
  const [sha256, setSha256] = useState('');
  const [mime, setMime] = useState('text/markdown');
  const [fileSize, setFileSize] = useState<number>(1024);
  const [query, setQuery] = useState('');
  const [topK, setTopK] = useState(5);
  const [mode, setMode] = useState<'execute' | 'test'>('test');
  const [outcome, setOutcome] = useState<RetrievalOutcome | null>(null);
  const [searching, setSearching] = useState(false);

  const loadBases = useCallback(async (): Promise<void> => {
    setLoading(true);
    setError(null);
    try {
      const page = await knowledgeApi.list(1, 100);
      setBases(page.items);
    } catch (cause) {
      setError(cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '加载知识库失败');
    } finally {
      setLoading(false);
    }
  }, []);

  const loadDocuments = useCallback(async (kbId: string): Promise<void> => {
    try {
      const page = await knowledgeApi.documents(kbId, 1, 100);
      setDocuments(page.items);
    } catch (cause) {
      setError(cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '加载文档失败');
    }
  }, []);

  const loadDocVersions = useCallback(async (documentId: string): Promise<void> => {
    try {
      setDocVersions(await knowledgeApi.documentVersions(documentId));
    } catch (cause) {
      setError(cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '加载文档版本失败');
    }
  }, []);

  useEffect(() => {
    void Promise.resolve().then(loadBases);
  }, [loadBases]);

  useEffect(() => {
    if (!selectedKb) {
      return;
    }
    void Promise.resolve().then(() => loadDocuments(selectedKb));
  }, [selectedKb, loadDocuments]);

  useEffect(() => {
    if (!selectedDoc) {
      return;
    }
    void Promise.resolve().then(() => loadDocVersions(selectedDoc));
  }, [selectedDoc, loadDocVersions]);

  async function createKb(): Promise<void> {
    setError(null);
    setNotice(null);
    try {
      const created = await knowledgeApi.create(kbCode, kbName, '', profileVersion, profileHash);
      setKbCode('');
      setKbName('');
      setNotice(`知识库 ${created.code} 已创建（状态 ${created.status}）`);
      setSelectedKb(created.kbId);
      await loadBases();
    } catch (cause) {
      setError(cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '创建知识库失败');
    }
  }

  async function createDocument(): Promise<void> {
    if (!selectedKb) return;
    setError(null);
    setNotice(null);
    try {
      const created = await knowledgeApi.createDocument(selectedKb, docName, '');
      setDocName('');
      setNotice(`文档 ${created.name} 已创建（状态 ${created.status}，需上传版本并处理）`);
      await loadDocuments(selectedKb);
    } catch (cause) {
      setError(cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '创建文档失败');
    }
  }

  async function registerVersion(): Promise<void> {
    if (!selectedDoc) return;
    setError(null);
    setNotice(null);
    try {
      const created = await knowledgeApi.createDocumentVersion(
        selectedDoc,
        objectKey,
        sha256,
        fileSize,
        mime,
        objectKey.split('/').pop() ?? 'document',
      );
      setObjectKey('');
      setSha256('');
      setNotice(`文档版本 v${created.version} 已登记（状态 ${created.status}）`);
      await loadDocVersions(selectedDoc);
      if (selectedKb) {
        await loadDocuments(selectedKb);
      }
    } catch (cause) {
      setError(cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '登记文档版本失败');
    }
  }

  async function search(): Promise<void> {
    if (!selectedKb || !query.trim()) return;
    setSearching(true);
    setError(null);
    setOutcome(null);
    try {
      const result = await knowledgeApi.search(selectedKb, query, topK, mode);
      setOutcome(result);
    } catch (cause) {
      // 明确展示服务端错误码（如 KB_RETRIEVAL_EMPTY_AUTHORIZATION / 无激活代次 409）
      setError(cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '检索失败');
    } finally {
      setSearching(false);
    }
  }

  return (
    <div className="flex flex-col gap-4">
      <Typography.Title level={4} style={{ marginBottom: 0 }}>
        知识库与文档
      </Typography.Title>
      <Alert
        type="info"
        showIcon
        title="Java 授权中心 · Python 执行"
        description="检索必须经 Java 生成 Mandatory Filter（授权文档集合、激活代次、epoch）；无激活代次 409、空授权集合 403 均明确失败。"
      />
      {error && <Alert type="error" showIcon title="操作失败" description={error} />}
      {notice && <Alert type="success" showIcon title="操作成功" description={notice} />}

      <Card title="创建知识库">
        <Space orientation="vertical" size={8} style={{ width: '100%' }}>
          <Input
            value={kbCode}
            onChange={(e) => setKbCode(e.target.value)}
            placeholder="知识库标识，如 policy-kb"
          />
          <Input
            value={kbName}
            onChange={(e) => setKbName(e.target.value)}
            placeholder="知识库名称"
          />
          <Input
            value={profileVersion}
            onChange={(e) => setProfileVersion(e.target.value)}
            placeholder="profileVersion"
          />
          <Input
            value={profileHash}
            onChange={(e) => setProfileHash(e.target.value)}
            placeholder="profileHash（64 位十六进制）"
          />
          <Button
            type="primary"
            disabled={!kbCode.trim() || !kbName.trim()}
            onClick={() => void createKb()}
          >
            创建
          </Button>
        </Space>
      </Card>

      <Card
        title={`知识库列表（共 ${bases.length}）`}
        extra={
          <Button size="small" onClick={() => void loadBases()}>
            刷新
          </Button>
        }
      >
        <Table
          size="small"
          loading={loading}
          rowKey="kbId"
          pagination={false}
          dataSource={[...bases]}
          locale={{ emptyText: '尚无知识库' }}
          onRow={(record) => ({
            onClick: () => setSelectedKb(record.kbId),
            style: { cursor: 'pointer' },
          })}
          columns={[
            { title: 'ID', dataIndex: 'kbId', width: 80 },
            { title: '标识', dataIndex: 'code' },
            { title: '名称', dataIndex: 'name' },
            {
              title: '激活代次',
              dataIndex: 'activeGenerationId',
              width: 160,
              render: (value: string | null) => value ?? '—',
            },
            {
              title: '状态',
              dataIndex: 'status',
              width: 110,
              render: (status: string) => (
                <Tag color={STATUS_COLOR[status] ?? 'default'}>{status}</Tag>
              ),
            },
          ]}
        />
      </Card>

      <Card title="文档">
        <Space orientation="vertical" size={8} style={{ width: '100%' }}>
          <Select
            style={{ width: '100%' }}
            placeholder="选择知识库"
            value={selectedKb}
            onChange={(value: string) => {
              setSelectedKb(value);
              setDocuments([]);
            }}
            options={bases.map((kb) => ({ value: kb.kbId, label: `${kb.code}（${kb.name}）` }))}
          />
          <Space.Compact style={{ width: '100%' }}>
            <Input
              value={docName}
              onChange={(e) => setDocName(e.target.value)}
              placeholder="文档名称"
            />
            <Button
              type="primary"
              disabled={!selectedKb || !docName.trim()}
              onClick={() => void createDocument()}
            >
              创建文档
            </Button>
          </Space.Compact>
          <Table
            size="small"
            pagination={false}
            rowKey="documentId"
            dataSource={[...documents]}
            locale={{ emptyText: '选择知识库后显示文档' }}
            onRow={(record) => ({
              onClick: () => {
                setSelectedDoc(record.documentId);
                setDocVersions([]);
              },
              style: { cursor: 'pointer' },
            })}
            columns={[
              { title: 'ID', dataIndex: 'documentId', width: 80 },
              { title: '名称', dataIndex: 'name' },
              {
                title: '激活版本',
                dataIndex: 'activeVersionId',
                width: 140,
                render: (value: string | null) => value ?? '—',
              },
              {
                title: '状态',
                dataIndex: 'status',
                width: 110,
                render: (status: string) => (
                  <Tag color={STATUS_COLOR[status] ?? 'default'}>{status}</Tag>
                ),
              },
            ]}
          />
        </Space>
      </Card>

      <Card title="文档版本登记">
        <Space orientation="vertical" size={8} style={{ width: '100%' }}>
          <Typography.Text type="secondary">
            选择文档后登记对象存储引用与 sha256（处理与切片由 Python 执行，状态以服务端为准）
          </Typography.Text>
          <Space.Compact style={{ width: '100%' }}>
            <Input
              value={objectKey}
              onChange={(e) => setObjectKey(e.target.value)}
              placeholder="objectKey，如 kb/policy-v1.md"
            />
            <InputNumber min={1} value={fileSize} onChange={(v) => setFileSize(v ?? 1)} />
          </Space.Compact>
          <Input
            value={sha256}
            onChange={(e) => setSha256(e.target.value)}
            placeholder="sha256（64 位十六进制）"
          />
          <Input value={mime} onChange={(e) => setMime(e.target.value)} placeholder="mime" />
          <Button
            type="primary"
            disabled={!selectedDoc || !objectKey.trim() || sha256.length !== 64}
            onClick={() => void registerVersion()}
          >
            登记版本
          </Button>
          <Table
            size="small"
            pagination={false}
            rowKey="versionId"
            dataSource={[...docVersions]}
            locale={{ emptyText: '选择文档后显示版本' }}
            columns={[
              { title: '版本', dataIndex: 'version', width: 70 },
              { title: 'MIME', dataIndex: 'mime', width: 140 },
              { title: '大小', dataIndex: 'fileSize', width: 100 },
              {
                title: '状态',
                dataIndex: 'status',
                width: 120,
                render: (status: string) => (
                  <Tag color={STATUS_COLOR[status] ?? 'default'}>{status}</Tag>
                ),
              },
            ]}
          />
        </Space>
      </Card>

      <Card title="检索调试">
        <Space orientation="vertical" size={8} style={{ width: '100%' }}>
          <Space.Compact style={{ width: '100%' }}>
            <Input
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="检索问题，如：住宿标准多少钱"
            />
            <InputNumber min={1} max={50} value={topK} onChange={(v) => setTopK(v ?? 5)} />
            <Select
              value={mode}
              onChange={(v) => setMode(v === 'execute' ? 'execute' : 'test')}
              options={[
                { value: 'test', label: 'test（调试）' },
                { value: 'execute', label: 'execute（正式）' },
              ]}
            />
            <Button
              type="primary"
              loading={searching}
              disabled={!selectedKb || !query.trim()}
              onClick={() => void search()}
            >
              检索
            </Button>
          </Space.Compact>

          {outcome && (
            <Space orientation="vertical" size={8} style={{ width: '100%' }}>
              <Row gutter={8}>
                <Col span={6}>
                  <Typography.Text type="secondary">runId</Typography.Text>
                  <div>{outcome.retrievalRunId}</div>
                </Col>
                <Col span={4}>
                  <Typography.Text type="secondary">状态</Typography.Text>
                  <div>
                    <Tag color={outcome.status === 'OK' ? 'success' : 'warning'}>{outcome.status}</Tag>
                  </div>
                </Col>
                <Col span={5}>
                  <Typography.Text type="secondary">evidence 数</Typography.Text>
                  <div>{outcome.evidences.length}</div>
                </Col>
                <Col span={5}>
                  <Typography.Text type="secondary">context token</Typography.Text>
                  <div>{outcome.context.tokenCount}</div>
                </Col>
                <Col span={4}>
                  <Typography.Text type="secondary">截断</Typography.Text>
                  <div>{outcome.context.truncatedEvidenceIds.length > 0 ? '是' : '否'}</div>
                </Col>
              </Row>

              <Table
                size="small"
                pagination={false}
                rowKey="evidenceId"
                dataSource={[...outcome.evidences]}
                locale={{ emptyText: '无召回证据（INSUFFICIENT）' }}
                columns={[
                  { title: 'Evidence', dataIndex: 'evidenceId', width: 90 },
                  { title: '文档', dataIndex: 'documentId', width: 90 },
                  { title: '标题', dataIndex: 'title' },
                  {
                    title: '分数',
                    dataIndex: 'score',
                    width: 90,
                    render: (value: number) => value.toFixed(3),
                  },
                  {
                    title: '定位',
                    dataIndex: 'locator',
                    width: 160,
                    render: (locator: Readonly<Record<string, unknown>>) =>
                      JSON.stringify(locator ?? {}),
                  },
                ]}
              />

              <Card size="small" title="实际 Context（由 Evidence 组装）">
                <Typography.Paragraph style={{ whiteSpace: 'pre-wrap', marginBottom: 0 }}>
                  {outcome.context.context || '（空）'}
                </Typography.Paragraph>
              </Card>

              <Typography.Text type="secondary">
                filterSummary: {JSON.stringify(outcome.filterSummary)} · timings:{' '}
                {JSON.stringify(outcome.timings)}
              </Typography.Text>
            </Space>
          )}
        </Space>
      </Card>
    </div>
  );
}