import { useState } from 'react';
import { Alert, Button, Card, Empty, Input, Space, Tag, Typography } from 'antd';
import { legacyRequest } from '@/services/api-client';
import { subscribeSse, type ConnectionState } from '@/services/sse-client';

interface ChatResult {
  readonly run_id: string;
  readonly status: string;
  readonly answer: string | null;
  readonly steps: readonly { index: number; kind: string; detail: string; elapsedMs: number }[];
  readonly error: string | null;
}

const STATUS_COLOR: Record<string, string> = {
  SUCCEEDED: 'success',
  RUNNING: 'processing',
  FAILED: 'error',
  TIMEOUT: 'warning',
};

export function ChatPage() {
  const [message, setMessage] = useState('');
  const [result, setResult] = useState<ChatResult | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [streamText, setStreamText] = useState('');
  const [connection, setConnection] = useState<ConnectionState>('IDLE');

  async function send(): Promise<void> {
    setLoading(true);
    setError(null);
    setResult(null);
    try {
      setResult(await legacyRequest<ChatResult>('/chat', { method: 'POST', body: { message } }));
    } catch (cause) {
      const code = cause instanceof Error ? cause.message : '请求失败';
      setError(code);
    } finally {
      setLoading(false);
    }
  }

  function stream(): void {
    setStreamText('');
    subscribeSse({
      path: `/chat/stream?message=${encodeURIComponent(message)}`,
      getToken: () => null,
      onStateChange: setConnection,
      onEvent: (event) => {
        const answer = event.payload.answer;
        if (typeof answer === 'string') {
          setStreamText(answer);
        }
      },
    });
  }

  return (
    <div className="flex max-w-3xl flex-col gap-4">
      <Typography.Title level={4} style={{ marginBottom: 0 }}>
        对话工作台
      </Typography.Title>
      <Alert
        type="info"
        showIcon
        title="未配置模型时明确失败"
        description="服务返回 MODEL_NOT_CONFIGURED 表示尚未接入供应商，平台不会返回伪造答案。"
      />

      <Card>
        <Space.Compact style={{ width: '100%' }}>
          <Input
            value={message}
            placeholder="例如：公司的差旅报销标准是什么？"
            onChange={(event) => setMessage(event.target.value)}
            onPressEnter={() => void send()}
          />
          <Button type="primary" loading={loading} disabled={!message.trim()} onClick={() => void send()}>
            发送
          </Button>
          <Button disabled={!message.trim()} onClick={stream}>
            SSE
          </Button>
        </Space.Compact>
        <Typography.Text type="secondary">SSE 连接状态：{connection}</Typography.Text>
      </Card>

      {error && <Alert type="error" showIcon title="调用失败" description={error} />}
      {streamText && <Card title="流式结果">{streamText}</Card>}

      {result && (
        <Card title={result.error ? '执行失败' : '执行结果'}>
          <Space orientation="vertical" size={8} style={{ width: '100%' }}>
            <span>
              状态：
              <Tag color={STATUS_COLOR[result.status] ?? 'default'}>{result.status}</Tag>
            </span>
            <Typography.Paragraph style={{ marginBottom: 0 }}>
              {result.answer ?? result.error ?? '无输出'}
            </Typography.Paragraph>
            {result.steps.length > 0 && (
              <Typography.Text type="secondary">
                轨迹：{result.steps.map((s) => `${s.kind}(${s.elapsedMs}ms)`).join(' → ')}
              </Typography.Text>
            )}
          </Space>
        </Card>
      )}

      {!result && !error && !streamText && <Empty description="尚无对话结果" />}
    </div>
  );
}