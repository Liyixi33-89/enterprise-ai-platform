import { Navigate, Route, Routes } from 'react-router-dom';
import { AppLayout } from '@/app/layouts/AppLayout';
import { ChatPage } from '@/features/chat/ChatPage';
import { RagPage } from '@/features/rag/RagPage';
import { PromptPage } from '@/features/prompt/PromptPage';
import { ToolPage } from '@/features/tool/ToolPage';
import { MonitoringPage } from '@/features/monitoring/MonitoringPage';

export function AppRoutes() {
  return (
    <Routes>
      <Route path="/" element={<Navigate to="/chat" replace />} />
      <Route element={<AppLayout />}>
        <Route path="/chat" element={<ChatPage />} />
        <Route path="/rag" element={<RagPage />} />
        <Route path="/prompts" element={<PromptPage />} />
        <Route path="/tools" element={<ToolPage />} />
        <Route path="/monitoring" element={<MonitoringPage />} />
      </Route>
      <Route path="*" element={<Navigate to="/chat" replace />} />
    </Routes>
  );
}