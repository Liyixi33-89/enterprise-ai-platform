"""OpenAI-compatible Provider Adapter（infrastructure 层；CONTRACT-013 §4/§6）。

协议映射（`/chat/completions`）：
- 请求：`{model, messages[{role,content}], temperature, max_tokens, tools?}`
- 认证：`Authorization: Bearer <api_key>`
- 响应：`choices[0].message.content` / `usage.prompt_tokens` / `usage.completion_tokens`
- tool calls：`choices[0].message.tool_calls[].function.{name,arguments}` → 归一化为
  `{"tool": name, "arguments": {...}}`（与 AgentRuntime 的约定一致）

⚠️ 不引入 openai SDK（PY-004/PY-005）；只用 httpx 直接调用 HTTP 协议。
⚠️ Provider 原始异常/响应正文不得透传（脱敏为 UpstreamError）。
"""

from __future__ import annotations

import json
from typing import Any

import httpx

from ai_platform.core.errors import UpstreamError
from ai_platform.modules.model.adapters import ProviderCredentials
from ai_platform.modules.model.gateway import ChatRequest, ChatResponse, ModelSpec, Usage


class OpenAiCompatibleAdapter:
    """OpenAI 兼容协议 Adapter（实现 modules.model.adapters.ProviderAdapter）。"""

    def __init__(self, *, transport: httpx.AsyncBaseTransport | None = None) -> None:
        self._transport = transport

    async def chat(
        self, spec: ModelSpec, request: ChatRequest, credentials: ProviderCredentials
    ) -> ChatResponse:
        url = credentials.base_url.rstrip("/") + "/chat/completions"
        body: dict[str, Any] = {
            "model": spec.model,
            "messages": [{"role": m.role, "content": m.content} for m in request.messages],
            "temperature": request.temperature,
            "max_tokens": request.max_tokens,
        }
        if request.tools:
            body["tools"] = [
                {
                    "type": "function",
                    "function": {
                        "name": t.get("name", ""),
                        "description": t.get("description", ""),
                        "parameters": t.get("input_schema", {"type": "object"}),
                    },
                }
                for t in request.tools
            ]
        headers = {
            "Authorization": f"Bearer {credentials.api_key}",
            "Content-Type": "application/json",
        }
        try:
            async with httpx.AsyncClient(
                timeout=credentials.timeout_seconds, transport=self._transport
            ) as client:
                response = await client.post(url, json=body, headers=headers)
        except httpx.TimeoutException as exc:
            raise UpstreamError("UPSTREAM_TIMEOUT", "Provider 调用超时", status_code=504) from exc
        except httpx.HTTPError as exc:
            raise UpstreamError(
                "UPSTREAM_UNAVAILABLE", "Provider 不可达", status_code=503
            ) from exc

        if response.status_code == 429:
            raise UpstreamError("UPSTREAM_UNAVAILABLE", "Provider 限流", status_code=503)
        if response.status_code in (401, 403):
            raise UpstreamError("UPSTREAM_UNAVAILABLE", "Provider 认证失败", status_code=503)
        if response.status_code >= 500:
            raise UpstreamError("UPSTREAM_UNAVAILABLE", "Provider 服务异常", status_code=503)
        if response.status_code != 200:
            raise UpstreamError("UPSTREAM_UNAVAILABLE", "Provider 响应异常", status_code=502)

        try:
            data = response.json()
        except ValueError as exc:
            raise UpstreamError(
                "UPSTREAM_UNAVAILABLE", "Provider 响应格式非法", status_code=502
            ) from exc
        return _parse_response(data, spec)


def _parse_response(data: dict[str, Any], spec: ModelSpec) -> ChatResponse:
    try:
        choice = (data.get("choices") or [{}])[0]
        message = choice.get("message") or {}
    except (IndexError, AttributeError) as exc:
        raise UpstreamError(
            "UPSTREAM_UNAVAILABLE", "Provider 响应格式非法", status_code=502
        ) from exc

    content = message.get("content") or ""
    tool_calls = message.get("tool_calls") or []
    if tool_calls:
        first = tool_calls[0].get("function") or {}
        name = str(first.get("name") or "")
        raw_args = first.get("arguments") or "{}"
        try:
            args = json.loads(raw_args) if isinstance(raw_args, str) else raw_args
        except json.JSONDecodeError:
            args = {}
        if not isinstance(args, dict):
            args = {}
        content = json.dumps({"tool": name, "arguments": args}, ensure_ascii=False)

    usage_obj = data.get("usage") or {}
    usage = Usage(
        input_tokens=_int(usage_obj.get("prompt_tokens")),
        output_tokens=_int(usage_obj.get("completion_tokens")),
    )
    return ChatResponse(
        content=content,
        model=str(data.get("model") or spec.model),
        usage=usage,
        latency_ms=0,
    )


def _int(value: Any) -> int:
    if isinstance(value, int) and value >= 0:
        return value
    return 0


__all__ = ["OpenAiCompatibleAdapter"]