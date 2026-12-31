/**
 * 平台管理工作台布局（ARCH-004 §5.2）。
 *
 * 左侧导航 + 顶部身份区；所有导航项走深链接路由（可直接分享/刷新恢复）。
 */
import { Layout, Menu, Typography, Button, Space, Breadcrumb } from 'antd';
import {
  ApiOutlined,
  BankOutlined,
  DashboardOutlined,
  DatabaseOutlined,
  ExperimentOutlined,
  LogoutOutlined,
  ToolOutlined,
} from '@ant-design/icons';
import { Link, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { useAuthStore } from '@/stores/auth-store';
import { useHotkeys } from '@/hooks/use-hotkeys';

const { Sider, Header, Content } = Layout;

const ITEMS = [
  { key: '/admin/tenants', icon: <BankOutlined />, label: <Link to="/admin/tenants">租户管理</Link> },
  { key: '/admin/providers', icon: <ApiOutlined />, label: <Link to="/admin/providers">模型供应商</Link> },
  { key: '/admin/prompts', icon: <ApiOutlined />, label: <Link to="/admin/prompts">Prompt 管理</Link> },
  { key: '/admin/knowledge', icon: <DatabaseOutlined />, label: <Link to="/admin/knowledge">知识库</Link> },
  { key: '/admin/tools', icon: <ToolOutlined />, label: <Link to="/admin/tools">工具</Link> },
  { key: '/admin/evaluations', icon: <ExperimentOutlined />, label: <Link to="/admin/evaluations">评测</Link> },
  { key: '/admin/operations', icon: <DashboardOutlined />, label: <Link to="/admin/operations">运维监控</Link> },
];

export function AdminLayout() {
  const location = useLocation();
  const navigate = useNavigate();
  const user = useAuthStore((s) => s.user);
  const logout = useAuthStore((s) => s.logout);

  useHotkeys([
    {
      combo: 'ctrl+k',
      handler: () => {
        navigate('/playground');
      },
    },
  ]);

  function onLogout(): void {
    logout();
    navigate('/login', { replace: true });
  }

  const current = ITEMS.find((item) => location.pathname.startsWith(item.key));

  return (
    <Layout className="min-h-screen">
      <Sider width={220} theme="light" breakpoint="lg" collapsedWidth={64}>
        <div className="px-4 py-5 text-base font-semibold">
          <Link to="/admin/tenants">企业 AI 平台 · 管理</Link>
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
          <Space orientation="vertical" size={0}>
            <Breadcrumb
              items={[{ title: '管理工作台' }, { title: current ? current.key.split('/').pop() : '概览' }]}
            />
            <Typography.Text type="secondary">
              Java 公网 API：/api/v1（浏览器唯一入口）
            </Typography.Text>
          </Space>
          <Space>
            <Button size="small" onClick={() => navigate('/workspace/chat')}>
              AI 应用工作区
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