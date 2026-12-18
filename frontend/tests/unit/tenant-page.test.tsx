import { beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { TenantPage } from '@/features/tenant/TenantPage';
import { setAccessToken } from '@/services/api-client';
import { useAuthStore } from '@/stores/auth-store';

function mockFetchOnce(status: number, body: unknown) {
  const response = {
    ok: status < 400,
    status,
    headers: new Headers({ 'Content-Type': 'application/json' }),
    text: async () => JSON.stringify(body),
  } as unknown as Response;
  const spy = vi.fn(async () => response);
  vi.stubGlobal('fetch', spy);
  return spy;
}

const ADMIN = {
  userId: '100',
  tenantId: '0',
  roles: ['PLATFORM_ADMIN'],
  permissions: ['tenant:create', 'tenant:view'],
  authEpoch: 0,
  authorizationEpoch: 0,
};

describe('TenantPage', () => {
  beforeEach(() => {
    setAccessToken('jwt-admin');
    useAuthStore.setState({ user: ADMIN, token: 'jwt-admin', loading: false });
    vi.unstubAllGlobals();
  });

  it('加载租户列表并展示', async () => {
    const spy = mockFetchOnce(200, {
      data: {
        items: [
          {
            tenantId: '1',
            code: 'acme-a',
            name: 'Acme A',
            contact: '张三',
            contactEmail: 'a@acme.example.com',
            tenantType: 'ENTERPRISE',
            timezone: 'Asia/Shanghai',
            status: 'PENDING',
            rowVersion: 0,
            createdAt: '2026-12-18T02:00:00Z',
          },
        ],
        total: 1,
        page: 1,
        size: 100,
      },
      traceId: 't',
    });
    render(<TenantPage />);
    await waitFor(() => expect(screen.getByText('acme-a')).toBeInTheDocument());
    expect(screen.getByText('PENDING')).toBeInTheDocument();
    const [url] = spy.mock.calls[0] as unknown as [string];
    expect(url).toBe('/api/v1/tenants?page=1&size=100');
  });

  it('无 tenant:create 权限时不显示创建表单', async () => {
    useAuthStore.setState({
      user: { ...ADMIN, permissions: ['tenant:view'] },
      token: 'jwt-admin',
      loading: false,
    });
    mockFetchOnce(200, { data: { items: [], total: 0, page: 1, size: 100 }, traceId: 't' });
    render(<TenantPage />);
    await waitFor(() => expect(screen.getByText('租户列表（共 0）')).toBeInTheDocument());
    expect(screen.queryByText('创建租户')).not.toBeInTheDocument();
  });

  it('创建租户提交到 /api/v1/tenants', async () => {
    const responses = [
      { ok: true, status: 200, headers: new Headers(), text: async () => JSON.stringify({ data: { items: [], total: 0, page: 1, size: 100 }, traceId: 't' }) },
      { ok: true, status: 201, headers: new Headers(), text: async () => JSON.stringify({ data: {}, traceId: 't' }) },
      { ok: true, status: 200, headers: new Headers(), text: async () => JSON.stringify({ data: { items: [], total: 0, page: 1, size: 100 }, traceId: 't' }) },
    ];
    const spy = vi.fn(async () => responses.shift() as unknown as Response);
    vi.stubGlobal('fetch', spy);
    render(<TenantPage />);
    await waitFor(() => expect(screen.getByText('创建租户')).toBeInTheDocument());
    await userEvent.type(screen.getByPlaceholderText('acme-new-001'), 'acme-new-001');
    const inputs = screen.getAllByRole('textbox');
    // 租户标识 / 名称 / 联系人 / 联系邮箱 / 类型 / 时区
    await userEvent.type(inputs[1]!, '新租户');
    await userEvent.type(inputs[2]!, '张三');
    await userEvent.type(inputs[3]!, 'admin@acme.example.com');
    await userEvent.click(screen.getByRole('button', { name: /创\s*建/ }));
    await waitFor(() => expect(spy).toHaveBeenCalledTimes(3));
    const [url, init] = spy.mock.calls[1] as unknown as [string, RequestInit];
    expect(url).toBe('/api/v1/tenants');
    expect(JSON.parse(init.body as string)).toMatchObject({
      code: 'acme-new-001',
      name: '新租户',
      contact: '张三',
      contactEmail: 'admin@acme.example.com',
    });
  });
});