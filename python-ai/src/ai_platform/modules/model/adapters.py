"""Provider Adapter 端口别名（CONTRACT-013 §4；M3.1）。

`ProviderCredentials` 与 `ChatAdapter` 定义在 `gateway.py`（避免循环依赖），
本模块只做别名导出与「不支持能力」异常定义，供协议适配器实现引用。
⚠️ 不 import 任何 Provider SDK（PY-004/PY-005）；业务模块只依赖 ModelGateway。
"""

from __future__ import annotations

from ai_platform.modules.model.gateway import (
    ChatAdapter,
    ProviderCredentials,
)


class AdapterUnsupportedError(Exception):
    """适配器不支持该能力（CONTRACT-013 §4.2：明确返回 UNSUPPORTED_CAPABILITY，不静默替换）。"""


__all__ = [
    "AdapterUnsupportedError",
    "ChatAdapter",
    "ProviderCredentials",
]