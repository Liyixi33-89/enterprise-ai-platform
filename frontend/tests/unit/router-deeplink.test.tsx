import { beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { QueryClientProvider } from '@tanstack/react-query';
import { AppRoutes } from '@/app/router';
import { queryClient } from '@/app/query-client';
import { safeRedirect } from '@/features/auth/LoginPage';
import { setAccessToken } from '@/services/api-client';
import { useAuthStore } from '@/stores/auth-store';

const ADMIN = {
  userId: '100',
  tenantId: '0',
  roles: ['PLATFORM_ADMIN'],
  permissions: ['tenant:create', 'tenant:view'],
  authEpoch: 0,
  authorizationEpoch: 0,
};

function renderAt(path: string) {
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[path]}>
        <AppRoutes />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

function mockTenants() {
  vi.stubGlobal(
    'fetch',
    vi.fn(async () => ({
      ok: true,
      status: 200,
      headers: new Headers({ 'Content-Type': 'application/json' }),
      text: async () =>
        JSON.stringify({ data: { items: [], total: 0, page: 1, size: 20 }, traceId: 't' }),
    })),
  );
}

describe('路由骨架与深链接（F0.1）', () => {
  beforeEach(() => {
    setAccessToken(null);
    useAuthStore.setState({ user: null, token: null, loading: false });
    queryClient.clear();
    vi.unstubAllGlobals();
  });

  it('未登录访问深链接 → 登录页并携带 redirect', async () => {
    renderAt('/admin/prompts');
    await waitFor(() => expect(screen.getByPlaceholderText('username')).toBeInTheDocument());
    expect(screen.getByText(/企业 AI 平台/)).toBeInTheDocument();
  });

  it('登录成功后跳回深链接目标', async () => {
    mockTenants();
    renderAt('/login?redirect=%2Fadmin%2Fprompts');
    await userEvent.type(screen.getByPlaceholderText('username'), 'admin');
    await userEvent.type(screen.getByPlaceholderText('password'), 'secret');
    await userEvent.click(screen.getByRole('button', { name: /登\s*录/ }));
    await waitFor(() => expect(useAuthStore.getState().token).not.toBeNull());

    // 登录页已离开，进入 Prompt 管理页
    await waitFor(() => expect(screen.queryByPlaceholderText('username')).not.toBeInTheDocument());
  });

  it('拒绝外部 redirect（防开放重定向）', () => {
    expect(safeRedirect('//evil.com')).toBeNull();
    expect(safeRedirect('https://evil.com')).toBeNull();
    expect(safeRedirect('/workspace/chat')).toBe('/workspace/chat');
    expect(safeRedirect(null)).toBeNull();
  });

  it('旧路径书签重定向到新路由（管理工作台）', async () => {
    setAccessToken('jwt');
    useAuthStore.setState({ user: ADMIN, token: 'jwt', loading: false });
    mockTenants();
    renderAt('/tenants');
    await waitFor(() => expect(screen.getByText('租户列表（共 0）')).toBeInTheDocument());
  });

  it('管理工作台布局包含双工作区入口', async () => {
    setAccessToken('jwt');
    useAuthStore.setState({ user: ADMIN, token: 'jwt', loading: false });
    mockTenants();
    renderAt('/admin/tenants');
    await waitFor(() => expect(screen.getByText('管理工作台')).toBeInTheDocument());
    expect(screen.getByText('AI 应用工作区')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /租户管理/ })).toBeInTheDocument();
  });

  it('Ctrl+K 跳转 Playground 调试工作区', async () => {
    setAccessToken('jwt');
    useAuthStore.setState({ user: ADMIN, token: 'jwt', loading: false });
    mockTenants();
    renderAt('/admin/tenants');
    await waitFor(() => expect(screen.getByText('管理工作台')).toBeInTheDocument());
    await userEvent.keyboard('{Control>}k{/Control}');
    await waitFor(() => expect(screen.getByText('Playground 调试工作区')).toBeInTheDocument());
  });

  it('未实现页面展示占位提示，不渲染静态假数据', async () => {
    setAccessToken('jwt');
    useAuthStore.setState({ user: ADMIN, token: 'jwt', loading: false });
    renderAt('/admin/evaluations');
    await waitFor(() => expect(screen.getByText('页面待实现')).toBeInTheDocument());
    expect(screen.getByRole('heading', { name: '评测' })).toBeInTheDocument();
  });
});