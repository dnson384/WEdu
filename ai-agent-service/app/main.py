from fastapi import FastAPI

from app.api.routes.ai import create_ai_router
from app.config.settings import Settings
from app.usecases.answer.services.provider import AnswerLLMProvider
from app.usecases.generation.services.llm import LLMProvider


def create_app(
    settings: Settings | None = None,
    provider: LLMProvider | None = None,
    answer_provider: AnswerLLMProvider | None = None,
) -> FastAPI:
    resolved_settings = settings if settings is not None else Settings.from_env()
    application = FastAPI(title="WEdu AI Agent Service")
    application.include_router(
        create_ai_router(resolved_settings, provider=provider, answer_provider=answer_provider)
    )

    @application.get("/health", tags=["health"])
    def health() -> dict[str, str]:
        return {"status": "ok"}

    return application


app = create_app()
