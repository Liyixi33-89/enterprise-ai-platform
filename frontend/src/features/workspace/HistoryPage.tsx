import { PlaceholderPage } from '@/components/common/PlaceholderPage';

/** 执行历史（ARCH-004 §5.3）；真实状态来自 Java 投影（随 F2.1/F3.1 落地）。 */
export function HistoryPage() {
  return (
    <PlaceholderPage
      title="执行历史"
      description="执行记录与状态以 Java 投影为准（Run 状态不含执行层 SUCCESS）；随 F2.1 接入 /api/v1 执行查询与 SSE。"
    />
  );
}