"""安全静态检查（Security Static Checks / Secret Scanner）。

覆盖规则（`.ai/rules/07-security.md` / `04-frontend.md`）：
  AI-RULE-SEC-004  不得使用裸 Header（X-User-Id / X-Tenant-Id / X-Role …）作为授权依据
  AI-RULE-SEC-005  Delegation 令牌必须验证签名（禁止 verify_signature=False 解码）
  AI-RULE-SEC-018  Secret 不得进入代码/配置字面量（sk-… / AKIA… / PRIVATE KEY / 硬编码 api_key）
  AI-RULE-SEC-022  Markdown/HTML 必须安全渲染（禁止 dangerouslySetInnerHTML / 原始 innerHTML）
  AI-RULE-FE-006   不得将 Token、Key 或敏感参数放入 URL

用法：
    python .ai/scripts/verify_security.py [--root <dir>]

退出码：0 无 FAIL；1 有 FAIL。
⚠️ 本检查器是静态文本/AST 扫描（Secret Scanner 侧），不等于运行期安全测试（负向安全集成测试仍 MANUAL）。
"""
from __future__ import annotations

import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from _common import Result, parse_root, read_text, rel, strip_comments, walk  # noqa: E402

NAME = "verify_security"

PY_SUBS = ["python-ai/src", "python-ai/apps"]
FE_SUBS = ["frontend/src"]
PY_EXTS = {".py"}
FE_EXTS = {".ts", ".tsx", ".js", ".jsx"}

# SEC-018：真实密钥形态的字面量
SECRET_LITERAL = re.compile(
    r"(sk-[A-Za-z0-9]{16,}|AKIA[0-9A-Z]{16}|-----BEGIN (RSA |EC )?PRIVATE KEY-----)")
HARDCODED_CRED = re.compile(
    r"""(?:api[_-]?key|secret|password|bearer)\s*[:=]\s*["'][A-Za-z0-9_\-]{16,}["']""",
    re.I)
# SEC-004：裸信任头
BARE_TRUST_HEADER = re.compile(r"""["']X-(?:User-Id|Tenant-Id|User|Tenant|Role|Roles)["']""")
# SEC-005：不验签的 JWT 解码
JWT_NO_VERIFY = re.compile(r"""verify_signature["']?\s*[:=]\s*False|verify\s*=\s*False""")
# SEC-022：不安全渲染
DANGEROUS_HTML = re.compile(r"dangerouslySetInnerHTML|\.innerHTML\s*=\s*(?!['\"]\s*['\"])")
# FE-006：Token/Key 放入 URL
SECRET_IN_URL = re.compile(
    r"""[?&](?:token|access_token|api_key|apikey|key|password|secret)=|"""
    r"""["'`][^"'`]*[?&](?:token|api_key|secret)=["'`]""", re.I)


def _scan(root: str, res: Result, subs: list[str], exts: set[str],
          pattern: re.Pattern, tag: str, label: str) -> None:
    files = walk(root, subs, exts)
    if not files:
        return
    hits = 0
    for f in files:
        body = strip_comments(read_text(f))
        for i, ln in enumerate(body.splitlines(), 1):
            if pattern.search(ln):
                res.fail(f"[{tag}] {label}: {rel(root, f)}:{i} -> {ln.strip()[:80]}")
                hits += 1
    if hits == 0:
        print(f"  [OK] {tag}: {label} — 无命中")


def check_secrets(root: str, res: Result) -> None:
    _scan(root, res, PY_SUBS + FE_SUBS, PY_EXTS | FE_EXTS, SECRET_LITERAL, "SEC-018", "代码含密钥形态字面量")
    _scan(root, res, PY_SUBS + FE_SUBS, PY_EXTS | FE_EXTS, HARDCODED_CRED, "SEC-018", "硬编码凭据字面量")


def check_bare_trust_headers(root: str, res: Result) -> None:
    _scan(root, res, PY_SUBS, PY_EXTS, BARE_TRUST_HEADER, "SEC-004", "使用裸信任头作为授权依据")


def check_jwt_verify(root: str, res: Result) -> None:
    _scan(root, res, PY_SUBS, PY_EXTS, JWT_NO_VERIFY, "SEC-005", "JWT 解码未验签")


def check_unsafe_html(root: str, res: Result) -> None:
    _scan(root, res, FE_SUBS, FE_EXTS, DANGEROUS_HTML, "SEC-022", "不安全 HTML 渲染")


def check_secret_in_url(root: str, res: Result) -> None:
    _scan(root, res, PY_SUBS + FE_SUBS, PY_EXTS | FE_EXTS, SECRET_IN_URL, "FE-006", "Token/Key 放入 URL")


def main() -> int:
    root = parse_root()
    res = Result(NAME)
    check_secrets(root, res)
    check_bare_trust_headers(root, res)
    check_jwt_verify(root, res)
    check_unsafe_html(root, res)
    check_secret_in_url(root, res)
    if not res.fails and not res.warns and not res.not_applicable:
        print("  [OK] 安全静态检查：0 违规")
    return res.report()


if __name__ == "__main__":
    sys.exit(main())