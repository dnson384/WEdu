from __future__ import annotations

import json
from dataclasses import dataclass
from typing import Any, Protocol

from app.usecases.generation.dto.generate_missing_question import (
    AIQuestionResponse,
    GenerateMissingQuestionRequestItem,
)


class LLMProvider(Protocol):
    def generate_chunk(
        self,
        *,
        item: GenerateMissingQuestionRequestItem,
        slot_ids: list[str],
        forbidden_keys: list[dict[str, Any]],
        feedback: dict[str, list[str]],
        failure_reasons: dict[str, str],
        remaining_seconds: float,
    ) -> tuple[dict[str, AIQuestionResponse | None], LLMUsage]: ...

    def solve_candidates(
        self,
        *,
        candidates: dict[str, AIQuestionResponse],
        remaining_seconds: float,
    ) -> tuple[dict[str, tuple[bool, str]], LLMUsage]: ...


@dataclass
class LLMUsage:
    prompt_tokens: int = 0
    completion_tokens: int = 0
    total_tokens: int = 0
    cache_hit_tokens: int = 0
    model: str | None = None
    calls: int = 0

    def add(self, usage: dict[str, int] | None, model: str | None) -> None:
        self.calls += 1
        if model and not self.model:
            self.model = model
        if not usage:
            return
        prompt = max(0, int(usage.get("prompt_tokens", 0) or 0))
        completion = max(0, int(usage.get("completion_tokens", 0) or 0))
        self.prompt_tokens += prompt
        self.completion_tokens += completion
        total = usage.get("total_tokens")
        if total is None:
            total = prompt + completion
        self.total_tokens += max(0, int(total or 0))
        hit = usage.get("prompt_cache_hit_tokens")
        if hit is not None:
            self.cache_hit_tokens += max(0, int(hit or 0))

    def merge(self, other: LLMUsage) -> None:
        self.calls += other.calls
        self.prompt_tokens += other.prompt_tokens
        self.completion_tokens += other.completion_tokens
        self.total_tokens += other.total_tokens
        self.cache_hit_tokens += other.cache_hit_tokens
        if other.model and not self.model:
            self.model = other.model


def extract_json_object(text: str) -> dict[str, Any]:
    value = json.loads(text)
    if not isinstance(value, dict):
        raise ValueError("LLM response must be a JSON object")
    return value
