from __future__ import annotations

from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator

QuestionType = Literal["Nhiều lựa chọn", "Đúng sai", "Trả lời ngắn"]
DifficultyLevel = Literal["Nhận biết", "Thông hiểu", "Vận dụng", "Vận dụng cao"]


class VariablesDTO(BaseModel):
    model_config = ConfigDict(extra="forbid")

    math: dict[str, str] | None = None
    image: dict[str, str] | None = None


class ContentDTO(BaseModel):
    model_config = ConfigDict(extra="forbid")

    template: str | None = None
    variables: VariablesDTO | None = None


class QuestionDTO(BaseModel):
    model_config = ConfigDict(extra="forbid")

    id: str | None = None
    chapterId: str
    lessonId: str
    exerciseType: str
    difficultyLevel: str
    learningOutcomes: list[str] | None = None
    questionType: str
    question: ContentDTO | None = None
    options: list[ContentDTO] | None = None


class GenerateMissingQuestionRequestItem(BaseModel):
    model_config = ConfigDict(extra="forbid")

    numberOfQuestions: int = Field(ge=1, le=50)
    chapterId: str
    chapter: str
    lessonId: str
    lesson: str
    exerciseType: str
    questionType: QuestionType
    difficultyLevel: DifficultyLevel
    learningOutcome: str
    existingQuestions: list[QuestionDTO] = Field(default_factory=list)

    @field_validator(
        "chapterId",
        "chapter",
        "lessonId",
        "lesson",
        "exerciseType",
        "learningOutcome",
        mode="before",
    )
    @classmethod
    def validate_not_blank(cls, value: object) -> object:
        if isinstance(value, str) and not value.strip():
            raise ValueError("must not be blank")
        return value


class GenerateMissingQuestionRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    requests: list[GenerateMissingQuestionRequestItem] = Field(min_length=1)


class AIQuestionResponse(BaseModel):
    model_config = ConfigDict(extra="forbid")

    chapterId: str
    lessonId: str
    exerciseType: str
    difficultyLevel: str
    learningOutcome: str
    questionType: str
    question: ContentDTO
    options: list[ContentDTO]


class AggregatedUsageDTO(BaseModel):
    model_config = ConfigDict(extra="forbid")

    model: str | None = None
    promptTokens: int = 0
    completionTokens: int = 0
    totalTokens: int = 0
    cacheHitTokens: int = 0
    llmCalls: int = 0


class AIListQuestionsResponse(BaseModel):
    model_config = ConfigDict(extra="forbid")

    questions: list[AIQuestionResponse]
    usage: AggregatedUsageDTO | None = None
