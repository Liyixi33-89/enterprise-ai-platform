import { useEffect, useState } from 'react';
import { Alert, Card, Col, Row, Statistic, Tag, Typography } from 'antd';

interface Ready {
  readonly status: string;
  readonly models: number;
  readonly java_bridge: string;
}

export function MonitoringPage() {
  const [ready, setReady] = useState<Ready | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    void (async () => {
      try {
        // 就绪探针在 /health/ready，不在 /api/v1/ai 前缀下。
        const response = await fetch('/health/ready', { headers: { Accept: 'application/json' } });
        if (!response.ok) {
          throw new Error(`health ${response.status}`);
        }
        setReady((await response.json()) as Ready);
      } catch (cause) {
        setError(cause instanceof Error ? cause.message : '探针请求失败');
      }
    })();
  }, []);

  return (
    <div className="flex flex-col gap-4">
      <Typography.Title level={4} style={{ marginBottom: 0 }}>
        运维监控
      </Typography.Title>
      {error && <Alert type="error" showIcon title="探针失败" description={error} />}

      <Row gutter={[16, 16]}>
        <Col xs={24} md={8}>
          <Card>
            <Statistic
              title="就绪状态"
              value={ready?.status ?? 'UNKNOWN'}
              valueStyle={{ color: ready?.status === 'UP' ? '#3f8600' : '#cf1322' }}
            />
          </Card>
        </Col>
        <Col xs={24} md={8}>
          <Card>
            <Statistic title="已注册模型" value={ready?.models ?? 0} />
          </Card>
        </Col>
        <Col xs={24} md={8}>
          <Card>
            <Statistic title="外部业务桥接" value={ready?.java_bridge ?? 'not-configured'} />
          </Card>
        </Col>
      </Row>

      <Card title="已知约束">
        <Typography.Paragraph style={{ marginBottom: 8 }}>
          <Tag color="warning">未配置模型</Tag>对话返回 MODEL_NOT_CONFIGURED，不返回伪造答案。
        </Typography.Paragraph>
        <Typography.Paragraph style={{ marginBottom: 8 }}>
          <Tag color="processing">内存向量库</Tag>P0 使用内存检索，替换 pgvector 不影响调用方。
        </Typography.Paragraph>
        <Typography.Paragraph style={{ marginBottom: 0 }}>
          <Tag color="default">未接入告警</Tag>Prometheus/Grafana 与告警规则尚未落地。
        </Typography.Paragraph>
      </Card>
    </div>
  );
}