from __future__ import annotations

import re
import unicodedata
from typing import Any

from app.usecases.generation.dto.generate_missing_question import ContentDTO, VariablesDTO

_PLACEHOLDER_RE = re.compile(r"<(math|img)_(\d+)>")


def normalize_template(template: str | None) -> str:
    if template is None:
        return ""
    normalized = unicodedata.normalize("NFC", template).strip().lower()
    return re.sub(r"\s+", " ", normalized)


def _normalize_text_map(values: dict[str, str] | None) -> list[tuple[str, str]]:
    if not values:
        return []
    normalized: list[tuple[str, str]] = []
    for key, value in values.items():
        normalized_key = unicodedata.normalize("NFC", str(key)).strip()
        normalized_value = normalize_template(str(value))
        normalized.append((normalized_key, normalized_value))
    return sorted(normalized)


def normalize_variables(variables: VariablesDTO | None) -> dict[str, list[tuple[str, str]]]:
    if variables is None:
        return {"math": [], "image": []}
    return {
        "math": _normalize_text_map(variables.math),
        "image": _normalize_text_map(variables.image),
    }


def canonical_content_key(content: ContentDTO | None) -> tuple[Any, ...]:
    if content is None:
        return ("<none>",)
    template = normalize_template(content.template)
    variables = normalize_variables(content.variables)
    return (template, tuple(variables["math"]), tuple(variables["image"]))


def canonical_question_key(question_template: ContentDTO | None, options: list[ContentDTO] | None) -> tuple[Any, ...]:
    option_keys = tuple(canonical_content_key(option) for option in (options or []))
    return (canonical_content_key(question_template), option_keys)


def extract_placeholders(template: str | None) -> set[str]:
    if not template:
        return set()
    return {f"<{kind}_{index}>" for kind, index in _PLACEHOLDER_RE.findall(template)}


def content_placeholder_errors(content: ContentDTO | None, *, label: str) -> list[str]:
    if content is None:
        return [f"{label}: missing content"]
    template = content.template or ""
    placeholders = extract_placeholders(template)
    variables = content.variables or VariablesDTO()
    math_vars = set((variables.math or {}).keys())
    image_vars = set((variables.image or {}).keys())
    math_placeholder_names = {p[1:-1] for p in placeholders if p.startswith("<math_")}
    image_placeholder_names = {p[1:-1] for p in placeholders if p.startswith("<img_")}
    errors: list[str] = []
    if math_placeholder_names != math_vars:
        errors.append(f"{label}: math placeholders and variables mismatch")
    if image_placeholder_names != image_vars:
        errors.append(f"{label}: image placeholders and variables mismatch")

    declared = math_placeholder_names | image_placeholder_names
    placeholder_names = {p[1:-1] for p in placeholders}
    unknown = placeholder_names - declared
    if unknown:
        errors.append(f"{label}: unknown placeholders")
    return errors
