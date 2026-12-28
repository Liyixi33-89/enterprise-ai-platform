"""Prompt 模板与版本管理。

约束：已发布版本不可改写；运行只引用具体 version，不引用“最新版”。
渲染时拒绝缺失变量，避免把未填充占位符发给模型。
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field
from enum import StrEnum

from ai_platform.core.errors import ConflictError, NotFoundError, ValidationError

_VAR_PATTERN = re.compile(r"\{\{\s*([a-zA-Z_][a-zA-Z0-9_]*)\s*\}\}")


class PromptStatus(StrEnum):
    DRAFT = "DRAFT"
    PUBLISHED = "PUBLISHED"
    ARCHIVED = "ARCHIVED"


@dataclass(frozen=True, slots=True)
class PromptVersion:
    prompt_id: str
    version: int
    template: str
    variables: tuple[str, ...]
    status: PromptStatus
    # 结构化模板（CHAT_MESSAGES_JSON）的变量 Schema JSON（M3.2）
    variables_json: str = "{}"
    template_format: str = "TEXT"


@dataclass(slots=True)
class PromptRecord:
    prompt_id: str
    name: str
    tenant_id: int
    versions: list[PromptVersion] = field(default_factory=list)

    @property
    def latest(self) -> PromptVersion:
        if not self.versions:
            raise NotFoundError("PROMPT_VERSION_NOT_FOUND", f"Prompt {self.prompt_id} 无版本")
        return self.versions[-1]


def extract_variables(template: str) -> tuple[str, ...]:
    return tuple(dict.fromkeys(_VAR_PATTERN.findall(template)))


def render(template: str, values: dict[str, str]) -> str:
    """严格替换：缺失或多余变量都报错，防止静默留下占位符。"""

    required = set(extract_variables(template))
    missing = required - values.keys()
    if missing:
        raise ValidationError("PROMPT_VARIABLE_MISSING", f"缺少变量：{sorted(missing)}")
    unexpected = values.keys() - required
    if unexpected:
        raise ValidationError("PROMPT_VARIABLE_UNKNOWN", f"未知变量：{sorted(unexpected)}")

    def _sub(match: re.Match[str]) -> str:
        return values[match.group(1)]

    return _VAR_PATTERN.sub(_sub, template)


class PromptRegistry:
    """内存实现，后续可替换为 SQLAlchemy 仓储而保持接口不变。"""

    def __init__(self) -> None:
        self._prompts: dict[tuple[int, str], PromptRecord] = {}

    # ---------------------------------------------------- 管理侧（M3.2：CHAT_MESSAGES_JSON）
    def create_structured(
        self, tenant_id: int, prompt_id: str, name: str, prompt_type: str = "SYSTEM"
    ) -> PromptRecord:
        """创建 Prompt（类型用于分类，不授予权限；PRD-03）。"""
        del prompt_type  # 类型分类不影响运行时行为（非授权依据）
        return self.create(tenant_id, prompt_id, name)

    def add_structured_version(
        self, tenant_id: int, prompt_id: str, template_json: str, variables_json: str = "{}"
    ) -> PromptVersion:
        """结构化模板版本（CHAT_MESSAGES_JSON）：模板与变量必须先经引擎校验。"""
        from ai_platform.modules.prompt.engine import parse_template

        parse_template(template_json)
        record = self.get(tenant_id, prompt_id)
        version = PromptVersion(
            prompt_id=prompt_id,
            version=len(record.versions) + 1,
            template=template_json,
            variables=(),
            status=PromptStatus.DRAFT,
            variables_json=variables_json or "{}",
            template_format="CHAT_MESSAGES_JSON",
        )
        record.versions.append(version)
        return version

    def render_structured(
        self,
        tenant_id: int,
        prompt_id: str,
        version: int,
        values: dict[str, object],
        *,
        token_budget: int | None = None,
    ) -> object:
        """按指定版本做 CHAT_MESSAGES_JSON 渲染（变量校验 + Token 预算）。"""
        from ai_platform.modules.prompt.engine import PromptEngine

        record = self.get(tenant_id, prompt_id)
        target = self._find(record, version)
        template_json = target.template
        try:
            import json as _json

            parsed = _json.loads(template_json)
        except Exception:
            parsed = None
        if not isinstance(parsed, dict):
            raise ValidationError(
                "PROMPT_TEMPLATE_INVALID", "该版本不是 CHAT_MESSAGES_JSON 结构化模板"
            )
        return PromptEngine().render(
            template_json, target.variables_json, dict(values), token_budget=token_budget
        )

    def create(self, tenant_id: int, prompt_id: str, name: str) -> PromptRecord:
        key = (tenant_id, prompt_id)
        if key in self._prompts:
            raise ConflictError("PROMPT_EXISTS", f"Prompt {prompt_id} 已存在")
        record = PromptRecord(prompt_id=prompt_id, name=name, tenant_id=tenant_id)
        self._prompts[key] = record
        return record

    def get(self, tenant_id: int, prompt_id: str) -> PromptRecord:
        record = self._prompts.get((tenant_id, prompt_id))
        if record is None:
            raise NotFoundError("PROMPT_NOT_FOUND", f"Prompt {prompt_id} 不存在")
        return record

    def add_version(self, tenant_id: int, prompt_id: str, template: str) -> PromptVersion:
        record = self.get(tenant_id, prompt_id)
        if record.versions and record.versions[-1].template == template:
            raise ConflictError("PROMPT_UNCHANGED", "模板内容与最新版本相同")
        version = PromptVersion(
            prompt_id=prompt_id,
            version=len(record.versions) + 1,
            template=template,
            variables=extract_variables(template),
            status=PromptStatus.DRAFT,
        )
        record.versions.append(version)
        return version

    def publish(self, tenant_id: int, prompt_id: str, version: int) -> PromptVersion:
        record = self.get(tenant_id, prompt_id)
        target = self._find(record, version)
        if target.status is PromptStatus.PUBLISHED:
            raise ConflictError("PROMPT_ALREADY_PUBLISHED", "该版本已发布")
        published = PromptVersion(
            prompt_id=target.prompt_id,
            version=target.version,
            template=target.template,
            variables=target.variables,
            status=PromptStatus.PUBLISHED,
        )
        index = record.versions.index(target)
        record.versions[index] = published
        return published

    def render_version(
        self, tenant_id: int, prompt_id: str, version: int, values: dict[str, str]
    ) -> str:
        record = self.get(tenant_id, prompt_id)
        target = self._find(record, version)
        return render(target.template, values)

    @staticmethod
    def _find(record: PromptRecord, version: int) -> PromptVersion:
        for item in record.versions:
            if item.version == version:
                return item
        raise NotFoundError("PROMPT_VERSION_NOT_FOUND", f"版本 {version} 不存在")