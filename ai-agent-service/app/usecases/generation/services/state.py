from __future__ import annotations

from dataclasses import dataclass, field

from app.usecases.generation.dto.generate_missing_question import (
    AIQuestionResponse,
    GenerateMissingQuestionRequestItem,
)
from app.usecases.generation.services.llm import LLMUsage


@dataclass(frozen=True)
class QuestionChunk:
    item: GenerateMissingQuestionRequestItem
    slot_ids: tuple[str, ...]


@dataclass
class ChunkResult:
    usage: LLMUsage = field(default_factory=LLMUsage)
    accepted: dict[str, AIQuestionResponse] = field(default_factory=dict)
    feedback: dict[str, list[str]] = field(default_factory=dict)
    failure_reasons: dict[str, str] = field(default_factory=dict)
