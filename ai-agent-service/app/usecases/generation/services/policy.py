from __future__ import annotations

from dataclasses import dataclass


@dataclass(frozen=True)
class AgentPolicy:
    max_regen_rounds: int = 2
    max_total_llm_calls_per_batch: int = 30
    max_questions_per_batch: int = 50
    request_timeout_seconds: float = 30.0

    def validate_batch_size(self, total_questions: int) -> None:
        if total_questions <= 0:
            raise ValueError("batch must contain at least one question")
        if total_questions > self.max_questions_per_batch:
            raise ValueError("batch exceeds max question limit")

    def assert_llm_budget(self, calls_used: int) -> None:
        if calls_used > self.max_total_llm_calls_per_batch:
            raise RuntimeError("LLM call budget exceeded")
