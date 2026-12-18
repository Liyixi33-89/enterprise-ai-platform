import { useEffect, useState } from 'react';
import { Alert, Button, Card, Input, Space, Table, Tag, Typography } from 'antd';
import { legacyRequest } from '@/services/api-client';

interface ToolInfo {
  readonly name: string;
  readonly description: string;
  readonly risk: string;
  readonly schema: Record<string, unknown>;
}

const RISK_COLOR: Record<string, string> = {
  READ: 'green',
  WRITE: 'orange',
  APPROVAL_REQUIRED: 'red',
};

export function ToolPage() {
  const [tools, setTools] = useState<ToolInfo[]>([]);
  const [selected, setSelected] = useState('current_time');
  const [args, setArgs] = useState('{}');
  const [result, setResult] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    void (async () => {
      try {
        setTools(await legacyRequest<ToolInfo[]>('/tools'));
      } catch (cause) {
        setError(cause instanceof Error ? cause.message : '加载工具失败');
      }
    })();
  }, []);

  async function execute(): Promise<void> {
    setError(null);
    setResult(null);
    try {
      const parsed = JSON.parse(args) as Record<string, unknown>;
      const response = await legacyRequest<{ result: unknown }>(`/tools/${selected}/execute`, {
        method: 'POST',
        body: { arguments: parsed },
      });
      setResult(JSON.stringify(response.result, null, 2));
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : '执行失败');
    }
  }

  return (
    <div className="flex flex-col gap-4">
      <Typography.Title level={4} style={{ marginBottom: 0 }}>
        工具
      </Typography.Title>
      <Alert
        type="warning"
        showIcon
        title="模型只能自动调用只读工具"
        description="WRITE 需要业务角色，APPROVAL_REQUIRED 需要审批令牌；未满足条件全部拒绝。"
      />
      {error && <Alert type="error" showIcon title="操作失败" description={error} />}

      <Card title="工具目录">
        <Table
          size="small"
          pagination={false}
          rowKey="name"
          dataSource={tools}
          locale={{ emptyText: '暂无工具' }}
          columns={[
            { title: '名称', dataIndex: 'name', width: 180 },
            { title: '说明', dataIndex: 'description' },
            {
              title: '风险',
              dataIndex: 'risk',
              width: 160,
              render: (risk: string) => <Tag color={RISK_COLOR[risk] ?? 'default'}>{risk}</Tag>,
            },
          ]}
          onRow={(record) => ({ onClick: () => setSelected(record.name) })}
        />
      </Card>

      <Card title={`执行：${selected}`}>
        <Space orientation="vertical" size={8} style={{ width: '100%' }}>
          <Input.TextArea value={args} onChange={(e) => setArgs(e.target.value)} rows={3} />
          <Button type="primary" onClick={() => void execute()}>
            执行
          </Button>
          {result && <pre className="m-0 overflow-auto rounded bg-gray-50 p-3 text-xs">{result}</pre>}
        </Space>
      </Card>
    </div>
  );
}