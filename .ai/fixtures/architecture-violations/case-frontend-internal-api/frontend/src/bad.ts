// 故意违规反例 AV-001：React 直接访问 Python 内部 API（AI-RULE-ARCH-006）
export async function badCall(): Promise<Response> {
  return fetch('/internal/v1/executions', { method: 'POST' });
}