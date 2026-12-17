// 故意违规反例 AV-002：Token 写入 localStorage（AI-RULE-FE-005）
export function badStore(token: string): void {
  localStorage.setItem('access_token', token);
}