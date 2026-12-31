/**
 * 会话临时状态清理登记处（ARCH-004 §6.5 第 3/4/5 步）。
 *
 * 各模块（编辑器草稿、SSE 订阅、临时筛选器等）在挂载时注册清理回调，
 * 身份/租户/权限 epoch 变化时由 auth-store 统一触发，避免遗漏「已失去授权的数据仍在展示」。
 */

type Cleanup = () => void;

const cleanups = new Set<Cleanup>();

/** 注册清理回调；返回取消注册函数。 */
export function registerSessionCleanup(cleanup: Cleanup): () => void {
  cleanups.add(cleanup);
  return () => {
    cleanups.delete(cleanup);
  };
}

/** 执行全部清理（登出 / 切换租户 / 权限 epoch 变化 / 会话失效）。 */
export function clearSessionTempState(): void {
  for (const cleanup of [...cleanups]) {
    try {
      cleanup();
    } catch (error) {
      // 单个清理失败不得阻断其余清理（否则敏感数据残留）
      console.error('session cleanup failed', error);
    }
  }
  cleanups.clear();
}

/** 仅用于测试：读取当前登记的清理回调数量。 */
export function sessionCleanupCount(): number {
  return cleanups.size;
}