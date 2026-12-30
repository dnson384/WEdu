from __future__ import annotations

from typing import Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator

from app.usecases.generation.dto.generate_missing_question import AggregatedUsageDTO

QuestionType = Literal["Nhiều lựa chọn", "Đúng sai", "Trả lời ngắn"]
DATA_URL_PREFIXES = (
    "data:image/jpeg;base64,",
    "data:image/png;base64,",
    "data:image/webp;base64,",
    "data:image/gif;base64,",
)
MAX_IMAGES_PER_QUESTION = 12
MAX_ENCODED_IMAGE_SIZE = 24 * 1024 * 1024


class VariablesDTO(BaseModel):
    model_config = ConfigDict(extra="forbid")

    math: dict[str, str] | None = None
    image: dict[str, str] | None = None


class ContentDTO(BaseModel):
    model_config = ConfigDict(extra="forbid")

    template: str | None = None
    variables: VariablesDTO | None = None


class GenerateAnswerRequestItem(BaseModel):
    model_config = ConfigDict(extra="forbid")

    id: str
    type: QuestionType
    version: str | None = None
    question: ContentDTO
    options: list[ContentDTO] = Field(default_factory=list)
    imageDataUrls: dict[str, str] = Field(default_factory=dict)

    @field_validator("id", mode="before")
    @classmethod
    def validate_id_not_blank(cls, value: object) -> object:
        if isinstance(value, str) and not value.strip():
            raise ValueError("id must not be blank")
        return value

    @field_validator("imageDataUrls")
    @classmethod
    def validate_image_data_urls(cls, value: dict[str, str]) -> dict[str, str]:
        if len(value) > MAX_IMAGES_PER_QUESTION:
            raise ValueError("too many images")
        total_size = 0
        for key, url in value.items():
            if not key.strip() or not any(url.startswith(prefix) for prefix in DATA_URL_PREFIXES):
                raise ValueError("invalid image data url")
            total_size += len(url)
        if total_size > MAX_ENCODED_IMAGE_SIZE:
            raise ValueError("image data too large")
        return value


class AIAnswerDTO(BaseModel):
    model_config = ConfigDict(extra="forbid")

    choice: int | None = None
    statements: list[bool | None] | None = None
    accepted: list[str] | None = None
    numericValue: float | None = None
    tolerance: float | None = None
    unit: str | None = None
    explanation: str | None = None
    content: ContentDTO | None = None


class AIAnswerItemDTO(BaseModel):
    model_config = ConfigDict(extra="forbid")

    id: str
    answer: AIAnswerDTO


class GenerateAnswersRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    requests: list[GenerateAnswerRequestItem] = Field(min_length=1)


class AnswerMissingDTO(BaseModel):
    model_config = ConfigDict(extra="forbid")

    id: str
    reason: str


class GenerateAnswersResponse(BaseModel):
    model_config = ConfigDict(extra="forbid")

    answers: list[AIAnswerItemDTO]
    missing: list[AnswerMissingDTO] = Field(default_factory=list)
    usage: AggregatedUsageDTO | None = None
