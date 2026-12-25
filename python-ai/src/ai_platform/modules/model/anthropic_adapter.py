"""Anthropic-compatible Provider Adapter（infrastructure 层；CONTRACT-013 §4/§6）。

协议映射（`/messages`）：
- 请求：`{model, max_tokens, system?, messages[{role,content}], tools?}`
- 认证：`x-api-key: <api_key>` + `anthropic-version: 2023-06-01`
- 响应：`content[]` 中 `text` 块 → 文本；`tool_use` 块 → 归一化为
  `{"tool": name, "arguments": {...}}`（与 AgentRuntime 约定一致）
- usage：`usage.input_tokens` / `usage.output_tokens`

⚠️ system 角色消息在 Anthropic 协议中是顶层 `system` 字段（不能放在 messages 中）。
⚠️ 不引入 anthropic SDK；Provider 原始错误正文不得透传。
"""

from __future__ import annotations

import json
from typing import Any

import httpx

from ai_platform.core.errors import UpstreamError
from ai_platform.modules.model.adapters import ProviderCredentials
from ai_platform.modules.model.gateway import ChatRequest, ChatResponse, ModelSpec, Usage

ANTHROPIC_VERSION = "2023-06-01"


class AnthropicAdapter:
    """Anthropic 协议 Adapter（实现 modules.model.adapters.ProviderAdapter）。"""

    def __init__(self, *, transport: httpx.AsyncBaseTransport | None = None) -> None:
        self._transport = transport

    async def chat(
        self, spec: ModelSpec, request: ChatRequest, credentials: ProviderCredentials
    ) -> ChatResponse:
        url = credentials.base_url.rstrip("/") + "/messages"
        system_parts = [m.content for m in request.messages if m.role == "system"]
        conversation = [
            {"role": "user" if m.role in ("user", "tool") else "assistant",
             "content": m.content}
            for m in request.messages
            if m.role != "system"
        ]
        body: dict[str, Any] = {
            "model": spec.model,
            "max_tokens": request.max_tokens,
            "messages": conversation,
        }
        if system_parts:
            body["system"] = "\n".join(system_parts)
        if request.tools:
            body["tools"] = [
                {
                    "name": t.get("name", ""),
                    "description": t.get("description", ""),
                    "input_schema": t.get("input_schema", {"type": "object"}),
                }
                for t in request.tools
            ]
        headers = {
            "x-api-key": credentials.api_key,
            "anthropic-version": ANTHROPIC_VERSION,
            "content-type": "application/json",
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

        if response.status_code == 429 or response.status_code in (401, 403):
            raise UpstreamError("UPSTREAM_UNAVAILABLE", "Provider 限流或认证失败", status_code=503)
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
    blocks = data.get("content") or []
    texts: list[str] = []
    tool_payload: dict[str, Any] | None = None
    for block in blocks:
        if not isinstance(block, dict):
            continue
        if block.get("type") == "text":
            texts.append(str(block.get("text") or ""))
        elif block.get("type") == "tool_use" and tool_payload is None:
            tool_payload = {
                "tool": str(block.get("name") or ""),
                "arguments": block.get("input") if isinstance(block.get("input"), dict) else {},
            }
    content = (
        json.dumps(tool_payload, ensure_ascii=False) if tool_payload is not None
        else "".join(texts)
    )
    usage_obj = data.get("usage") or {}
    usage = Usage(
        input_tokens=_int(usage_obj.get("input_tokens")),
        output_tokens=_int(usage_obj.get("output_tokens")),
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


__all__ = ["AnthropicAdapter"]