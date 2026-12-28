from __future__ import annotations

import re
from typing import Any

from app.usecases.answer.dto.generate_answers import AIAnswerDTO, ContentDTO, GenerateAnswerRequestItem

REFERENCE = re.compile(r"<(math|img)_[0-9]+>")
MALFORMED_REFERENCE = re.compile(r"<(?:math|img)_\.?[^>]*>")
STORED_KEY = re.compile(r"media/[^/\\]+(?:/[^/\\]+)*")


def references(template: str, kind: str) -> set[str]:
    return {
        match.group(0)[1:-1]
        for match in REFERENCE.finditer(template)
        if match.group(1) == kind
    }


def variables(content: ContentDTO | None) -> tuple[dict[str, str], dict[str, str]]:
    if content is None or content.variables is None:
        return {}, {}
    math = content.variables.math or {}
    image = content.variables.image or {}
    return math, image


def is_stored_key(value: str) -> bool:
    if not isinstance(value, str) or "://" in value or "\\" in value:
        return False
    if any(
        segment in ("", ".", "..")
        for segment in value.split("/")
    ):
        return False
    return bool(STORED_KEY.fullmatch(value))


def validate_content(content: ContentDTO | None) -> str | None:
    if content is None or content.template is None or not content.template.strip():
        return "content.template is required"
    if len(content.template) > 50000:
        return "content.template is too long"
    cleaned = REFERENCE.sub("", content.template)
    if "<math_" in cleaned or "<img_" in cleaned:
        return "content has malformed placeholder"
    math, image = variables(content)
    if set(math.keys()) != references(content.template, "math"):
        return "content variables.math does not match placeholders"
    if set(image.keys()) != references(content.template, "img"):
        return "content variables.image does not match placeholders"
    for latex in math.values():
        if not isinstance(latex, str) or not latex.strip() or len(latex) > 10000:
            return "content variables.math contains invalid formula"
    for key in image.values():
        if not is_stored_key(key):
            return "content variables.image contains invalid S3 key"
    return None


def allowed_images(item: GenerateAnswerRequestItem) -> set[str]:
    keys: set[str] = set()
    for content in [item.question, *item.options]:
        keys.update(variables(content)[1].values())
    return keys


def validate_answer(item: GenerateAnswerRequestItem, answer: AIAnswerDTO) -> str | None:
    if answer.content is None:
        return "answer.content is required"
    content_error = validate_content(answer.content)
    if content_error:
        return content_error
    option_count = len(item.options)
    if item.type == "Nhiều lựa chọn":
        if (
            answer.choice is None
            or answer.choice < 0
            or answer.choice >= option_count
            or answer.statements is not None
            or answer.numericValue is not None
        ):
            return "answer does not match multiple choice question"
    elif item.type == "Đúng sai":
        if (
            answer.statements is None
            or len(answer.statements) != option_count
            or any(value is None for value in answer.statements)
            or answer.choice is not None
            or answer.numericValue is not None
        ):
            return "answer does not match true/false question"
    elif item.type == "Trả lời ngắn":
        if answer.choice is not None or answer.statements is not None:
            return "answer does not match short answer question"
        if answer.numericValue is None and (
            not answer.accepted
            or any(value is None or not value.strip() for value in answer.accepted)
        ):
            return "short answer needs numericValue or accepted strings"
        if answer.numericValue is not None and (
            answer.tolerance is None or answer.tolerance < 0
        ):
            return "numeric short answer needs non-negative tolerance"
    else:
        return "unsupported question type"
    _, answer_images = variables(answer.content)
    if not allowed_images(item).issuperset(set(answer_images.values())):
        return "answer references image outside question snapshot"
    return None


def validate_request_item(item: GenerateAnswerRequestItem) -> str | None:
    if item.question.template is None or not item.question.template.strip():
        return "question.template is required"
    if item.type == "Trả lời ngắn":
        if item.options:
            return "short answer question must not have options"
    elif len(item.options) != 4:
        return "multiple choice / true-false question must have 4 options"
    for content in item.options:
        if content.template is None or not content.template.strip():
            return "option.template is required"
    snapshot_keys = allowed_images(item)
    for key in item.imageDataUrls:
        if not is_stored_key(key) or key not in snapshot_keys:
            return "imageDataUrls contains key outside question snapshot"
    return None


def parse_answer_candidate(item: GenerateAnswerRequestItem, raw: dict[str, Any]) -> tuple[AIAnswerDTO | None, str | None]:
    if raw.get("unanswerable") is True:
        return None, "AI không đủ dữ kiện để giải; cần moderator nhập đáp án"
    try:
        candidate = AIAnswerDTO.model_validate(raw.get("answer"))
    except Exception:
        return None, "Đáp án AI không đúng cấu trúc; cần kiểm tra"
    error = validate_answer(item, candidate)
    if error:
        return None, error
    return candidate, None
