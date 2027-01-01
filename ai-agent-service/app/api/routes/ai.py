from fastapi import APIRouter, Depends

from app.api.dependencies.auth import require_internal_api_key
from app.api.schemas.generate_answers import (
    GenerateAnswersRequest,
    GenerateAnswersResponse,
)
from app.api.schemas.generate_missing_question import (
    AIListQuestionsResponse,
    GenerateMissingQuestionRequest,
)
from app.config.settings import Settings
from app.usecases.answer.generate_answers import GenerateAnswersUsecase
from app.usecases.answer.services.provider import AnswerDeepSeekProvider, AnswerLLMProvider
from app.usecases.generation.generate_missing_question import (
    GenerateMissingQuestionUsecase,
)
from app.usecases.generation.services.llm import LLMProvider
from app.usecases.generation.services.policy import AgentPolicy
from app.usecases.generation.services.provider import DeepSeekProvider


def get_generate_missing_question_usecase() -> GenerateMissingQuestionUsecase:
    raise RuntimeError("Usecase dependency must be overridden")


def create_ai_router(
    settings: Settings,
    provider: LLMProvider | None = None,
    answer_provider: AnswerLLMProvider | None = None,
) -> APIRouter:
    router = APIRouter(
        prefix="/ai",
        tags=["ai"],
        dependencies=[Depends(require_internal_api_key(settings.internal_api_key))],
    )

    resolved_provider = provider or DeepSeekProvider(
        base_url=settings.deepseek_base_url,
        api_key=settings.deepseek_api_key,
        model=settings.deepseek_model,
        timeout_seconds=settings.question_timeout_seconds,
    )
    resolved_answer_provider = answer_provider or AnswerDeepSeekProvider(
        base_url=settings.deepseek_base_url,
        api_key=settings.deepseek_api_key,
        model=settings.deepseek_model,
        timeout_seconds=settings.answer_timeout_seconds,
        transport=getattr(resolved_provider, "transport", None),
        wall_timeout_seconds=settings.answer_batch_timeout_seconds,
    )
    policy = AgentPolicy()
    usecase = GenerateMissingQuestionUsecase(
        provider=resolved_provider,
        policy=policy,
        max_regen_rounds=settings.question_max_regen_rounds,
        max_total_llm_calls=settings.question_max_total_llm_calls,
        wall_timeout_seconds=settings.question_batch_timeout_seconds,
        min_call_seconds=settings.question_min_call_seconds,
    )
    answer_usecase = GenerateAnswersUsecase(
        provider=resolved_answer_provider,
        max_regen_rounds=settings.answer_max_regen_rounds,
        max_total_llm_calls=settings.answer_max_total_llm_calls,
        wall_timeout_seconds=settings.answer_batch_timeout_seconds,
        min_call_seconds=settings.answer_min_call_seconds,
    )

    @router.post(
        "/generate-missing-question",
        response_model=AIListQuestionsResponse,
        response_model_exclude_none=True,
    )
    def generate_missing_question(
        payload: GenerateMissingQuestionRequest,
    ) -> AIListQuestionsResponse:
        return usecase.execute(payload)

    @router.post(
        "/generate-answers",
        response_model=GenerateAnswersResponse,
        response_model_exclude_none=True,
    )
    def generate_answers(payload: GenerateAnswersRequest) -> GenerateAnswersResponse:
        return answer_usecase.execute(payload)

    return router
