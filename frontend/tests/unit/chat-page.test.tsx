import { describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ChatPage } from '@/features/chat/ChatPage';

const sendButton = () => screen.getByRole('button', { name: /发\s*送/ });
const input = () => screen.getByPlaceholderText(/差旅报销/);

function mockFetch(status: number, body: unknown) {
  const response = {
    ok: status < 400,
    status,
    headers: new Headers({ 'Content-Type': 'application/json' }),
    text: async () => JSON.stringify(body),
  } as unknown as Response;
  vi.stubGlobal('fetch', vi.fn(async () => response));
}

describe('ChatPage', () => {
  it('空消息禁止发送', () => {
    render(<ChatPage />);
    expect(sendButton()).toBeDisabled();
  });

  it('未配置模型时显示明确错误', async () => {
    mockFetch(503, { error: { code: 'MODEL_NOT_CONFIGURED', message: '尚未配置模型供应商' } });
    render(<ChatPage />);
    await userEvent.type(input(), '你好');
    await userEvent.click(sendButton());
    await waitFor(() => expect(screen.getByText('调用失败')).toBeInTheDocument());
    expect(screen.getByText('尚未配置模型供应商')).toBeInTheDocument();
  });

  it('成功时展示状态与轨迹', async () => {
    mockFetch(200, {
      run_id: 'r1',
      status: 'SUCCEEDED',
      answer: '住宿上限 600 元',
      steps: [{ index: 0, kind: 'MODEL', detail: 'model=x', elapsedMs: 12 }],
      error: null,
    });
    render(<ChatPage />);
    await userEvent.type(input(), '住宿标准');
    await userEvent.click(sendButton());
    await waitFor(() => expect(screen.getByText('住宿上限 600 元')).toBeInTheDocument());
    expect(screen.getByText('SUCCEEDED')).toBeInTheDocument();
    expect(screen.getByText(/MODEL\(12ms\)/)).toBeInTheDocument();
  });

  it('提示不会伪造答案', () => {
    render(<ChatPage />);
    expect(screen.getByText('未配置模型时明确失败')).toBeInTheDocument();
    vi.unstubAllGlobals();
  });
});