"""`.ai/scripts/` 共用工具：路径、遍历、结果收集。

退出码约定：0 = 无 FAIL；1 = 至少一条 FAIL。
设计约束：检查器必须支持 `--root <dir>`，以便违规反例在隔离目录中验证（`AI-GOV-001` §18）。
"""
from __future__ import annotations

import argparse
import ast
import io
import os
import re
from dataclasses import dataclass, field

SKIP_DIRS = {
    "node_modules", "__pycache__", ".venv", "venv", ".git",
    ".mypy_cache", ".ruff_cache", ".pytest_cache", ".session_tmps",
}
BINARY_EXT = {
    ".png", ".jpg", ".jpeg", ".gif", ".ico", ".pdf", ".zip", ".woff", ".woff2",
    ".ttf", ".eot", ".so", ".dll", ".exe", ".jar", ".class", ".pyc",
}


def parse_root(default: str | None = None) -> str:
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=default or os.getcwd(),
                    help="被检查的仓库根目录（默认当前目录）")
    args, _ = ap.parse_known_args()
    return os.path.abspath(args.root)


def rel(root: str, path: str) -> str:
    return os.path.relpath(path, root).replace("\\", "/")


def walk(root: str, subdirs: list[str], exts: set[str] | None = None) -> list[str]:
    out: list[str] = []
    for sub in subdirs:
        base = os.path.join(root, sub)
        if not os.path.isdir(base):
            continue
        for dirpath, dirnames, filenames in os.walk(base):
            dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
            for fn in sorted(filenames):
                if exts is not None and os.path.splitext(fn)[1].lower() not in exts:
                    continue
                out.append(os.path.join(dirpath, fn))
    return out


def read_text(path: str) -> str:
    try:
        return io.open(path, encoding="utf-8", errors="replace").read()
    except OSError:
        return ""


def strip_comments(text: str) -> str:
    """去掉行注释（# 与 //）与块注释（/* */），保留行号。"""
    text = re.sub(r"/\*.*?\*/", lambda m: "\n" * m.group(0).count("\n"), text, flags=re.S)
    lines = []
    for ln in text.splitlines():
        s = ln.lstrip()
        if s.startswith("#") or s.startswith("//") or s.startswith("--"):
            lines.append("")
            continue
        lines.append(ln)
    return "\n".join(lines)


@dataclass
class Result:
    name: str
    fails: list[str] = field(default_factory=list)
    warns: list[str] = field(default_factory=list)
    not_applicable: list[str] = field(default_factory=list)

    def fail(self, msg: str) -> None:
        self.fails.append(msg)

    def warn(self, msg: str) -> None:
        self.warns.append(msg)

    def skip(self, msg: str) -> None:
        self.not_applicable.append(msg)

    def report(self) -> int:
        for m in self.not_applicable:
            print(f"  [NOT_APPLICABLE] {m}")
        for m in self.warns:
            print(f"  [WARN] {m}")
        for m in self.fails:
            print(f"  [FAIL] {m}")
        if self.fails:
            print(f"=== {self.name}: FAIL ({len(self.fails)} 项) ===")
            return 1
        print(f"=== {self.name}: PASS ===")
        return 0


def parse_python_imports(path: str) -> set[str]:
    """返回文件顶层 import 的模块根名集合（无法解析则返回空集）。"""
    try:
        tree = ast.parse(read_text(path))
    except SyntaxError:
        return set()
    mods: set[str] = set()
    for node in ast.walk(tree):
        if isinstance(node, ast.Import):
            for a in node.names:
                mods.add(a.name.split(".")[0])
        elif isinstance(node, ast.ImportFrom) and node.module:
            mods.add(node.module.split(".")[0])
    return mods