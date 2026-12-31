import { Navigate, Outlet, Route, Routes, useLocation } from 'react-router-dom';
import { AdminLayout } from '@/app/layouts/AdminLayout';
import { WorkspaceLayout } from '@/app/layouts/WorkspaceLayout';
import { ChatPage } from '@/features/chat/ChatPage';
import { RagPage } from '@/features/rag/RagPage';
import { PromptPage } from '@/features/prompt/PromptPage';
import { ToolPage } from '@/features/tool/ToolPage';
import { MonitoringPage } from '@/features/monitoring/MonitoringPage';
import { LoginPage } from '@/features/auth/LoginPage';
import { TenantPage } from '@/features/tenant/TenantPage';
import { PlaygroundPage } from '@/features/playground/PlaygroundPage';
import { HistoryPage } from '@/features/workspace/HistoryPage';
import { PlaceholderPage } from '@/components/common/PlaceholderPage';
import { useAuthStore } from '@/stores/auth-store';

/**
 * 需要登录的路由：未登录（令牌不在内存）跳转登录页。
 *
 * <p>深链接：登录成功后回到原始目标路径（`?redirect=`），便于分享/刷新恢复。
 */
function RequireAuth() {
  const token = useAuthStore((s) => s.token);
  const location = useLocation();
  if (!token) {
    const target = `${location.pathname}${location.search}`;
    const query = target && target !== '/' ? `?redirect=${encodeURIComponent(target)}` : '';
    return <Navigate to={`/login${query}`} replace />;
  }
  return <Outlet />;
}

export function AppRoutes() {
  return (
    <Routes>
      <Route path="/" element={<Navigate to="/admin/tenants" replace />} />
      <Route path="/login" element={<LoginPage />} />
      <Route element={<RequireAuth />}>
        {/* 平台管理工作台 */}
        <Route element={<AdminLayout />}>
          <Route path="/admin/tenants" element={<TenantPage />} />
          <Route
            path="/admin/providers"
            element={
              <PlaceholderPage
                title="模型供应商与模型"
                description="Provider / Model 配置管理（F1.1）：页面 → Java /api/v1 → Python 实际配置，不使用静态数据。"
              />
            }
          />
          <Route path="/admin/prompts" element={<PromptPage />} />
          <Route
            path="/admin/knowledge"
            element={
              <PlaceholderPage
                title="知识库与文档"
                description="知识库、文档上传与生命周期、检索调试（F1.1）：状态以 Java 服务端为准。"
              />
            }
          />
          <Route path="/admin/tools" element={<ToolPage />} />
          <Route
            path="/admin/evaluations"
            element={
              <PlaceholderPage
                title="评测"
                description="评测数据集与任务（F3.1）：/api/v1/evaluations* 已就绪，页面随 F3.1 落地。"
              />
            }
          />
          <Route path="/admin/operations" element={<MonitoringPage />} />
        </Route>
        {/* AI 应用工作区 */}
        <Route element={<WorkspaceLayout />}>
          <Route path="/workspace/chat" element={<ChatPage />} />
          <Route path="/workspace/rag" element={<RagPage />} />
          <Route
            path="/workspace/agent"
            element={
              <PlaceholderPage
                title="Agent 对话"
                description="三栏 Agent Playground（F2.1）：原版本固定、两工具、审批/UNKNOWN、断线重放。"
              />
            }
          />
          <Route
            path="/workspace/workflow"
            element={
              <PlaceholderPage
                title="Workflow 执行"
                description="ReactFlow 编排与实时图（F2.1）：运行态不改 definition。"
              />
            }
          />
          <Route path="/workspace/history" element={<HistoryPage />} />
          <Route path="/playground" element={<PlaygroundPage />} />
        </Route>
      </Route>
      {/* 旧路径兼容（书签/深链接不 404） */}
      <Route path="/tenants" element={<Navigate to="/admin/tenants" replace />} />
      <Route path="/chat" element={<Navigate to="/workspace/chat" replace />} />
      <Route path="/rag" element={<Navigate to="/workspace/rag" replace />} />
      <Route path="/prompts" element={<Navigate to="/admin/prompts" replace />} />
      <Route path="/tools" element={<Navigate to="/admin/tools" replace />} />
      <Route path="/monitoring" element={<Navigate to="/admin/operations" replace />} />
      {/* 未知路径：登录态回管理工作台，未登录由 RequireAuth 兜底 */}
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}