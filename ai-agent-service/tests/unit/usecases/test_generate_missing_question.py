from fastapi import HTTPException

from app.usecases.generation.dto.generate_missing_question import (
    AIListQuestionsResponse,
    ContentDTO,
    GenerateMissingQuestionRequest,
    GenerateMissingQuestionRequestItem,
    QuestionDTO,
    VariablesDTO,
)
from app.usecases.generation.generate_missing_question import GenerateMissingQuestionUsecase
from app.usecases.generation.services.policy import AgentPolicy


class StubProvider:
    def __init__(self, generated_batches, solvable=True):
        self.generated_batches = list(generated_batches)
        self.solvable = solvable
        self.generate_calls = 0
        self.solve_calls = 0

    def generate_questions(self, *, item, count, forbidden_keys, feedback):
        self.generate_calls += 1
        batch = self.generated_batches.pop(0) if self.generated_batches else []
        return batch[:count], {"prompt_tokens": 10, "completion_tokens": 5, "total_tokens": 15}, "deepseek-chat"

    def solve_question(self, *, candidate):
        self.solve_calls += 1
        return self.solvable, "ok", {"prompt_tokens": 2, "completion_tokens": 1, "total_tokens": 3}, "deepseek-chat"


def make_item(n=1):
    return GenerateMissingQuestionRequestItem(
        numberOfQuestions=n,
        chapterId="chapter-1",
        chapter="Chương 1",
        lessonId="lesson-1",
        lesson="Bài 1",
        exerciseType="Bài tập",
        questionType="Nhiều lựa chọn",
        difficultyLevel="Nhận biết",
        learningOutcome="outcome-1",
        existingQuestions=[],
    )


def make_q(item, suffix="1", template=None):
    template = template or f"Câu {suffix} <math_0>"
    return type("R", (), {})  # placeholder


def make_response(item, suffix="1", template=None):
    from app.usecases.generation.dto.generate_missing_question import AIQuestionResponse

    template = template or f"Câu {suffix} <math_0>"
    options = [
        ContentDTO(template=f"PA {suffix}-{i} <math_0>", variables=VariablesDTO(math={"math_0": str(i)}, image={}))
        for i in range(4)
    ]
    return AIQuestionResponse(
        chapterId=item.chapterId,
        lessonId=item.lessonId,
        exerciseType=item.exerciseType,
        difficultyLevel=item.difficultyLevel,
        learningOutcome=item.learningOutcome,
        questionType=item.questionType,
        question=ContentDTO(template=template, variables=VariablesDTO(math={"math_0": "x"}, image={})),
        options=options,
    )


def test_execute_returns_questions_and_aggregated_usage() -> None:
    item = make_item(1)
    provider = StubProvider([[make_response(item, "1")]], solvable=True)
    usecase = GenerateMissingQuestionUsecase(provider=provider, policy=AgentPolicy(max_regen_rounds=2, max_total_llm_calls_per_batch=30))

    result = usecase.execute(GenerateMissingQuestionRequest(requests=[item]))

    assert isinstance(result, AIListQuestionsResponse)
    assert len(result.questions) == 1
    assert result.usage is not None
    assert result.usage.llmCalls == 2
    assert result.usage.totalTokens == 18


def test_execute_rejects_duplicate_template_and_variables_then_regenerates() -> None:
    item = make_item(1)
    dup = make_response(item, "dup", template="Trùng <math_0>")
    ok = make_response(item, "ok", template="Khác <math_0>")
    provider = StubProvider([[dup], [ok]], solvable=True)
    usecase = GenerateMissingQuestionUsecase(provider=provider, policy=AgentPolicy(max_regen_rounds=2, max_total_llm_calls_per_batch=30))
    # seed existing duplicate by same template+variables
    item.existingQuestions = [
        QuestionDTO(
            id="q1",
            chapterId=item.chapterId,
            lessonId=item.lessonId,
            exerciseType=item.exerciseType,
            difficultyLevel=item.difficultyLevel,
            learningOutcomes=[item.learningOutcome],
            questionType=item.questionType,
            question=ContentDTO(template="Trùng <math_0>", variables=VariablesDTO(math={"math_0": "x"}, image={})),
            options=dup.options,
        )
    ]

    result = usecase.execute(GenerateMissingQuestionRequest(requests=[item]))

    assert len(result.questions) == 1
    assert result.questions[0].question.template == "Khác <math_0>"
    assert provider.generate_calls == 2


def test_execute_fails_fast_when_unsolvable_after_max_rounds() -> None:
    item = make_item(1)
    bad = make_response(item, "bad")
    provider = StubProvider([[bad], [bad], [bad]], solvable=False)
    usecase = GenerateMissingQuestionUsecase(provider=provider, policy=AgentPolicy(max_regen_rounds=2, max_total_llm_calls_per_batch=30))

    try:
        usecase.execute(GenerateMissingQuestionRequest(requests=[item]))
        assert False, "expected HTTPException"
    except HTTPException as exc:
        assert exc.status_code == 502
