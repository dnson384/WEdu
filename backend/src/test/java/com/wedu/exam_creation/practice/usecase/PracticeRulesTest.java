package com.wedu.exam_creation.practice.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import com.wedu.exam_creation.common.dto.question.response.VariablesDTO;
import com.wedu.exam_creation.common.exception.BadRequestException;
import com.wedu.exam_creation.practice.PracticeFixtures;
import com.wedu.exam_creation.practice.domain.ExamAttemptEntity;
import com.wedu.exam_creation.practice.domain.PracticeModels.Answer;
import com.wedu.exam_creation.practice.domain.PracticeModels.Question;
import com.wedu.exam_creation.practice.domain.PracticeModels.Response;
import com.wedu.exam_creation.practice.domain.PracticeModels.Result;
import com.wedu.exam_creation.practice.domain.PracticeModels.Score;
import com.wedu.exam_creation.practice.domain.QuestionAnswerEntity;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PracticeRulesTest {
    private final PracticeRules rules = new PracticeRules(new ObjectMapper());
    private final Instant now = Instant.parse("2026-11-29T00:00:00Z");

    @Test
    @DisplayName("trả về 200 và 10 điểm chính thức khi tất cả câu trả lời đúng và đáp án đã duyệt")
    void test_grade_001() {
        Result result = grade(PracticeFixtures.attempt(), PracticeFixtures.answers(true), now);
        assertThat(result.total()).isEqualByComparingTo("10");
        assertThat(result.status()).isEqualTo("OFFICIAL");
        assertThat(result.scores())
                .extracting(Score::maximum)
                .containsExactly(
                        new BigDecimal("4.5000000000000000"),
                        new BigDecimal("4.0000000000000000"),
                        new BigDecimal("1.5000000000000000"));
    }

    @Test
    @DisplayName("trả về 200 và điểm dự kiến khi còn đáp án chưa duyệt")
    void test_grade_002() {
        assertThat(grade(PracticeFixtures.attempt(), PracticeFixtures.answers(false), now).status())
                .isEqualTo("PROVISIONAL");
    }

    @Test
    @DisplayName("trả về 200 và chưa chấm khi thiếu đáp án hoặc đáp án cần xử lý")
    void test_grade_003() {
        List<QuestionAnswerEntity> answers = PracticeFixtures.answers(true);
        assertThat(grade(PracticeFixtures.attempt(), answers.subList(0, 2), now)).isNull();
        answers.get(0).setStatus("NEEDS_ATTENTION");
        assertThat(grade(PracticeFixtures.attempt(), answers, now)).isNull();
    }

    @Test
    @DisplayName("trả về 200 và điểm theo từng mệnh đề khi chỉ đúng một phần câu đúng sai")
    void test_grade_004() {
        ExamAttemptEntity a = PracticeFixtures.attempt();
        a.setResponses(
                List.of(new Response("tf", null, Arrays.asList(true, true, null, false), null)));
        assertThat(grade(a, PracticeFixtures.answers(true), now).total()).isEqualByComparingTo("2");
    }

    @Test
    @DisplayName("trả về 200 và 0 điểm khi bỏ trống toàn bộ câu hỏi")
    void test_grade_005() {
        ExamAttemptEntity a = PracticeFixtures.attempt();
        a.setResponses(List.of());
        assertThat(grade(a, PracticeFixtures.answers(true), now).total()).isZero();
    }

    @Test
    @DisplayName("trả về 200 và điểm theo đánh giá AI khi câu trả lời có đúng hoặc sai đơn vị")
    void test_grade_006() {
        ExamAttemptEntity a = PracticeFixtures.attempt();
        a.setResponses(List.of(new Response("short", null, null, "2.51 m")));
        assertThat(grade(a, PracticeFixtures.answers(true), now).total())
                .isEqualByComparingTo("1.5");
        a.setResponses(List.of(new Response("short", null, null, "2.5 cm")));
        assertThat(
                        rules.grade(
                                        PracticeFixtures.withShortGrade(
                                                a, PracticeFixtures.answers(true), false),
                                        PracticeFixtures.answers(true),
                                        now)
                                .total())
                .isZero();
    }

    @Test
    @DisplayName("trả về 200 và điểm tối đa khi AI chấp nhận câu trả lời diễn đạt tương đương")
    void test_grade_007() {
        List<QuestionAnswerEntity> answers = PracticeFixtures.answers(true);
        answers.get(2)
                .setAnswer(
                        new Answer(null, null, List.of("Vận tốc"), null, null, null, "Lời giải"));
        ExamAttemptEntity a = PracticeFixtures.attempt();
        a.setResponses(List.of(new Response("short", null, null, "Tốc độ có hướng của vật")));
        assertThat(grade(a, answers, now).total()).isEqualByComparingTo("1.5");
    }

    @Test
    @DisplayName("trả về 200 và không có ngoại lệ khi câu trả lời hợp lệ hoặc bỏ trống")
    void test_validateResponses_008() {
        assertThatCode(
                        () ->
                                rules.validateResponses(
                                        PracticeFixtures.questions(), PracticeFixtures.responses()))
                .doesNotThrowAnyException();
        assertThatCode(() -> rules.validateResponses(PracticeFixtures.questions(), List.of()))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName(
            "trả về 400 và BadRequestException khi gửi câu trùng không thuộc đề hoặc phương án ngoài phạm vi")
    void test_validateResponses_009() {
        for (List<Response> responses :
                List.of(
                        List.of(new Response("mc", 9, null, null)),
                        List.of(new Response("other", 0, null, null)),
                        List.of(
                                PracticeFixtures.responses().get(0),
                                PracticeFixtures.responses().get(0))))
            assertThatThrownBy(
                            () -> rules.validateResponses(PracticeFixtures.questions(), responses))
                    .isInstanceOf(BadRequestException.class);
    }

    @Test
    @DisplayName("trả về 400 và BadRequestException khi đáp án sai kiểu hoặc có sai số âm")
    void test_validateAnswer_010() {
        assertThatThrownBy(
                        () ->
                                rules.validateAnswer(
                                        PracticeFixtures.questions().get(0),
                                        new Answer(99, null, null, null, null, null, "Lời giải")))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(
                        () ->
                                rules.validateAnswer(
                                        PracticeFixtures.questions().get(2),
                                        new Answer(
                                                null,
                                                null,
                                                null,
                                                BigDecimal.ONE,
                                                BigDecimal.ONE.negate(),
                                                "m",
                                                "Lời giải")))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    @DisplayName("trả về 200 và cùng phiên bản khi thứ tự key trong map thay đổi")
    void test_fingerprint_011() {
        Map<String, String> a = new LinkedHashMap<>();
        a.put("a", "1");
        a.put("b", "2");
        Map<String, String> b = new LinkedHashMap<>();
        b.put("b", "2");
        b.put("a", "1");
        assertThat(rules.fingerprint(a)).isEqualTo(rules.fingerprint(b));
    }

    @Test
    @DisplayName("trả về 200 và trạng thái duyệt mới khi đáp án được duyệt hoặc sửa")
    void test_grade_012() {
        List<QuestionAnswerEntity> answers = PracticeFixtures.answers(false);
        Result before = grade(PracticeFixtures.attempt(), answers, now);
        answers.get(0).setStatus("APPROVED");
        answers.get(0).setUpdatedAt(Instant.EPOCH.plusSeconds(1));
        assertThat(before.scores().get(0).official()).isFalse();
        assertThat(grade(PracticeFixtures.attempt(), answers, now).scores().get(0).official())
                .isTrue();
    }

    @Test
    @DisplayName("trả về 200 và 10 điểm và snapshot nội dung khi đáp án dùng template và variables")
    void test_grade_013() {
        List<QuestionAnswerEntity> answers = PracticeFixtures.answers(false);
        answers.get(0)
                .setAnswer(
                        AnswerContentService.withContent(
                                answers.get(0).getAnswer(),
                                new ContentDTO(
                                        "Áp dụng <math_0>",
                                        new VariablesDTO(Map.of("math_0", "F=ma"), Map.of()))));
        Result result = grade(PracticeFixtures.attempt(), answers, now);
        assertThat(result.total()).isEqualByComparingTo("10");
        assertThat(result.scores().get(0).answer().content().getVariables().getMath())
                .containsEntry("math_0", "F=ma");
    }

    @Test
    @DisplayName(
            "trả về 400 và BadRequestException khi nội dung mới thiếu biến dù có lời giải cũ hợp lệ")
    void test_validateAnswer_014() {
        Answer invalid =
                AnswerContentService.withContent(
                        PracticeFixtures.answers(false).get(0).getAnswer(),
                        new ContentDTO("<math_0>", new VariablesDTO()));
        assertThatThrownBy(() -> rules.validateAnswer(PracticeFixtures.questions().get(0), invalid))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    @DisplayName("trả về 200 và không có ngoại lệ khi đáp án AI chỉ tái sử dụng ảnh trong câu hỏi")
    void test_validateGeneratedAnswer_015() {
        Question question = PracticeFixtures.questions().get(0);
        question.question().getVariables().setImage(Map.of("img_0", "media/graph.png"));
        Answer answer =
                AnswerContentService.withContent(
                        PracticeFixtures.answers(false).get(0).getAnswer(),
                        new ContentDTO(
                                "<img_0>",
                                new VariablesDTO(Map.of(), Map.of("img_0", "media/graph.png"))));
        assertThatCode(() -> rules.validateGeneratedAnswer(question, answer))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("trả về 400 và BadRequestException khi đáp án AI tham chiếu ảnh ngoài snapshot")
    void test_validateGeneratedAnswer_016() {
        Answer answer =
                AnswerContentService.withContent(
                        PracticeFixtures.answers(false).get(0).getAnswer(),
                        new ContentDTO(
                                "<img_0>",
                                new VariablesDTO(Map.of(), Map.of("img_0", "media/foreign.png"))));
        assertThatThrownBy(
                        () ->
                                rules.validateGeneratedAnswer(
                                        PracticeFixtures.questions().get(0), answer))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("AI tham chiếu ảnh ngoài câu hỏi");
    }

    @Test
    @DisplayName("trả về 400 và BadRequestException khi đáp án AI không phù hợp loại câu hỏi")
    void test_validateGeneratedAnswer_017() {
        Answer answer =
                new Answer(
                        999,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        new ContentDTO("Lời giải", new VariablesDTO()));
        assertThatThrownBy(
                        () ->
                                rules.validateGeneratedAnswer(
                                        PracticeFixtures.questions().get(0), answer))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Đáp án không phù hợp với loại câu hỏi");
    }

    @Test
    @DisplayName(
            "trả về 400 và BadRequestException khi AI trả đáp án null hoặc chỉ có lời giải legacy")
    void test_validateGeneratedAnswer_018() {
        Question question = PracticeFixtures.questions().get(0);
        assertThatThrownBy(() -> rules.validateGeneratedAnswer(question, null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(
                        () ->
                                rules.validateGeneratedAnswer(
                                        question,
                                        PracticeFixtures.answers(false).get(0).getAnswer()))
                .isInstanceOf(BadRequestException.class);
    }

    private Result grade(
            ExamAttemptEntity attempt, List<QuestionAnswerEntity> answers, Instant time) {
        return rules.grade(PracticeFixtures.withShortGrade(attempt, answers, true), answers, time);
    }

    @Test
    @DisplayName(
            "trả về 200 và chưa hoàn tất khi câu trả lời trùng đáp án nhưng chưa có đánh giá AI")
    void test_grade_019() {
        assertThat(rules.grade(PracticeFixtures.attempt(), PracticeFixtures.answers(true), now))
                .isNull();
    }

    @Test
    @DisplayName("trả về 200 và chưa hoàn tất khi updatedAt đáp án thay đổi sau đánh giá AI")
    void test_grade_020() {
        List<QuestionAnswerEntity> answers = PracticeFixtures.answers(true);
        ExamAttemptEntity attempt =
                PracticeFixtures.withShortGrade(PracticeFixtures.attempt(), answers, true);
        answers.get(2).setUpdatedAt(Instant.EPOCH.plusSeconds(1));
        assertThat(rules.grade(attempt, answers, now)).isNull();
    }

    @ParameterizedTest
    @CsvSource({"18,4,6", "5,1,1", "7,3,7"})
    @DisplayName("trả về 200 và 10 điểm và tỷ lệ điểm từng phần cố định khi số câu thay đổi")
    void test_grade_021(int multipleCount, int trueFalseCount, int shortCount) {
        ExamAttemptEntity attempt = PracticeFixtures.attempt();
        List<Question> questions = new ArrayList<>();
        List<QuestionAnswerEntity> answers = new ArrayList<>();
        List<Response> responses = new ArrayList<>();
        List<Question> templates = PracticeFixtures.questions();
        List<QuestionAnswerEntity> answerTemplates = PracticeFixtures.answers(true);
        List<Response> responseTemplates = PracticeFixtures.responses();
        int[] counts = {multipleCount, trueFalseCount, shortCount};
        for (int type = 0; type < counts.length; type++) {
            Question template = templates.get(type);
            Response response = responseTemplates.get(type);
            for (int index = 0; index < counts[type]; index++) {
                String id = template.id() + index;
                questions.add(PracticeFixtures.question(id, template.type()));
                QuestionAnswerEntity answer = new QuestionAnswerEntity();
                answer.setId(id);
                answer.setStatus("APPROVED");
                answer.setGenerationStatus("READY");
                answer.setUpdatedAt(Instant.EPOCH);
                answer.setAnswer(answerTemplates.get(type).getAnswer());
                answers.add(answer);
                responses.add(
                        new Response(
                                id, response.choice(), response.statements(), response.text()));
            }
        }
        attempt.setQuestions(questions);
        attempt.setResponses(responses);
        Result result = grade(attempt, answers, now);
        assertThat(result.total()).isEqualByComparingTo("10");
        assertThat(result.scores()).hasSize(multipleCount + trueFalseCount + shortCount);
        assertThat(sumMaximum(result.scores().subList(0, multipleCount)))
                .isEqualByComparingTo("4.5");
        assertThat(
                        sumMaximum(
                                result.scores()
                                        .subList(multipleCount, multipleCount + trueFalseCount)))
                .isEqualByComparingTo("4");
        assertThat(
                        sumMaximum(
                                result.scores()
                                        .subList(
                                                multipleCount + trueFalseCount,
                                                result.scores().size())))
                .isEqualByComparingTo("1.5");
        if (multipleCount == 18) {
            assertThat(result.scores().get(0).maximum()).isEqualByComparingTo("0.25");
            assertThat(result.scores().get(multipleCount).maximum()).isEqualByComparingTo("1");
            assertThat(result.scores().get(multipleCount + trueFalseCount).maximum())
                    .isEqualByComparingTo("0.25");
            attempt.setResponses(
                    List.of(
                            new Response(
                                    "tf0", null, Arrays.asList(true, null, null, null), null)));
            assertThat(grade(attempt, answers, now).total()).isEqualByComparingTo("0.25");
        }
    }

    @Test
    @DisplayName(
            "trả về 200 và điểm 8,5 khi chấm lại bài có snapshot điểm cũ và chỉ đúng hai phần đầu")
    void test_grade_022() {
        ExamAttemptEntity attempt = PracticeFixtures.attempt();
        List<QuestionAnswerEntity> answers = PracticeFixtures.answers(true);
        Result previous =
                new Result(
                        "PROVISIONAL",
                        new BigDecimal("7"),
                        List.of(
                                new Score(
                                        "mc",
                                        new BigDecimal("3"),
                                        new BigDecimal("3"),
                                        false,
                                        answers.get(0).getAnswer()),
                                new Score(
                                        "tf",
                                        new BigDecimal("4"),
                                        new BigDecimal("4"),
                                        false,
                                        answers.get(1).getAnswer()),
                                new Score(
                                        "short",
                                        BigDecimal.ZERO,
                                        new BigDecimal("3"),
                                        false,
                                        answers.get(2).getAnswer())),
                        now);
        attempt.setResult(previous);
        attempt.setResponses(PracticeFixtures.responses().subList(0, 2));
        Result result = grade(attempt, answers, now.plusSeconds(1));
        assertThat(result.total()).isEqualByComparingTo("8.5");
        assertThat(result.status()).isEqualTo("OFFICIAL");
        assertThat(attempt.getResult()).isSameAs(previous);
    }

    private BigDecimal sumMaximum(List<Score> scores) {
        return scores.stream()
                .map(Score::maximum)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }
}
