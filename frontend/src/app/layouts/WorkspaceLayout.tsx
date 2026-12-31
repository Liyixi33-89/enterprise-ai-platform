/**
 * AI 应用工作区布局（ARCH-004 §5.3）+ Playground 调试工作区入口。
 *
 * 工作区只消费 Java 公网 API（/api/v1）与 Java 代理的 SSE，不直连 Python。
 */
import { Layout, Menu, Typography, Button, Space } from 'antd';
import {
  CommentOutlined,
  DatabaseOutlined,
  ExperimentOutlined,
  HistoryOutlined,
  LogoutOutlined,
  RobotOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons';
import { Link, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { useAuthStore } from '@/stores/auth-store';

const { Sider, Header, Content } = Layout;

const ITEMS = [
  { key: '/workspace/chat', icon: <CommentOutlined />, label: <Link to="/workspace/chat">对话</Link> },
  { key: '/workspace/rag', icon: <DatabaseOutlined />, label: <Link to="/workspace/rag">知识库问答</Link> },
  { key: '/workspace/agent', icon: <RobotOutlined />, label: <Link to="/workspace/agent">Agent</Link> },
  { key: '/workspace/workflow', icon: <ThunderboltOutlined />, label: <Link to="/workspace/workflow">Workflow</Link> },
  { key: '/workspace/history', icon: <HistoryOutlined />, label: <Link to="/workspace/history">执行历史</Link> },
  { key: '/playground', icon: <ExperimentOutlined />, label: <Link to="/playground">Playground</Link> },
];

export function WorkspaceLayout() {
  const location = useLocation();
  const navigate = useNavigate();
  const user = useAuthStore((s) => s.user);
  const logout = useAuthStore((s) => s.logout);

  function onLogout(): void {
    logout();
    navigate('/login', { replace: true });
  }

  return (
    <Layout className="min-h-screen">
      <Sider width={220} theme="light" breakpoint="lg" collapsedWidth={64}>
        <div className="px-4 py-5 text-base font-semibold">
          <Link to="/workspace/chat">AI 应用工作区</Link>
        </div>
        <Menu
          mode="inline"
          selectedKeys={[location.pathname]}
          items={ITEMS}
          style={{ borderInlineEnd: 'none' }}
        />
      </Sider>
      <Layout>
        <Header
          className="flex items-center justify-between bg-white px-6"
          style={{ borderBottom: '1px solid #f0f0f0' }}
        >
          <Typography.Text type="secondary">
            执行经 Java 授权与代理；浏览器不直连 Python /internal/v1
          </Typography.Text>
          <Space>
            <Button size="small" onClick={() => navigate('/admin/tenants')}>
              管理工作台
            </Button>
            <Typography.Text type="secondary">
              {user ? `用户 ${user.userId} · 租户 ${user.tenantId}` : '未登录'}
            </Typography.Text>
            <Button size="small" icon={<LogoutOutlined />} onClick={onLogout} aria-label="退出登录">
              退出
            </Button>
          </Space>
        </Header>
        <Content className="p-6">
          <Outlet />
        </Content>
      </Layout>
    </Layout>
  );
}