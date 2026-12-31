import { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Input, Select, Space, Table, Tag, Typography } from 'antd';
import { ApiError } from '@/services/api-client';
import { promptsApi, type PromptView, type PromptVersionView } from '@/api/prompts';

const STATUS_COLOR: Record<string, string> = {
  DRAFT: 'processing',
  PUBLISHED: 'success',
  REVOKED: 'default',
  DISABLED: 'default',
};

/**
 * Prompt 管理（F1.1；走 Java /api/v1/prompts）。
 *
 * 版本不可变；发布/停用带 If-Match（rowVersion）；渲染由 Java 转发 Python 校验变量。
 */
export function PromptPage() {
  const [prompts, setPrompts] = useState<readonly PromptView[]>([]);
  const [versions, setVersions] = useState<readonly PromptVersionView[]>([]);
  const [selected, setSelected] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [promptType, setPromptType] = useState('RAG_ANSWER');

  const [template, setTemplate] = useState('请根据以下资料回答：{{context}}\n问题：{{question}}');
  const [variables, setVariables] = useState('["context","question"]');
  const [versionLabel, setVersionLabel] = useState('');
  const [variableValues, setVariableValues] = useState(
    '{"context":"住宿上限600元","question":"住宿标准"}',
  );
  const [rendered, setRendered] = useState<string | null>(null);

  const loadPrompts = useCallback(async (): Promise<void> => {
    setLoading(true);
    setError(null);
    try {
      const page = await promptsApi.list(1, 100);
      setPrompts(page.items);
    } catch (cause) {
      setError(cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '加载 Prompt 失败');
    } finally {
      setLoading(false);
    }
  }, []);

  const loadVersions = useCallback(async (promptId: string): Promise<void> => {
    setLoading(true);
    setError(null);
    try {
      setVersions(await promptsApi.versions(promptId));
    } catch (cause) {
      setError(cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '加载版本失败');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void Promise.resolve().then(loadPrompts);
  }, [loadPrompts]);

  useEffect(() => {
    if (!selected) {
      return;
    }
    void Promise.resolve().then(() => loadVersions(selected));
  }, [selected, loadVersions]);

  async function createPrompt(): Promise<void> {
    setError(null);
    setNotice(null);
    try {
      const created = await promptsApi.create(code, name, promptType, '');
      setCode('');
      setName('');
      setNotice(`Prompt ${created.code} 已创建`);
      setSelected(created.promptId);
      await loadPrompts();
    } catch (cause) {
      setError(cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '创建 Prompt 失败');
    }
  }

  async function createVersion(): Promise<void> {
    if (!selected) return;
    setError(null);
    setNotice(null);
    try {
      await promptsApi.createVersion(selected, template, variables, versionLabel);
      setVersionLabel('');
      setNotice('新版本已创建（DRAFT，需发布后才可被引用）');
      await loadVersions(selected);
    } catch (cause) {
      setError(cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '创建版本失败');
    }
  }

  async function publish(version: PromptVersionView): Promise<void> {
    if (!selected) return;
    setError(null);
    setNotice(null);
    try {
      await promptsApi.publish(selected, version.versionId, version.rowVersion);
      setNotice(`版本 v${version.version} 已发布`);
      await loadVersions(selected);
    } catch (cause) {
      setError(cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '发布失败');
    }
  }

  async function render(version: PromptVersionView): Promise<void> {
    if (!selected) return;
    setError(null);
    setRendered(null);
    try {
      const values = JSON.parse(variableValues) as Record<string, unknown>;
      const result = await promptsApi.render(selected, version.versionId, values);
      setRendered(JSON.stringify(result.messages ?? result, null, 2));
      setNotice(
        `渲染完成：tokenEstimate=${result.tokenEstimate}，truncated=${String(result.truncated)}`,
      );
    } catch (cause) {
      setError(
        cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '渲染失败（检查变量是否完整）',
      );
    }
  }

  return (
    <div className="flex flex-col gap-4">
      <Typography.Title level={4} style={{ marginBottom: 0 }}>
        Prompt 管理
      </Typography.Title>
      <Alert
        type="info"
        showIcon
        title="版本不可变 · 变量校验"
        description="已发布版本不可改写；渲染由 Java 转发 Python 校验：拒绝缺失或多余变量，避免把未填充占位符发给模型。"
      />
      {error && <Alert type="error" showIcon title="操作失败" description={error} />}
      {notice && <Alert type="success" showIcon title="操作成功" description={notice} />}

      <Card title="创建 Prompt">
        <Space orientation="vertical" size={8} style={{ width: '100%' }}>
          <Input
            value={code}
            onChange={(e) => setCode(e.target.value)}
            placeholder="Prompt 标识，如 rag-answer"
          />
          <Input value={name} onChange={(e) => setName(e.target.value)} placeholder="Prompt 名称" />
          <Input
            value={promptType}
            onChange={(e) => setPromptType(e.target.value)}
            placeholder="promptType，如 RAG_ANSWER"
          />
          <Button
            type="primary"
            disabled={!code.trim() || !name.trim()}
            onClick={() => void createPrompt()}
          >
            创建
          </Button>
        </Space>
      </Card>

      <Card
        title={`Prompt 列表（共 ${prompts.length}）`}
        extra={
          <Button size="small" onClick={() => void loadPrompts()}>
            刷新
          </Button>
        }
      >
        <Table
          size="small"
          loading={loading}
          rowKey="promptId"
          pagination={false}
          dataSource={[...prompts]}
          locale={{ emptyText: '尚无 Prompt' }}
          onRow={(record) => ({
            onClick: () => setSelected(record.promptId),
            style: { cursor: 'pointer' },
          })}
          columns={[
            { title: 'ID', dataIndex: 'promptId', width: 90 },
            { title: '标识', dataIndex: 'code' },
            { title: '名称', dataIndex: 'name' },
            { title: '类型', dataIndex: 'promptType', width: 130 },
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

      <Card title="新增版本">
        <Space orientation="vertical" size={8} style={{ width: '100%' }}>
          <Select
            style={{ width: '100%' }}
            placeholder="选择 Prompt"
            value={selected}
            onChange={(value: string) => {
              setSelected(value);
              setVersions([]);
            }}
            options={prompts.map((p) => ({ value: p.promptId, label: `${p.code}（${p.name}）` }))}
          />
          <Input.TextArea
            value={template}
            onChange={(e) => setTemplate(e.target.value)}
            rows={4}
            placeholder="模板，变量用 {{name}} 占位"
          />
          <Input
            value={variables}
            onChange={(e) => setVariables(e.target.value)}
            placeholder='变量列表 JSON，如 ["context","question"]'
          />
          <Input
            value={versionLabel}
            onChange={(e) => setVersionLabel(e.target.value)}
            placeholder="版本标签（可选）"
          />
          <Button
            type="primary"
            disabled={!selected || !template.trim()}
            onClick={() => void createVersion()}
          >
            新增版本
          </Button>
        </Space>
      </Card>

      <Card title="版本列表">
        <Table
          size="small"
          loading={loading}
          pagination={false}
          rowKey="versionId"
          dataSource={[...versions]}
          locale={{ emptyText: '选择 Prompt 后显示版本' }}
          columns={[
            { title: '版本', dataIndex: 'version', width: 70 },
            { title: '标签', dataIndex: 'versionLabel', width: 140 },
            {
              title: '状态',
              dataIndex: 'status',
              width: 110,
              render: (status: string) => (
                <Tag color={status === 'PUBLISHED' ? 'success' : 'default'}>{status}</Tag>
              ),
            },
            {
              title: '操作',
              render: (_, record: PromptVersionView) => (
                <Space>
                  <Button size="small" onClick={() => void publish(record)}>
                    发布
                  </Button>
                  <Button size="small" type="link" onClick={() => void render(record)}>
                    渲染
                  </Button>
                </Space>
              ),
            },
          ]}
        />
      </Card>

      <Card title="渲染调试">
        <Input.TextArea
          value={variableValues}
          onChange={(e) => setVariableValues(e.target.value)}
          rows={3}
          placeholder='变量 JSON，例如 {"context":"...","question":"..."}'
        />
        {rendered && (
          <Typography.Paragraph style={{ marginTop: 12 }}>
            <pre style={{ whiteSpace: 'pre-wrap', margin: 0 }}>{rendered}</pre>
          </Typography.Paragraph>
        )}
      </Card>
    </div>
  );
}