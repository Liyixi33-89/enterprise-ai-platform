import { Layout, Menu, Typography } from 'antd';
import {
  ApiOutlined,
  CommentOutlined,
  DashboardOutlined,
  DatabaseOutlined,
  ToolOutlined,
} from '@ant-design/icons';
import { Link, Outlet, useLocation } from 'react-router-dom';

const { Sider, Header, Content } = Layout;

const ITEMS = [
  { key: '/chat', icon: <CommentOutlined />, label: <Link to="/chat">对话工作台</Link> },
  { key: '/rag', icon: <DatabaseOutlined />, label: <Link to="/rag">知识库 / RAG</Link> },
  { key: '/prompts', icon: <ApiOutlined />, label: <Link to="/prompts">Prompt 管理</Link> },
  { key: '/tools', icon: <ToolOutlined />, label: <Link to="/tools">工具</Link> },
  { key: '/monitoring', icon: <DashboardOutlined />, label: <Link to="/monitoring">运维监控</Link> },
];

export function AppLayout() {
  const location = useLocation();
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
          className="flex items-center bg-white px-6"
          style={{ borderBottom: '1px solid #f0f0f0' }}
        >
          <Typography.Text type="secondary">Python AI 平台 · FastAPI + LangGraph</Typography.Text>
        </Header>
        <Content className="p-6">
          <Outlet />
        </Content>
      </Layout>
    </Layout>
  );
}