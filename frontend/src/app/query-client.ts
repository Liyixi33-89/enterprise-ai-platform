/**
 * TanStack Query 客户端与身份隔离（ARCH-004 §8.4 / §6.5）。
 *
 * 约束：
 * - Query Key 必须含 tenant/sessionGeneration 维度（见 `src/api/query-keys.ts`）。
 * - 身份变化（登出/租户切换/权限 epoch 变化/会话失效）必须清理全部缓存，
 *   仅靠 key 隔离不够（ARCH-004 §8.4 明确要求）。
 */
import { QueryClient } from '@tanstack/react-query';

export const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 30_000,
      retry: 1,
      // 草稿态数据不被后台 refetch 覆盖：调用方对编辑类查询设 staleTime: Infinity / enabled: false
      refetchOnWindowFocus: false,
    },
    mutations: { retry: 0 },
  },
});

/** 清理全部服务端缓存（身份变化时调用；返回清理的 key 数量便于测试断言）。 */
export function clearServerCache(): number {
  const cache = queryClient.getQueryCache();
  const count = cache.getAll().length;
  queryClient.clear();
  return count;
}