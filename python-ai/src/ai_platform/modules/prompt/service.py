"""Prompt 渲染与模型测试服务（CONTRACT-013 / DB-004 §12；M3.2）。

- `render`：按指定版本内容做 CHAT_MESSAGES_JSON 渲染（变量 Schema 校验 + Token 预算）；
- `render_and_test`：渲染后做一次真实模型调用（prompt:test 的模型测试；可选）；
- 变量值不写日志；响应不含密钥。

⚠️ 只依赖 core 与 modules（分层契约）。
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any

from ai_platform.core.errors import PlatformError, ValidationError
from ai_platform.modules.model.gateway import (
    ChatMessage,
    ChatRequest,
    ChatResponse,
    ModelGateway,
    ModelKind,
)
from ai_platform.modules.prompt.engine import PromptEngine, RenderResult, definition_hash


@dataclass(frozen=True, slots=True)
class PromptTestOutcome:
    render: RenderResult
    reply: str | None = None
    model: str | None = None
    input_tokens: int = 0
    output_tokens: int = 0
    error_code: str | None = None

    def to_dict(self) -> dict[str, Any]:
        data = self.render.to_dict()
        data.update({
            "reply": self.reply,
            "model": self.model,
            "inputTokens": self.input_tokens,
            "outputTokens": self.output_tokens,
            "errorCode": self.error_code,
        })
        return data


class PromptRenderService:
    """渲染入口（Java 通过内部 API 调用；不接受自报 baseUrl/Key）。"""

    def __init__(self, gateway: ModelGateway | None = None,
                 engine: PromptEngine | None = None) -> None:
        self._gateway = gateway
        self._engine = engine or PromptEngine()

    def render(
        self,
        *,
        template_format: str,
        template: str,
        variables: str,
        values: dict[str, Any],
        token_budget: int | None = None,
        expected_definition_hash: str | None = None,
    ) -> RenderResult:
        if template_format != "CHAT_MESSAGES_JSON":
            raise ValidationError(
                "PROMPT_TEMPLATE_INVALID", f"不支持的模板格式：{template_format}"
            )
        if expected_definition_hash:
            actual = definition_hash(template_format, template, variables or "{}")
            if actual != expected_definition_hash:
                raise PlatformError(
                    "COMMON_VERSION_MISMATCH", "Prompt 定义 Hash 与声明不一致", status_code=412
                )
        return self._engine.render(
            template, variables or "{}", values, token_budget=token_budget
        )

    async def render_and_test(
        self,
        *,
        tenant_id: int,
        template_format: str,
        template: str,
        variables: str,
        values: dict[str, Any],
        model_version_id: int | None = None,
        token_budget: int | None = None,
    ) -> PromptTestOutcome:
        result = self.render(
            template_format=template_format, template=template,
            variables=variables, values=values, token_budget=token_budget,
        )
        if model_version_id is None:
            return PromptTestOutcome(render=result)
        if self._gateway is None:
            return PromptTestOutcome(render=result, error_code="MODEL_NOT_CONFIGURED")
        spec = next(
            (s for s in self._gateway.list_models(ModelKind.CHAT)
             if s.model_version_id == model_version_id),
            None,
        )
        if spec is None:
            return PromptTestOutcome(render=result, error_code="MODEL_VERSION_NOT_FOUND")
        request = ChatRequest(
            messages=[ChatMessage(role=m["role"], content=m["content"]) for m in result.messages],
            model=spec.model,
            max_tokens=64,
        )
        try:
            response: ChatResponse = await self._gateway.chat(tenant_id, request)
        except PlatformError as exc:
            return PromptTestOutcome(render=result, error_code=str(exc.detail.code))
        return PromptTestOutcome(
            render=result,
            reply=response.content,
            model=response.model,
            input_tokens=response.usage.input_tokens,
            output_tokens=response.usage.output_tokens,
        )


__all__ = ["PromptRenderService", "PromptTestOutcome"]