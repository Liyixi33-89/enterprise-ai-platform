import { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Input, Select, Space, Table, Tag, Typography } from 'antd';
import { ApiError } from '@/services/api-client';
import { providersApi, modelsApi, type ProviderView, type ModelView } from '@/api/providers';

const STATUS_COLOR: Record<string, string> = {
  ACTIVE: 'success',
  DISABLED: 'default',
  DRAFT: 'processing',
};

/**
 * 模型供应商与模型管理（F1.1；CONTRACT-013 §17.1）。
 *
 * 页面 → Java `/api/v1/providers`、`/api/v1/models`；不存在静态假数据。
 * 更新/启停带 If-Match（rowVersion）；412/428 时保留本地输入并提示重载。
 */
export function ProviderPage() {
  const [providers, setProviders] = useState<readonly ProviderView[]>([]);
  const [models, setModels] = useState<readonly ModelView[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [providerType, setProviderType] = useState('OPENAI_COMPATIBLE');
  const [baseUrl, setBaseUrl] = useState('https://api.openai.com/v1');
  const [apiProtocol, setApiProtocol] = useState('OPENAI_CHAT');
  const [authType, setAuthType] = useState('API_KEY');

  const [modelCode, setModelCode] = useState('');
  const [modelName, setModelName] = useState('');
  const [modelType, setModelType] = useState('CHAT');
  const [selectedProvider, setSelectedProvider] = useState<string | undefined>(undefined);

  const load = useCallback(async (): Promise<void> => {
    setLoading(true);
    setError(null);
    try {
      const page = await providersApi.list(1, 100);
      setProviders(page.items);
      const modelPage = await modelsApi.list(undefined, 1, 100);
      setModels(modelPage.items);
    } catch (cause) {
      setError(cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '加载供应商失败');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void Promise.resolve().then(load);
  }, [load]);

  async function createProvider(): Promise<void> {
    setError(null);
    setNotice(null);
    try {
      await providersApi.create({
        code,
        name,
        providerType,
        baseUrl,
        apiProtocol,
        authType,
        description: '',
      });
      setCode('');
      setName('');
      setNotice('供应商已创建（初始状态 DRAFT，需激活后可用）');
      await load();
    } catch (cause) {
      setError(cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '创建供应商失败');
    }
  }

  async function toggleProvider(provider: ProviderView): Promise<void> {
    setError(null);
    setNotice(null);
    try {
      if (provider.status === 'ACTIVE') {
        await providersApi.disable(provider.providerId, provider.rowVersion);
        setNotice(`供应商 ${provider.code} 已停用`);
      } else {
        await providersApi.activate(provider.providerId, provider.rowVersion);
        setNotice(`供应商 ${provider.code} 已激活`);
      }
      await load();
    } catch (cause) {
      // 412/428 版本冲突：保留本地状态，提示重载后重试
      setError(cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '更新供应商状态失败');
    }
  }

  async function createModel(): Promise<void> {
    setError(null);
    setNotice(null);
    try {
      await modelsApi.create({
        providerId: selectedProvider ?? '',
        code: modelCode,
        name: modelName,
        modelCode: modelCode,
        modelFamily: '',
        modelType,
        description: '',
      });
      setModelCode('');
      setModelName('');
      setNotice('模型已创建；请新增版本并发布后可用于执行');
      await load();
    } catch (cause) {
      setError(cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '创建模型失败');
    }
  }

  return (
    <div className="flex flex-col gap-4">
      <Typography.Title level={4} style={{ marginBottom: 0 }}>
        模型供应商与模型
      </Typography.Title>
      <Alert
        type="info"
        showIcon
        title="Java 公网 API"
        description="请求经 Java 网关 /api/v1/providers 与 /api/v1/models 落 platform_db；API Key 明文不入库、不回显（仅 maskedValue/fingerprint）。"
      />
      {error && <Alert type="error" showIcon title="操作失败" description={error} />}
      {notice && <Alert type="success" showIcon title="操作成功" description={notice} />}

      <Card title="创建供应商">
        <Space orientation="vertical" size={8} style={{ width: '100%' }}>
          <Input value={code} onChange={(e) => setCode(e.target.value)} placeholder="供应商标识，如 openai-main" />
          <Input value={name} onChange={(e) => setName(e.target.value)} placeholder="供应商名称" />
          <Input value={providerType} onChange={(e) => setProviderType(e.target.value)} placeholder="providerType，如 OPENAI_COMPATIBLE" />
          <Input value={baseUrl} onChange={(e) => setBaseUrl(e.target.value)} placeholder="baseUrl" />
          <Input value={apiProtocol} onChange={(e) => setApiProtocol(e.target.value)} placeholder="apiProtocol，如 OPENAI_CHAT" />
          <Input value={authType} onChange={(e) => setAuthType(e.target.value)} placeholder="authType，如 API_KEY" />
          <Button
            type="primary"
            disabled={!code.trim() || !name.trim()}
            onClick={() => void createProvider()}
          >
            创建供应商
          </Button>
        </Space>
      </Card>

      <Card
        title={`供应商列表（共 ${providers.length}）`}
        extra={
          <Button size="small" onClick={() => void load()}>
            刷新
          </Button>
        }
      >
        <Table
          size="small"
          loading={loading}
          rowKey="providerId"
          pagination={false}
          dataSource={[...providers]}
          locale={{ emptyText: '尚无供应商' }}
          columns={[
            { title: 'ID', dataIndex: 'providerId', width: 90 },
            { title: '标识', dataIndex: 'code' },
            { title: '名称', dataIndex: 'name' },
            { title: '协议', dataIndex: 'apiProtocol', width: 130 },
            {
              title: '状态',
              dataIndex: 'status',
              width: 110,
              render: (status: string) => (
                <Tag color={STATUS_COLOR[status] ?? 'default'}>{status}</Tag>
              ),
            },
            {
              title: '操作',
              width: 120,
              render: (_, record: ProviderView) => (
                <Button size="small" onClick={() => void toggleProvider(record)}>
                  {record.status === 'ACTIVE' ? '停用' : '激活'}
                </Button>
              ),
            },
          ]}
        />
      </Card>

      <Card title="创建模型">
        <Space orientation="vertical" size={8} style={{ width: '100%' }}>
          <Select
            style={{ width: '100%' }}
            placeholder="选择供应商"
            value={selectedProvider}
            onChange={setSelectedProvider}
            options={providers.map((p) => ({ value: p.providerId, label: `${p.code}（${p.name}）` }))}
          />
          <Input value={modelCode} onChange={(e) => setModelCode(e.target.value)} placeholder="模型标识，如 gpt-4o-mini" />
          <Input value={modelName} onChange={(e) => setModelName(e.target.value)} placeholder="模型名称" />
          <Input value={modelType} onChange={(e) => setModelType(e.target.value)} placeholder="modelType，如 CHAT" />
          <Button
            type="primary"
            disabled={!selectedProvider || !modelCode.trim()}
            onClick={() => void createModel()}
          >
            创建模型
          </Button>
        </Space>
      </Card>

      <Card title={`模型列表（共 ${models.length}）`}>
        <Table
          size="small"
          loading={loading}
          rowKey="modelId"
          pagination={false}
          dataSource={[...models]}
          locale={{ emptyText: '尚无模型' }}
          columns={[
            { title: 'ID', dataIndex: 'modelId', width: 90 },
            { title: '标识', dataIndex: 'code' },
            { title: '模型编码', dataIndex: 'modelCode' },
            { title: '类型', dataIndex: 'modelType', width: 110 },
            {
              title: '已发布版本',
              dataIndex: 'publishedVersionId',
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
      </Card>
    </div>
  );
}