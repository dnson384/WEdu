from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any

from app.usecases.generation.dto.generate_missing_question import (
    AIQuestionResponse,
    GenerateMissingQuestionRequestItem,
)
from app.usecases.generation.services.normalization import canonical_question_key


@dataclass
class RequestState:
    item: GenerateMissingQuestionRequestItem
    forbidden_keys: set[tuple[Any, ...]] = field(default_factory=set)
    accepted: list[AIQuestionResponse] = field(default_factory=list)

    @property
    def missing_count(self) -> int:
        return max(0, self.item.numberOfQuestions - len(self.accepted))

    def add_existing(self) -> None:
        for existing in self.item.existingQuestions:
            key = canonical_question_key(existing.question, existing.options)
            self.forbidden_keys.add(key)

    def can_accept(self, candidate: AIQuestionResponse) -> bool:
        return canonical_question_key(candidate.question, candidate.options) not in self.forbidden_keys

    def accept(self, candidate: AIQuestionResponse) -> None:
        key = canonical_question_key(candidate.question, candidate.options)
        self.forbidden_keys.add(key)
        self.accepted.append(candidate)
