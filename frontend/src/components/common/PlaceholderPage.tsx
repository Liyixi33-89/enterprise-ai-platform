import { Alert, Card, Typography } from 'antd';

interface PlaceholderPageProps {
  readonly title: string;
  readonly description: string;
}

/**
 * 占位页面（F0.1）：路由骨架已就位，业务页面按任务卡 F1.1/F2.1/F3.1 逐个替换。
 * 不展示静态假数据（避免「不能静态数据收口」）。
 */
export function PlaceholderPage({ title, description }: PlaceholderPageProps) {
  return (
    <div className="max-w-3xl">
      <Typography.Title level={4}>{title}</Typography.Title>
      <Card>
        <Alert type="info" showIcon title="页面待实现" description={description} />
      </Card>
    </div>
  );
}