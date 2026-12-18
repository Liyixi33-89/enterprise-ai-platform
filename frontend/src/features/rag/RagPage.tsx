import { useState } from 'react';
import { Alert, Button, Card, Col, Empty, Input, InputNumber, Row, Space, Table, Typography } from 'antd';
import { legacyRequest } from '@/services/api-client';

interface Evidence {
  readonly evidence_id: string;
  readonly chunk_id: string;
  readonly document_id: string;
  readonly title: string;
  readonly content: string;
  readonly score: number;
}

interface RagResult {
  readonly query: string;
  readonly evidences: readonly Evidence[];
  readonly context: string;
  readonly truncated: boolean;
}

export function RagPage() {
  const [documentKey, setDocumentKey] = useState('policy-1');
  const [title, setTitle] = useState('差旅报销政策');
  const [content, setContent] = useState('员工出差住宿标准为每晚上限 600 元，需提供发票。');
  const [query, setQuery] = useState('住宿标准多少钱');
  const [topK, setTopK] = useState(5);
  const [result, setResult] = useState<RagResult | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  async function ingest(): Promise<void> {
    setError(null);
    try {
      const created = await legacyRequest<{ document_key: string; chunks: number }>('/rag/documents', {
        method: 'POST',
        body: { document_key: documentKey, title, content, strategy: 'FIXED' },
      });
      setMessage(`已入库：${created.document_key}（${created.chunks} 个切片）`);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : '入库失败');
    }
  }

  async function search(): Promise<void> {
    setError(null);
    try {
      setResult(await legacyRequest<RagResult>('/rag/query', { method: 'POST', body: { query, top_k: topK } }));
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : '检索失败');
    }
  }

  return (
    <div className="flex flex-col gap-4">
      <Typography.Title level={4} style={{ marginBottom: 0 }}>
        知识库 / RAG
      </Typography.Title>
      <Alert
        type="warning"
        showIcon
        title="检索按租户与 ACL 前置过滤"
        description="引用来自服务端证据集合；模型不能伪造来源。P0 使用内存向量库，替换 pgvector 不改调用方。"
      />
      {error && <Alert type="error" showIcon title="操作失败" description={error} />}
      {message && <Alert type="success" showIcon title={message} />}

      <Row gutter={16}>
        <Col xs={24} lg={12}>
          <Card title="文档入库">
            <Space orientation="vertical" size={8} style={{ width: '100%' }}>
              <Input value={documentKey} onChange={(e) => setDocumentKey(e.target.value)} addonBefore="Key" />
              <Input value={title} onChange={(e) => setTitle(e.target.value)} addonBefore="标题" />
              <Input.TextArea
                value={content}
                onChange={(e) => setContent(e.target.value)}
                rows={4}
                placeholder="文档正文"
              />
              <Button type="primary" onClick={() => void ingest()}>
                入库
              </Button>
            </Space>
          </Card>
        </Col>
        <Col xs={24} lg={12}>
          <Card title="检索">
            <Space orientation="vertical" size={8} style={{ width: '100%' }}>
              <Input value={query} onChange={(e) => setQuery(e.target.value)} placeholder="检索问题" />
              <Space>
                <span>Top K</span>
                <InputNumber min={1} max={20} value={topK} onChange={(v) => setTopK(v ?? 5)} />
                <Button type="primary" onClick={() => void search()}>
                  检索
                </Button>
              </Space>
            </Space>
          </Card>
        </Col>
      </Row>

      <Card title="召回结果">
        {result && result.evidences.length > 0 ? (
          <Table
            size="small"
            pagination={false}
            rowKey="evidence_id"
            dataSource={[...result.evidences]}
            columns={[
              { title: '证据', dataIndex: 'evidence_id', width: 80 },
              { title: '文档', dataIndex: 'document_id' },
              { title: '标题', dataIndex: 'title' },
              { title: '得分', dataIndex: 'score', width: 90 },
              { title: '内容', dataIndex: 'content', ellipsis: true },
            ]}
          />
        ) : (
          <Empty description={result ? '无召回结果' : '尚未检索'} />
        )}
        {result?.truncated && (
          <Typography.Text type="warning">上下文超出预算，已按预算截断。</Typography.Text>
        )}
      </Card>
    </div>
  );
}