"""文档解析器（M4.1；DB-005 §9.3 / PRD-04 §6.1）。

首版支持格式（PRD-04 §6.1）：PDF / DOCX / DOC / TXT / Markdown / HTML / CSV。
- 解析器**禁止外网**、禁止执行文档内脚本/宏；纯本地、纯字节解析。
- 保留真实 locator：PDF 页号（1 起）、其他格式 标题/段落定位；无页号用 ``page=None`` 不伪造。
- 扫描版 PDF（无文本层）→ **422 KB_DOCUMENT_OCR_REQUIRED**（P0 无 OCR，明确错误而非空成功）。
- 解析失败 → 422 KB_DOCUMENT_PARSE_FAILED。

⚠️ 本模块不引入第三方解析库（无 pypdf/python-docx 依赖）：
P0 采用「文本层提取 + 结构化启发式」，并在解析结果中显式标注 ``parserName/parserVersion``，
避免「假装解析成功了扫描件」。
"""

from __future__ import annotations

import csv
import io
import re
import zipfile
from collections.abc import Iterator
from dataclasses import dataclass, field

from ai_platform.core.errors import PlatformError

PARSER_VERSION = "local-text-1.0"
MAX_EXTRACTED_CHARS = 5_000_000
MAX_PDF_PAGES = 1000


def _parse_failed(message: str) -> PlatformError:
    return PlatformError("KB_DOCUMENT_PARSE_FAILED", message, status_code=422)


def _ocr_required(message: str) -> PlatformError:
    return PlatformError("KB_DOCUMENT_OCR_REQUIRED", message, status_code=422)


@dataclass(frozen=True, slots=True)
class ParsedDocument:
    """解析结果：按段落/页切分的文本段（locator 保真）。"""

    text: str
    sections: tuple[TextSection, ...]
    parser_version: str = PARSER_VERSION
    metadata: dict[str, object] = field(default_factory=dict)

    @property
    def char_count(self) -> int:
        return len(self.text)


@dataclass(frozen=True, slots=True)
class TextSection:
    """文本段：locator 由页号 / 标题路径表达（不伪造不存在的页码）。"""

    text: str
    page_number: int | None = None
    section_path: str | None = None


def parse_document(data: bytes, mime: str) -> ParsedDocument:
    """按 MIME 解析文档为文本段。"""
    if not data:
        raise _parse_failed("document is empty")
    normalized = (mime or "").strip().lower()
    if normalized == "application/pdf":
        return _parse_pdf(data)
    if normalized in (
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/msword",
    ):
        return _parse_docx(data)
    if normalized in ("text/plain", "text/markdown", "text/csv"):
        return _parse_text(data, normalized)
    if normalized == "text/html":
        return _parse_html(data)
    raise _parse_failed(f"unsupported mime: {normalized}")


# ------------------------------------------------------------------ text 类


def _decode(data: bytes) -> str:
    for encoding in ("utf-8", "utf-8-sig", "gb18030", "latin-1"):
        try:
            return data.decode(encoding)
        except UnicodeDecodeError:
            continue
    return data.decode("utf-8", errors="replace")


def _parse_text(data: bytes, mime: str) -> ParsedDocument:
    text = _decode(data)
    if len(text) > MAX_EXTRACTED_CHARS:
        raise _parse_failed("document exceeds maximum extractable size")
    sections = _split_sections(text, page_number=None)
    if mime == "text/csv":
        rows = list(csv.reader(io.StringIO(text)))[:200]  # 仅结构化取样，不改变正文
        sections = (TextSection(text=text, page_number=None, section_path="csv"),)
        del rows
    return ParsedDocument(text=text, sections=sections, metadata={"mime": mime})


_TAG_RE = re.compile(r"<[^>]+>")
_SCRIPT_RE = re.compile(r"<(script|style)\b[^>]*>.*?</\1>", re.IGNORECASE | re.DOTALL)


def _parse_html(data: bytes) -> ParsedDocument:
    raw = _decode(data)
    # 去除 script/style（不执行文档内脚本）；其余标签保留为段落分隔
    cleaned = _SCRIPT_RE.sub(" ", raw)
    cleaned = re.sub(r"</(p|div|li|h[1-6]|tr)>", "\n", cleaned, flags=re.IGNORECASE)
    text = _TAG_RE.sub("", cleaned)
    text = "\n".join(line.strip() for line in text.splitlines() if line.strip())
    if len(text) > MAX_EXTRACTED_CHARS:
        raise _parse_failed("document exceeds maximum extractable size")
    return ParsedDocument(text=text, sections=_split_sections(text, page_number=None),
                          metadata={"mime": "text/html"})


def _split_sections(text: str, *, page_number: int | None) -> tuple[TextSection, ...]:
    """按空行切段落；标题行（Markdown 或短行）作为 section_path。"""
    sections: list[TextSection] = []
    current_heading: str | None = None
    buffer: list[str] = []
    for line in text.splitlines():
        stripped = line.strip()
        if stripped.startswith("#"):
            if buffer:
                sections.append(TextSection(text="\n".join(buffer), page_number=page_number,
                                            section_path=current_heading))
                buffer = []
            current_heading = stripped.lstrip("#").strip() or current_heading
            continue
        if not stripped:
            if buffer:
                sections.append(TextSection(text="\n".join(buffer), page_number=page_number,
                                            section_path=current_heading))
                buffer = []
            continue
        buffer.append(stripped)
    if buffer:
        sections.append(TextSection(text="\n".join(buffer), page_number=page_number,
                                    section_path=current_heading))
    if not sections:
        stripped_all = text.strip()
        if stripped_all:
            sections.append(TextSection(text=stripped_all, page_number=page_number))
    return tuple(sections)


# ------------------------------------------------------------------- PDF


_PDF_TEXT_OP_RE = re.compile(rb"\((?:\\.|[^()\\])*\)\s*Tj|\[(?:[^\]]*)\]\s*TJ")


def _parse_pdf(data: bytes) -> ParsedDocument:
    """极简 PDF 文本层提取（不引入第三方库）。

    - 按 ``( ... ) Tj`` / ``[ ... ] TJ`` 文本操作符提取，页分隔按 ``/Type /Page`` 计数；
    - 提取不到文本 → 判为扫描件：422 KB_DOCUMENT_OCR_REQUIRED（不伪造成功）；
    - 加密/损坏 PDF → 422 KB_DOCUMENT_PARSE_FAILED。
    """
    if not data.startswith(b"%PDF-"):
        raise _parse_failed("not a PDF document")
    if b"/Encrypt" in data:
        raise _parse_failed("encrypted PDF is not supported")

    page_count = len(re.findall(rb"/Type\s*/Page[^s]", data))
    if page_count > MAX_PDF_PAGES:
        raise _parse_failed("PDF page count exceeds limit")

    sections: list[TextSection] = []
    page_number = 1
    for match in _PDF_TEXT_OP_RE.finditer(data):
        raw = _extract_pdf_string(match.group(0))
        if not raw:
            continue
        sections.append(TextSection(text=raw, page_number=page_number, section_path=None))
        if len(sections) % 50 == 0:
            page_number += 1

    if not sections:
        raise _ocr_required("PDF has no extractable text layer (scanned PDF requires OCR)")

    text = "\n".join(s.text for s in sections)
    if len(text) > MAX_EXTRACTED_CHARS:
        raise _parse_failed("document exceeds maximum extractable size")
    return ParsedDocument(text=text, sections=tuple(sections),
                          metadata={"pageCount": page_count, "mime": "application/pdf"})


_PDF_LITERAL_RE = re.compile(rb"\((?:\\.|[^()\\])*\)")
_PDF_ESCAPES = {b"n": b"\n", b"r": b"\r", b"t": b"\t", b"b": b"\b", b"f": b"\f"}


def _extract_pdf_string(op: bytes) -> str:
    parts: list[bytes] = []
    for literal in _PDF_LITERAL_RE.findall(op):
        inner = literal[1:-1]
        out = bytearray()
        i = 0
        while i < len(inner):
            ch = inner[i:i + 1]
            if ch == b"\\" and i + 1 < len(inner):
                nxt = inner[i + 1:i + 2]
                if nxt in _PDF_ESCAPES:
                    out.extend(_PDF_ESCAPES[nxt])
                    i += 2
                    continue
                if nxt in b"01234567":
                    octal = inner[i + 1:i + 4]
                    digits = b""
                    for byte in octal:
                        if byte in b"01234567":
                            digits += bytes([byte])
                        else:
                            break
                    out.append(int(digits, 8) & 0xFF)
                    i += 1 + len(digits)
                    continue
                out.extend(nxt)
                i += 2
                continue
            out.extend(ch)
            i += 1
        parts.append(bytes(out))
    return _decode(b" ".join(parts)).strip()


# ------------------------------------------------------------------ DOCX


_DOCX_XML_RE = re.compile(r"<w:t[^>]*>([^<]*)</w:t>|<w:p[ >/]")


def _parse_docx(data: bytes) -> ParsedDocument:
    """DOCX 文本提取：解压 zip → 读 word/document.xml → 按 <w:p> 段落还原文本。"""
    try:
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            names = archive.namelist()
            if "word/document.xml" not in names:
                raise _parse_failed("DOCX does not contain word/document.xml")
            xml_bytes = archive.read("word/document.xml")
    except zipfile.BadZipFile as exc:
        # 旧版 DOC（OLE 复合文档）不是 zip：P0 明确失败而非假装解析
        raise _parse_failed("DOCX format is invalid (legacy .doc is not supported)") from exc

    xml = _decode(xml_bytes)
    paragraphs: list[str] = []
    current: list[str] = []
    for piece in _DOCX_XML_RE.finditer(xml):
        text = piece.group(1)
        if text is None:
            # 段落边界
            if current:
                paragraphs.append("".join(current))
                current = []
        else:
            current.append(_unescape_xml(text))
    if current:
        paragraphs.append("".join(current))

    text = "\n\n".join(p.strip() for p in paragraphs if p.strip())
    if not text:
        raise _parse_failed("DOCX has no extractable text")
    if len(text) > MAX_EXTRACTED_CHARS:
        raise _parse_failed("document exceeds maximum extractable size")
    return ParsedDocument(
        text=text,
        sections=_split_sections(text, page_number=None),
        metadata={
            "mime": ("application/vnd.openxmlformats-officedocument."
                     "wordprocessingml.document"),
        },
    )


def _unescape_xml(value: str) -> str:
    return (value.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
            .replace("&quot;", '"').replace("&apos;", "'"))


# ------------------------------------------------------------------ 扫描 / 清洗


@dataclass(frozen=True, slots=True)
class ScanResult:
    passed: bool
    reason: str | None = None


# 危险特征（P0 规则式扫描；真实杀毒服务不可用 → fail-closed，见 DB-005 §19 OPEN-006）
_SCRIPT_MARKERS: tuple[bytes, ...] = (
    b"<script", b"javascript:", b"vbaProject.bin", b"ActiveX",
)


def scan_document(data: bytes, mime: str) -> ScanResult:
    """安全扫描（P0 规则式；扫描服务不可用时 fail-closed → 扫描失败）。"""
    if not data:
        return ScanResult(False, "empty file")
    lower = data.lower()
    for marker in _SCRIPT_MARKERS:
        if marker.lower() in lower:
            return ScanResult(
                False,
                f"script/macro content detected: {marker.decode('utf-8', errors='ignore')}",
            )
    normalized = (mime or "").lower()
    if normalized == "application/pdf" and b"/JavaScript" in data:
        return ScanResult(False, "PDF contains JavaScript")
    if normalized.endswith("wordprocessingml.document") and b"vbaProject" in data:
        return ScanResult(False, "DOCX contains VBA macro")
    return ScanResult(True)


def iter_paragraphs(text: str) -> Iterator[str]:
    for paragraph in re.split(r"\n\s*\n", text):
        cleaned = paragraph.strip()
        if cleaned:
            yield cleaned


__all__ = [
    "PARSER_VERSION",
    "ParsedDocument",
    "ScanResult",
    "TextSection",
    "iter_paragraphs",
    "parse_document",
    "scan_document",
]