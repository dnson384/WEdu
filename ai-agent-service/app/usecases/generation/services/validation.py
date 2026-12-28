from __future__ import annotations

from dataclasses import dataclass
from typing import Any

from app.usecases.generation.dto.generate_missing_question import (
    AIQuestionResponse,
    GenerateMissingQuestionRequestItem,
)
from app.usecases.generation.services.normalization import (
    canonical_question_key,
    content_placeholder_errors,
    extract_placeholders,
)


@dataclass(frozen=True)
class ValidationFailure:
    reason: str


def validate_candidate(
    item: GenerateMissingQuestionRequestItem,
    candidate: AIQuestionResponse,
    *,
    forbidden_keys: set[tuple[Any, ...]],
    accepted_keys: set[tuple[Any, ...]],
) -> list[ValidationFailure]:
    failures: list[ValidationFailure] = []

    if candidate.chapterId != item.chapterId:
        failures.append(ValidationFailure("chapterId mismatch"))
    if candidate.lessonId != item.lessonId:
        failures.append(ValidationFailure("lessonId mismatch"))
    if candidate.exerciseType != item.exerciseType:
        failures.append(ValidationFailure("exerciseType mismatch"))
    if candidate.difficultyLevel != item.difficultyLevel:
        failures.append(ValidationFailure("difficultyLevel mismatch"))
    if candidate.learningOutcome != item.learningOutcome:
        failures.append(ValidationFailure("learningOutcome mismatch"))
    if candidate.questionType != item.questionType:
        failures.append(ValidationFailure("questionType mismatch"))

    failures.extend(
        ValidationFailure(err)
        for err in content_placeholder_errors(candidate.question, label="question")
    )
    options = candidate.options or []
    if item.questionType == "Nhiều lựa chọn":
        if len(options) != 4:
            failures.append(ValidationFailure("multiple choice must have exactly 4 options"))
    elif item.questionType == "Đúng sai":
        if len(options) != 4:
            failures.append(ValidationFailure("true/false must have exactly 4 statements"))
    elif item.questionType == "Trả lời ngắn":
        if len(options) != 0:
            failures.append(ValidationFailure("short answer must have empty options"))

    for index, option in enumerate(options):
        failures.extend(
            ValidationFailure(err)
            for err in content_placeholder_errors(option, label=f"option[{index}]")
        )

    if not (candidate.question.template or "").strip():
        failures.append(ValidationFailure("question template must not be blank"))

    key = canonical_question_key(candidate.question, options)
    if key in forbidden_keys:
        failures.append(ValidationFailure("duplicate of existing question (template+variables)"))
    if key in accepted_keys:
        failures.append(ValidationFailure("duplicate of newly generated question (template+variables)"))

    return failures


def question_signature(candidate: AIQuestionResponse) -> tuple[Any, ...]:
    return canonical_question_key(candidate.question, candidate.options)
