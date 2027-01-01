from __future__ import annotations

from dataclasses import dataclass


@dataclass(frozen=True)
class AgentPolicy:
    max_questions_per_batch: int = 50

    def validate_batch_size(self, total_questions: int) -> None:
        if total_questions <= 0:
            raise ValueError("batch must contain at least one question")
        if total_questions > self.max_questions_per_batch:
            raise ValueError("batch exceeds max question limit")
