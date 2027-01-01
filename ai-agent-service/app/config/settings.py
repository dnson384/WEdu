import os
from dataclasses import dataclass
from pathlib import Path

from dotenv import load_dotenv

INTERNAL_API_KEY_ENV = "AI_AGENT_INTERNAL_API_KEY"
DEEPSEEK_API_KEY_ENV = "DEEPSEEK_API_KEY"
DEEPSEEK_BASE_URL_ENV = "DEEPSEEK_BASE_URL"
DEEPSEEK_MODEL_ENV = "DEEPSEEK_MODEL"
AI_AGENT_TIMEOUT_SECONDS_ENV = "AI_AGENT_TIMEOUT_SECONDS"
AI_AGENT_MAX_REGEN_ROUNDS_ENV = "AI_AGENT_MAX_REGEN_ROUNDS"
AI_AGENT_MAX_TOTAL_LLM_CALLS_ENV = "AI_AGENT_MAX_TOTAL_LLM_CALLS"
AI_AGENT_QUESTION_TIMEOUT_SECONDS_ENV = "AI_AGENT_QUESTION_TIMEOUT_SECONDS"
AI_AGENT_QUESTION_BATCH_TIMEOUT_SECONDS_ENV = "AI_AGENT_QUESTION_BATCH_TIMEOUT_SECONDS"
AI_AGENT_QUESTION_MIN_CALL_SECONDS_ENV = "AI_AGENT_QUESTION_MIN_CALL_SECONDS"
AI_AGENT_QUESTION_MAX_REGEN_ROUNDS_ENV = "AI_AGENT_QUESTION_MAX_REGEN_ROUNDS"
AI_AGENT_QUESTION_MAX_TOTAL_LLM_CALLS_ENV = "AI_AGENT_QUESTION_MAX_TOTAL_LLM_CALLS"
AI_AGENT_ANSWER_TIMEOUT_SECONDS_ENV = "AI_AGENT_ANSWER_TIMEOUT_SECONDS"
AI_AGENT_ANSWER_BATCH_TIMEOUT_SECONDS_ENV = "AI_AGENT_ANSWER_BATCH_TIMEOUT_SECONDS"
AI_AGENT_ANSWER_MIN_CALL_SECONDS_ENV = "AI_AGENT_ANSWER_MIN_CALL_SECONDS"
AI_AGENT_ANSWER_MAX_REGEN_ROUNDS_ENV = "AI_AGENT_ANSWER_MAX_REGEN_ROUNDS"
AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS_ENV = "AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS"


@dataclass(frozen=True)
class Settings:
    internal_api_key: str
    deepseek_api_key: str
    deepseek_base_url: str
    deepseek_model: str
    timeout_seconds: float
    max_regen_rounds: int
    max_total_llm_calls_per_batch: int
    question_timeout_seconds: float = 120.0
    question_batch_timeout_seconds: float = 285.0
    question_min_call_seconds: float = 45.0
    question_max_regen_rounds: int = 3
    question_max_total_llm_calls: int | None = None
    answer_timeout_seconds: float = 120.0
    answer_batch_timeout_seconds: float = 285.0
    answer_min_call_seconds: float = 45.0
    answer_max_total_llm_calls: int | None = None
    answer_max_regen_rounds: int = 3

    @classmethod
    def from_env(cls) -> "Settings":
        load_dotenv(Path(__file__).resolve().parents[2] / ".env", override=False)
        api_key = os.environ.get(INTERNAL_API_KEY_ENV, "").strip()
        if not api_key:
            raise RuntimeError(f"{INTERNAL_API_KEY_ENV} must be configured")
        deepseek_api_key = os.environ.get(DEEPSEEK_API_KEY_ENV, "").strip()
        if not deepseek_api_key:
            raise RuntimeError(f"{DEEPSEEK_API_KEY_ENV} must be configured")
        base_url = os.environ.get(DEEPSEEK_BASE_URL_ENV, "https://api.deepseek.com").strip()
        model = os.environ.get(DEEPSEEK_MODEL_ENV, "deepseek-chat").strip()
        timeout_seconds = float(os.environ.get(AI_AGENT_TIMEOUT_SECONDS_ENV, "30"))
        max_regen_rounds = int(os.environ.get(AI_AGENT_MAX_REGEN_ROUNDS_ENV, "2"))
        max_total_llm_calls = int(os.environ.get(AI_AGENT_MAX_TOTAL_LLM_CALLS_ENV, "30"))
        question_timeout_seconds = float(
            os.environ.get(AI_AGENT_QUESTION_TIMEOUT_SECONDS_ENV, "120")
        )
        question_batch_timeout_seconds = float(
            os.environ.get(AI_AGENT_QUESTION_BATCH_TIMEOUT_SECONDS_ENV, "285")
        )
        question_min_call_seconds = float(
            os.environ.get(AI_AGENT_QUESTION_MIN_CALL_SECONDS_ENV, "45")
        )
        question_max_regen_rounds = int(
            os.environ.get(AI_AGENT_QUESTION_MAX_REGEN_ROUNDS_ENV, "3")
        )
        question_max_total_llm_calls_env = os.environ.get(
            AI_AGENT_QUESTION_MAX_TOTAL_LLM_CALLS_ENV, ""
        ).strip()
        question_max_total_llm_calls = (
            int(question_max_total_llm_calls_env)
            if question_max_total_llm_calls_env
            else None
        )
        answer_timeout_seconds = float(
            os.environ.get(AI_AGENT_ANSWER_TIMEOUT_SECONDS_ENV, "120")
        )
        answer_batch_timeout_seconds = float(
            os.environ.get(AI_AGENT_ANSWER_BATCH_TIMEOUT_SECONDS_ENV, "285")
        )
        answer_min_call_seconds = float(
            os.environ.get(AI_AGENT_ANSWER_MIN_CALL_SECONDS_ENV, "45")
        )
        answer_max_regen_rounds = int(
            os.environ.get(AI_AGENT_ANSWER_MAX_REGEN_ROUNDS_ENV, "3")
        )
        answer_max_total_llm_calls_env = os.environ.get(
            AI_AGENT_ANSWER_MAX_TOTAL_LLM_CALLS_ENV, ""
        ).strip()
        answer_max_total_llm_calls = (
            int(answer_max_total_llm_calls_env) if answer_max_total_llm_calls_env else None
        )
        return cls(
            internal_api_key=api_key,
            deepseek_api_key=deepseek_api_key,
            deepseek_base_url=base_url,
            deepseek_model=model,
            timeout_seconds=timeout_seconds,
            max_regen_rounds=max_regen_rounds,
            max_total_llm_calls_per_batch=max_total_llm_calls,
            question_timeout_seconds=question_timeout_seconds,
            question_batch_timeout_seconds=question_batch_timeout_seconds,
            question_min_call_seconds=question_min_call_seconds,
            question_max_regen_rounds=question_max_regen_rounds,
            question_max_total_llm_calls=question_max_total_llm_calls,
            answer_timeout_seconds=answer_timeout_seconds,
            answer_batch_timeout_seconds=answer_batch_timeout_seconds,
            answer_min_call_seconds=answer_min_call_seconds,
            answer_max_total_llm_calls=answer_max_total_llm_calls,
            answer_max_regen_rounds=answer_max_regen_rounds,
        )
