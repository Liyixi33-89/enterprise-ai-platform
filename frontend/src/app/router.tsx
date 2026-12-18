import { Navigate, Outlet, Route, Routes } from 'react-router-dom';
import { AppLayout } from '@/app/layouts/AppLayout';
import { ChatPage } from '@/features/chat/ChatPage';
import { RagPage } from '@/features/rag/RagPage';
import { PromptPage } from '@/features/prompt/PromptPage';
import { ToolPage } from '@/features/tool/ToolPage';
import { MonitoringPage } from '@/features/monitoring/MonitoringPage';
import { LoginPage } from '@/features/auth/LoginPage';
import { TenantPage } from '@/features/tenant/TenantPage';
import { useAuthStore } from '@/stores/auth-store';

/** 需要登录的路由：未登录（令牌不在内存）跳转登录页。 */
function RequireAuth() {
  const token = useAuthStore((s) => s.token);
  if (!token) {
    return <Navigate to="/login" replace />;
  }
  return <Outlet />;
}

export function AppRoutes() {
  return (
    <Routes>
      <Route path="/" element={<Navigate to="/tenants" replace />} />
      <Route path="/login" element={<LoginPage />} />
      <Route element={<RequireAuth />}>
        <Route element={<AppLayout />}>
          <Route path="/tenants" element={<TenantPage />} />
          <Route path="/chat" element={<ChatPage />} />
          <Route path="/rag" element={<RagPage />} />
          <Route path="/prompts" element={<PromptPage />} />
          <Route path="/tools" element={<ToolPage />} />
          <Route path="/monitoring" element={<MonitoringPage />} />
        </Route>
      </Route>
      <Route path="*" element={<Navigate to="/tenants" replace />} />
    </Routes>
  );
}