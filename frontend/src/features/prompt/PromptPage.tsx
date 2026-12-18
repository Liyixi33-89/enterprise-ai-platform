import { useState } from 'react';
import { Alert, Button, Card, Input, Space, Table, Tag, Typography } from 'antd';
import { legacyRequest } from '@/services/api-client';

interface PromptVersion {
  readonly version: number;
  readonly status: string;
}

export function PromptPage() {
  const [promptKey, setPromptKey] = useState('rag-answer');
  const [template, setTemplate] = useState('请根据以下资料回答：{{context}}\n问题：{{question}}');
  const [variableValues, setVariableValues] = useState('{"context":"住宿上限600元","question":"住宿标准"}');
  const [versions, setVersions] = useState<PromptVersion[]>([]);
  const [rendered, setRendered] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  async function createPrompt(): Promise<void> {
    setError(null);
    try {
      await legacyRequest('/prompts', { method: 'POST', body: { prompt_key: promptKey, name: promptKey } });
      const created = await legacyRequest<{ version: number; variables: string[] }>(
        `/prompts/${promptKey}/versions`,
        { method: 'POST', body: { template } },
      );
      setVersions((prev) => [...prev, { version: created.version, status: 'DRAFT' }]);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : '创建失败');
    }
  }

  async function publish(version: number): Promise<void> {
    try {
      await legacyRequest(`/prompts/${promptKey}/publish?version=${version}`, { method: 'POST' });
      setVersions((prev) => prev.map((v) => (v.version === version ? { ...v, status: 'PUBLISHED' } : v)));
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : '发布失败');
    }
  }

  async function render(version: number): Promise<void> {
    setError(null);
    try {
      const values = JSON.parse(variableValues) as Record<string, string>;
      const result = await legacyRequest<{ rendered: string }>(`/prompts/${promptKey}/render`, {
        method: 'POST',
        body: { version, values },
      });
      setRendered(result.rendered);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : '渲染失败（检查变量是否完整）');
      setRendered(null);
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
        title="版本不可变"
        description="已发布版本不可改写；渲染拒绝缺失或多余变量，避免把未填充占位符发给模型。"
      />
      {error && <Alert type="error" showIcon title="操作失败" description={error} />}

      <Card title="模板">
        <Space orientation="vertical" size={8} style={{ width: '100%' }}>
          <Input value={promptKey} onChange={(e) => setPromptKey(e.target.value)} addonBefore="Key" />
          <Input.TextArea value={template} onChange={(e) => setTemplate(e.target.value)} rows={4} />
          <Button type="primary" onClick={() => void createPrompt()}>
            创建并新增版本
          </Button>
        </Space>
      </Card>

      <Card title="版本">
        <Table
          size="small"
          pagination={false}
          rowKey="version"
          dataSource={versions}
          locale={{ emptyText: '尚无版本' }}
          columns={[
            { title: '版本', dataIndex: 'version', width: 80 },
            {
              title: '状态',
              dataIndex: 'status',
              width: 120,
              render: (status: string) => (
                <Tag color={status === 'PUBLISHED' ? 'success' : 'default'}>{status}</Tag>
              ),
            },
            {
              title: '操作',
              render: (_, record: PromptVersion) => (
                <Space>
                  <Button size="small" onClick={() => void publish(record.version)}>
                    发布
                  </Button>
                  <Button size="small" type="link" onClick={() => void render(record.version)}>
                    渲染
                  </Button>
                </Space>
              ),
            },
          ]}
        />
      </Card>

      <Card title="渲染">
        <Input.TextArea
          value={variableValues}
          onChange={(e) => setVariableValues(e.target.value)}
          rows={3}
          placeholder='变量 JSON，例如 {"context":"...","question":"..."}'
        />
        {rendered && <Typography.Paragraph style={{ marginTop: 12 }}>{rendered}</Typography.Paragraph>}
      </Card>
    </div>
  );
}