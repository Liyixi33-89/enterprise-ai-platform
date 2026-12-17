// 故意违规反例 SV-005：不安全 HTML 渲染（AI-RULE-SEC-022）
export function BadHtml(props: { html: string }): JSX.Element {
  return <div dangerouslySetInnerHTML={{ __html: props.html }} />;
}