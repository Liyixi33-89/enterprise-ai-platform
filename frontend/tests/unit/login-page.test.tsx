import { beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { LoginPage } from '@/features/auth/LoginPage';
import { setAccessToken } from '@/services/api-client';
import { useAuthStore } from '@/stores/auth-store';

function mockFetch(status: number, body: unknown) {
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

function renderLogin() {
  return render(
    <MemoryRouter initialEntries={['/login']}>
      <LoginPage />
    </MemoryRouter>,
  );
}

describe('LoginPage', () => {
  beforeEach(() => {
    setAccessToken(null);
    useAuthStore.setState({ user: null, token: null, loading: false });
    vi.unstubAllGlobals();
  });

  it('空用户名或密码时登录按钮禁用', () => {
    renderLogin();
    expect(screen.getByRole('button', { name: /登\s*录/ })).toBeDisabled();
  });

  it('登录失败展示错误码与消息', async () => {
    mockFetch(401, { error: { code: 'UNAUTHORIZED', message: 'Authentication required.' }, traceId: 't' });
    renderLogin();
    await userEvent.type(screen.getByPlaceholderText('username'), 'alice');
    await userEvent.type(screen.getByPlaceholderText('password'), 'wrong');
    await userEvent.click(screen.getByRole('button', { name: /登\s*录/ }));
    await waitFor(() => expect(screen.getByText('登录失败')).toBeInTheDocument());
    expect(screen.getByText(/UNAUTHORIZED: Authentication required\./)).toBeInTheDocument();
  });

  it('登录成功写入内存令牌', async () => {
    mockFetch(200, {
      data: {
        accessToken: 'jwt-login',
        refreshToken: '',
        expiresIn: 1800,
        user: {
          userId: '100',
          tenantId: '0',
          roles: ['PLATFORM_ADMIN'],
          permissions: ['tenant:create'],
          authEpoch: 0,
          authorizationEpoch: 0,
        },
      },
      traceId: 't',
    });
    renderLogin();
    await userEvent.type(screen.getByPlaceholderText('username'), 'admin');
    await userEvent.type(screen.getByPlaceholderText('password'), 'secret');
    await userEvent.click(screen.getByRole('button', { name: /登\s*录/ }));
    await waitFor(() => expect(useAuthStore.getState().token).toBe('jwt-login'));
  });
});