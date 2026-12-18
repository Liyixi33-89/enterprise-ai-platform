import { Layout, Menu, Typography, Button, Space } from 'antd';
import {
  ApiOutlined,
  CommentOutlined,
  DashboardOutlined,
  DatabaseOutlined,
  ToolOutlined,
  BankOutlined,
  LogoutOutlined,
} from '@ant-design/icons';
import { Link, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { useAuthStore } from '@/stores/auth-store';

const { Sider, Header, Content } = Layout;

const ITEMS = [
  { key: '/tenants', icon: <BankOutlined />, label: <Link to="/tenants">租户管理</Link> },
  { key: '/chat', icon: <CommentOutlined />, label: <Link to="/chat">对话工作台</Link> },
  { key: '/rag', icon: <DatabaseOutlined />, label: <Link to="/rag">知识库 / RAG</Link> },
  { key: '/prompts', icon: <ApiOutlined />, label: <Link to="/prompts">Prompt 管理</Link> },
  { key: '/tools', icon: <ToolOutlined />, label: <Link to="/tools">工具</Link> },
  { key: '/monitoring', icon: <DashboardOutlined />, label: <Link to="/monitoring">运维监控</Link> },
];

export function AppLayout() {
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
        <div className="px-4 py-5 text-base font-semibold">企业 AI 平台</div>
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
            Java 公网 API（/api/v1）· 原型页过渡走 /api/v1/ai
          </Typography.Text>
          <Space>
            <Typography.Text type="secondary">
              {user ? `用户 ${user.userId} · 租户 ${user.tenantId}` : '未登录'}
            </Typography.Text>
            <Button size="small" icon={<LogoutOutlined />} onClick={onLogout}>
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