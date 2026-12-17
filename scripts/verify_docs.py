"""Validate design links, examples, ER names and module dependencies offline."""

import argparse
import json
import re
import sys
import unittest
from pathlib import Path
from urllib.parse import unquote

ROOT = Path(__file__).resolve().parents[1]


def has_cycle(edges):
    graph = {}
    for source, target in edges:
        graph.setdefault(source, []).append(target)
        graph.setdefault(target, [])
    active, done = set(), set()

    def visit(node):
        if node in active:
            return True
        if node in done:
            return False
        active.add(node)
        if any(visit(target) for target in graph[node]):
            return True
        active.remove(node)
        done.add(node)
        return False

    return any(visit(node) for node in graph)


def workflow_errors(value):
    errors = []
    nodes = value.get("nodes", [])
    edges = value.get("edges", [])
    ids = [node.get("id") for node in nodes]
    if len(set(ids)) != len(ids) or not all(ids):
        errors.append("node IDs are missing or duplicated")
    allowed = {"START", "END", "LLM", "RAG", "TOOL", "CONDITION"}
    if any(node.get("type") not in allowed for node in nodes):
        errors.append("unknown P0 node type")
    starts = [node["id"] for node in nodes if node.get("type") == "START"]
    if len(starts) != 1 or not any(n.get("type") == "END" for n in nodes):
        errors.append("exactly one START and at least one END required")
    pairs = [(edge.get("source"), edge.get("target")) for edge in edges]
    if any(source not in ids or target not in ids for source, target in pairs):
        errors.append("edge references missing node")
        return errors
    edge_ids = [edge.get("id") for edge in edges]
    if len(set(edge_ids)) != len(edge_ids) or not all(edge_ids):
        errors.append("edge IDs are missing or duplicated")
    if has_cycle(pairs):
        errors.append("workflow cycle")
    if len(starts) == 1:
        reached, pending = set(), [starts[0]]
        while pending:
            node = pending.pop()
            if node not in reached:
                reached.add(node)
                pending.extend(t for s, t in pairs if s == node)
        if reached != set(ids):
            errors.append("unreachable nodes")
        if any(target == starts[0] for _, target in pairs):
            errors.append("START has incoming edge")
    for node in nodes:
        outgoing = [edge for edge in edges if edge["source"] == node["id"]]
        if node.get("type") == "END":
            if outgoing:
                errors.append("END has outgoing edge")
        elif node.get("type") == "CONDITION":
            config = node.get("config", {})
            branches = [case.get("id") for case in config.get("cases", [])]
            branches.append(config.get("defaultBranchId"))
            actual = [edge.get("branchId") for edge in outgoing]
            if (not all(branches) or len(set(branches)) != len(branches)
                    or len(actual) != len(branches) or set(actual) != set(branches)):
                errors.append("condition branches/default do not match edges")
        elif len(outgoing) != 1:
            errors.append("ordinary node must have one outgoing edge")
    return errors


def task_reference_errors(texts):
    definitions = []
    for text in texts:
        definitions.extend(re.findall(
            r"\| ([MF]\d+\.\d+) (?:TODO|DOING|REVIEW|DONE|BLOCKED) \|", text))
    errors = []
    if len(definitions) != len(set(definitions)):
        errors.append("Duplicate task definitions")
    cards = set(definitions)
    for text in texts:
        for task in set(re.findall(r"\b[MF]\d+\.\d+\b", text)) - cards:
            errors.append(f"Undefined task reference: {task}")
    return sorted(set(errors))


DOC_DIRS = ("docs", "backend", "frontend", "deploy", "scripts", ".ai")
SKIP_DIRS = {"node_modules", "target", "dist", "coverage", "playwright-report",
             "test-results", ".session_tmps", ".git"}


def markdown_files(root):
    """只在受控目录内寻找文档，避免扫描 node_modules/target 中的第三方 README。

    ⚠️ 排除 `.ai/fixtures/`：那是**故意违规的反例样本**（由 `.ai/fixtures/run_fixtures.py`
    隔离校验），不是项目文档；其中的 CONTRACT-001 等样本会与真实文档同名覆盖。
    """
    seen = []
    for name in DOC_DIRS:
        base = root / name
        if not base.is_dir():
            continue
        for path in sorted(base.rglob("*.md")):
            parts = path.relative_to(root).parts
            if any(part in SKIP_DIRS for part in parts):
                continue
            if any(parts[i] == ".ai" and i + 1 < len(parts) and parts[i + 1] == "fixtures"
                   for i in range(len(parts) - 1)):
                continue
            seen.append(path)
    for path in sorted(root.glob("*.md")):
        seen.append(path)
    return seen


def verify(root):
    errors, texts = [], {}
    files = markdown_files(root)
    if not files:
        return ["No Markdown documents found"], 0
    for path in files:
        text = path.read_text(encoding="utf-8-sig")
        texts[path.name] = text
        label = str(path.relative_to(root))
        if sum(line.startswith("```") for line in text.splitlines()) % 2:
            errors.append(f"{label}: unclosed code fence")
        for target in re.findall(r"(?<!!)\[[^\]]+\]\(([^)]+)\)", text):
            if re.match(r"[a-zA-Z]+://", target) or target.startswith("#"):
                continue
            resolved = (path.parent / unquote(target.split("#", 1)[0])).resolve()
            if not resolved.is_relative_to(root.resolve()) or not resolved.exists():
                errors.append(f"{label}: invalid local link {target}")
        for block in re.findall(r"```json\s*\n(.*?)\n```", text, re.S):
            try:
                value = json.loads(block)
            except json.JSONDecodeError as exc:
                errors.append(f"{label}: invalid JSON: {exc}")
                continue
            if isinstance(value, dict) and "nodes" in value and "edges" in value:
                errors.extend(f"{label}: {err}" for err in workflow_errors(value))
    dictionary = texts.get("数据字典.md", "")
    tables = set(re.findall(r"^\| ([a-z][a-z0-9_]+) \|", dictionary, re.M))
    er_names = set(re.findall(r"^\s+([a-z][a-z0-9_]+)\s+[o|}]+--[o|{]+\s+", texts.get("ER图.md", ""), re.M))
    er_names.update(re.findall(r"--[o|{]+\s+([a-z][a-z0-9_]+)\s*:", texts.get("ER图.md", "")))
    for name in sorted(er_names - tables):
        errors.append(f"ER references undefined table: {name}")
    for name in sorted(tables - er_names):
        errors.append(f"Dictionary table missing from ER: {name}")
    references = set(re.findall(r"\bref ([a-z][a-z0-9_]+)", dictionary))
    for name in sorted(references - tables):
        errors.append(f"Undefined FK reference: {name}")
    dependencies = re.findall(r"^\s+(\w+) --> (\w+)\s*$", texts.get("模块划分.md", ""), re.M)
    if not dependencies or has_cycle(dependencies):
        errors.append("Module dependency graph missing or cyclic")
    errors.extend(task_reference_errors(texts.values()))
    return sorted(set(errors)), len(files)


class VerifierTests(unittest.TestCase):
    def test_frontend_task_reference_rejected(self):
        self.assertEqual(["Undefined task reference: F9.9"],
                         task_reference_errors(["Use F9.9 after M0.1", "| M0.1 TODO | task | "]))

    def test_task_states_accepted(self):
        self.assertEqual([], task_reference_errors([
            "| F0.1 DONE | task |", "| M0.1 BLOCKED | task |", "Use F0.1 and M0.1"]))

    def test_duplicate_tasks_rejected(self):
        self.assertIn("Duplicate task definitions", task_reference_errors([
            "| F0.1 TODO | task |", "| F0.1 DONE | task | "]))

    def test_dependency_cycle_rejected(self):
        self.assertTrue(has_cycle([("agent", "workflow"), ("workflow", "agent")]))
        self.assertFalse(has_cycle([("agent", "tool"), ("tool", "identity")]))

    def test_missing_end_rejected(self):
        value = {"nodes": [{"id": "s", "type": "START"}], "edges": []}
        self.assertTrue(workflow_errors(value))

    def test_unknown_edge_rejected(self):
        value = {"nodes": [{"id": "s", "type": "START"}],
                 "edges": [{"id": "e", "source": "s", "target": "missing"}]}
        self.assertIn("edge references missing node", workflow_errors(value))

    def test_minimal_workflow_accepted(self):
        value = {"nodes": [{"id": "s", "type": "START"}, {"id": "e", "type": "END"}],
                 "edges": [{"id": "edge", "source": "s", "target": "e"}]}
        self.assertEqual([], workflow_errors(value))

    def test_bad_condition_rejected(self):
        value = {"nodes": [{"id": "s", "type": "START"},
                            {"id": "c", "type": "CONDITION", "config": {}},
                            {"id": "e", "type": "END"}],
                 "edges": [{"id": "a", "source": "s", "target": "c"},
                           {"id": "b", "source": "c", "target": "e"}]}
        self.assertIn("condition branches/default do not match edges", workflow_errors(value))


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        suite = unittest.defaultTestLoader.loadTestsFromTestCase(VerifierTests)
        result = unittest.TextTestRunner(verbosity=2).run(suite)
        if not result.wasSuccessful():
            return 1
    errors, count = verify(ROOT)
    for error in errors:
        print(f"FAIL: {error}")
    print(f"{'FAIL' if errors else 'PASS'}: {count} Markdown files; links, JSON, ER, dependencies, task IDs")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
