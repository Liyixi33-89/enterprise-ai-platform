import { useState } from 'react';
import { Alert, Button, Card, Input, Space, Typography } from 'antd';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { ApiError } from '@/services/api-client';
import { useAuthStore } from '@/stores/auth-store';

/** 深链接目标：只接受站内绝对路径（拒绝 //evil.com 之类的外部跳转，ARCH-004 §14.5）。 */
export function safeRedirect(raw: string | null): string | null {
  if (!raw) return null;
  if (!raw.startsWith('/') || raw.startsWith('//')) return null;
  return raw;
}

/**
 * 登录页（POST /api/v1/auth/login）。
 *
 * 登录成功后 accessToken 仅存内存（Zustand），跳转深链接目标（?redirect=）或缺省管理工作台。
 * 错误按服务端统一错误码展示（UNAUTHORIZED / ACCESS_DENIED / TENANT_CONTEXT_MISMATCH …）。
 */
export function LoginPage() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const login = useAuthStore((s) => s.login);
  const loading = useAuthStore((s) => s.loading);
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [tenantId, setTenantId] = useState('');
  const [error, setError] = useState<string | null>(null);

  async function submit(): Promise<void> {
    setError(null);
    try {
      await login(username, password, tenantId);
      const target = safeRedirect(searchParams.get('redirect'));
      navigate(target ?? '/admin/tenants', { replace: true });
    } catch (cause) {
      if (cause instanceof ApiError) {
        setError(`${cause.code}: ${cause.message}`);
      } else {
        setError(cause instanceof Error ? cause.message : '登录失败');
      }
    }
  }

  return (
    <div className="flex min-h-screen items-center justify-center bg-gray-50">
      <Card title="企业 AI 平台 · 登录" style={{ width: 420 }}>
        <Space orientation="vertical" size={12} style={{ width: '100%' }}>
          <Typography.Text type="secondary">
            浏览器经 Java 公网 API（/api/v1）认证；令牌只保存在内存。
          </Typography.Text>
          <Input
            addonBefore="用户名"
            value={username}
            autoComplete="username"
            onChange={(e) => setUsername(e.target.value)}
            placeholder="username"
          />
          <Input.Password
            addonBefore="密码"
            value={password}
            autoComplete="current-password"
            onChange={(e) => setPassword(e.target.value)}
            placeholder="password"
          />
          <Input
            addonBefore="租户 ID"
            value={tenantId}
            onChange={(e) => setTenantId(e.target.value)}
            placeholder="可选（多租户成员必填）"
          />
          {error && <Alert type="error" showIcon title="登录失败" description={error} />}
          <Button
            type="primary"
            block
            loading={loading}
            disabled={!username.trim() || !password}
            onClick={() => void submit()}
          >
            登录
          </Button>
        </Space>
      </Card>
    </div>
  );
}