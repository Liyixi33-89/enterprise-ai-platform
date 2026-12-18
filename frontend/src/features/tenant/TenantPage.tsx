import { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Input, Space, Table, Tag, Typography } from 'antd';
import { ApiError, requestData } from '@/services/api-client';
import { useAuthStore } from '@/stores/auth-store';

interface TenantView {
  readonly tenantId: string;
  readonly code: string;
  readonly name: string;
  readonly contact: string;
  readonly contactEmail: string;
  readonly tenantType: string;
  readonly timezone: string;
  readonly status: string;
  readonly rowVersion: number;
  readonly createdAt: string;
}

interface Paginated<T> {
  readonly items: readonly T[];
  readonly total: number;
  readonly page: number;
  readonly size: number;
}

const STATUS_COLOR: Record<string, string> = {
  PENDING: 'processing',
  ACTIVE: 'success',
  SUSPENDED: 'warning',
  DELETING: 'error',
  DELETED: 'default',
};

/** 租户管理页（Java 公网 API：GET/POST /api/v1/tenants）。 */
export function TenantPage() {
  const user = useAuthStore((s) => s.user);
  const canCreate = useAuthStore((s) => s.can('tenant:create'));
  const [tenants, setTenants] = useState<readonly TenantView[]>([]);
  const [total, setTotal] = useState(0);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [contact, setContact] = useState('');
  const [contactEmail, setContactEmail] = useState('');
  const [tenantType, setTenantType] = useState('ENTERPRISE');
  const [timezone, setTimezone] = useState('Asia/Shanghai');

  const load = useCallback(async (): Promise<void> => {
    setLoading(true);
    setError(null);
    try {
      const page = await requestData<Paginated<TenantView>>('/tenants', {
        query: { page: 1, size: 100 },
      });
      setTenants(page.items);
      setTotal(page.total);
    } catch (cause) {
      setError(cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '加载租户失败');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    // 异步加载：状态更新发生在 awaited 回调中（非 effect 体内同步 setState）
    void Promise.resolve().then(load);
  }, [load]);

  async function createTenant(): Promise<void> {
    setError(null);
    try {
      await requestData<TenantView>('/tenants', {
        method: 'POST',
        body: { code, name, contact, contactEmail, tenantType, timezone },
      });
      setCode('');
      setName('');
      setContact('');
      setContactEmail('');
      await load();
    } catch (cause) {
      setError(cause instanceof ApiError ? `${cause.code}: ${cause.message}` : '创建租户失败');
    }
  }

  return (
    <div className="flex flex-col gap-4">
      <Typography.Title level={4} style={{ marginBottom: 0 }}>
        租户管理
      </Typography.Title>
      <Alert
        type="info"
        showIcon
        title="Java 公网 API"
        description="请求经 Java 网关 /api/v1/tenants 落 platform_db（sys_tenant）；新租户初始状态 PENDING 并初始化默认角色与权限目录。"
      />
      {user && (
        <Typography.Text type="secondary">
          当前用户：{user.userId} · 租户 {user.tenantId} · 角色 [{user.roles.join(', ')}]
        </Typography.Text>
      )}
      {error && <Alert type="error" showIcon title="操作失败" description={error} />}

      {canCreate && (
        <Card title="创建租户">
          <Space orientation="vertical" size={8} style={{ width: '100%' }}>
            <Input value={code} onChange={(e) => setCode(e.target.value)} addonBefore="租户标识" placeholder="acme-new-001" />
            <Input value={name} onChange={(e) => setName(e.target.value)} addonBefore="租户名称" />
            <Input value={contact} onChange={(e) => setContact(e.target.value)} addonBefore="联系人" />
            <Input value={contactEmail} onChange={(e) => setContactEmail(e.target.value)} addonBefore="联系邮箱" />
            <Input value={tenantType} onChange={(e) => setTenantType(e.target.value)} addonBefore="租户类型" placeholder="ENTERPRISE / TEAM / TRIAL" />
            <Input value={timezone} onChange={(e) => setTimezone(e.target.value)} addonBefore="默认时区" />
            <Button
              type="primary"
              disabled={!code.trim() || !name.trim() || !contact.trim() || !contactEmail.trim()}
              onClick={() => void createTenant()}
            >
              创建
            </Button>
          </Space>
        </Card>
      )}

      <Card title={`租户列表（共 ${total}）`} extra={<Button size="small" onClick={() => void load()}>刷新</Button>}>
        <Table
          size="small"
          loading={loading}
          rowKey="tenantId"
          pagination={false}
          dataSource={[...tenants]}
          locale={{ emptyText: '尚无租户' }}
          columns={[
            { title: 'ID', dataIndex: 'tenantId', width: 80 },
            { title: '标识', dataIndex: 'code' },
            { title: '名称', dataIndex: 'name' },
            { title: '类型', dataIndex: 'tenantType', width: 110 },
            {
              title: '状态',
              dataIndex: 'status',
              width: 110,
              render: (status: string) => (
                <Tag color={STATUS_COLOR[status] ?? 'default'}>{status}</Tag>
              ),
            },
            { title: '时区', dataIndex: 'timezone', width: 130 },
          ]}
        />
      </Card>
    </div>
  );
}