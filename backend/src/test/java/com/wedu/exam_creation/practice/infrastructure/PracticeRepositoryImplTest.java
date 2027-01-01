package com.wedu.exam_creation.practice.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.result.UpdateResult;
import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import com.wedu.exam_creation.common.dto.question.response.VariablesDTO;
import com.wedu.exam_creation.practice.PracticeFixtures;
import com.wedu.exam_creation.practice.domain.PracticeModels.Question;
import com.wedu.exam_creation.practice.domain.PracticeModels.Result;
import com.wedu.exam_creation.practice.domain.QuestionAnswerEntity;
import com.wedu.exam_creation.practice.infrastructure.document.ExamAttemptDocument;
import com.wedu.exam_creation.practice.infrastructure.document.QuestionAnswerDocument;
import com.wedu.exam_creation.practice.usecase.AnswerContentService;
import com.wedu.exam_creation.practice.usecase.PracticeRules;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.data.mongodb.core.convert.NoOpDbRefResolver;
import org.springframework.data.mongodb.core.convert.QueryMapper;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

class PracticeRepositoryImplTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private PracticeRepositoryImpl repo;

    @BeforeEach
    void setup() {
        when(mongo.indexOps(ExamAttemptDocument.class)).thenReturn(mock(IndexOperations.class));
        when(mongo.indexOps(QuestionAnswerDocument.class)).thenReturn(mock(IndexOperations.class));
        repo = new PracticeRepositoryImpl(mongo, "deepseek-flash");
    }

    @Test
    @DisplayName(
            "trả về 200 và không có lượt làm khi ID không thuộc owner và query giữ owner filter")
    void test_findAttempt_001() {
        assertThat(repo.findAttempt("owner", "attempt")).isNull();
        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        verify(mongo).findOne(query.capture(), eq(ExamAttemptDocument.class));
        assertThat(query.getValue().getQueryObject())
                .containsEntry("userId", "owner")
                .containsEntry("_id", "attempt");
    }

    @Test
    @DisplayName("trả về 200 và không có ngoại lệ khi đáp án dùng chung đã tồn tại")
    void test_ensureAnswer_002() {
        when(mongo.insert(any(QuestionAnswerDocument.class)))
                .thenThrow(new DuplicateKeyException("exists"));
        assertThatCode(() -> repo.ensureAnswer(PracticeFixtures.questions().get(0)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName(
            "trả về 200 và false khi sửa đáp án bị xung đột updatedAt và giữ điều kiện chưa duyệt")
    void test_reviseAnswer_003() {
        when(mongo.updateFirst(
                        any(Query.class), any(Update.class), eq(QuestionAnswerDocument.class)))
                .thenReturn(UpdateResult.acknowledged(0, 0L, null));
        assertThat(
                        repo.reviseAnswer(
                                "a", Instant.EPOCH, null, "APPROVED", "moderator", Instant.EPOCH))
                .isFalse();
        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        verify(mongo)
                .updateFirst(query.capture(), any(Update.class), eq(QuestionAnswerDocument.class));
        assertThat(query.getValue().getQueryObject()).containsEntry("updatedAt", Instant.EPOCH);
        assertThat(query.getValue().getQueryObject().toString())
                .contains("APPROVED", "RUNNING", "QUEUED");
    }

    @Test
    @DisplayName("trả về 200 và query không lấy bài chính thức khi worker claim bài cần chấm")
    void test_claimAttempt_004() {
        repo.claimAttempt(Instant.EPOCH);
        ArgumentCaptor<Query> q = ArgumentCaptor.forClass(Query.class);
        verify(mongo)
                .findAndModify(
                        q.capture(), any(Update.class), any(), eq(ExamAttemptDocument.class));
        assertThat(q.getValue().getQueryObject().toString())
                .contains("PROVISIONAL", "WAITING_ANSWERS", "nextProcessAt", "needsRegrade")
                .doesNotContain("PROCESSING");
    }

    @Test
    @DisplayName("trả về 200 và kết quả cập nhật khi chấm lại")
    void test_finishAttempt_005() {
        ExamAttemptDocument doc = new ExamAttemptDocument();
        doc.setId("attempt");
        doc.setResult(new Result("PROVISIONAL", BigDecimal.ONE, List.of(), Instant.EPOCH));
        when(mongo.findOne(any(Query.class), eq(ExamAttemptDocument.class))).thenReturn(doc);
        Result result = new Result("OFFICIAL", BigDecimal.TEN, List.of(), Instant.EPOCH);
        ExamAttemptDocument saved = new ExamAttemptDocument();
        saved.setId("attempt");
        saved.setResult(result);
        when(mongo.findAndModify(
                        any(Query.class), any(Update.class), any(), eq(ExamAttemptDocument.class)))
                .thenReturn(saved);
        assertThat(repo.finishAttempt("attempt", "claim", result, null, Instant.EPOCH).getResult())
                .isEqualTo(result);
        verify(mongo, never()).save(any());
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongo)
                .findAndModify(
                        any(Query.class), update.capture(), any(), eq(ExamAttemptDocument.class));
        assertThat(update.getValue().getUpdateObject().get("$set", Document.class))
                .containsEntry("result", result)
                .doesNotContainKeys("resultId", "scores");
        assertThat(update.getValue().getUpdateObject()).doesNotContainKey("$push");
    }

    @Test
    @DisplayName("trả về 200 và trạng thái unknown khi lease AI hết hạn mà không xếp hàng gọi lại")
    void test_expireAnswerClaims_006() {
        repo.expireAnswerClaims(Instant.EPOCH);
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongo)
                .updateMulti(any(Query.class), update.capture(), eq(QuestionAnswerDocument.class));
        assertThat(update.getValue().getUpdateObject().toJson())
                .contains("UNKNOWN")
                .doesNotContain("QUEUED");
    }

    @Test
    @DisplayName(
            "trả về 200 và snapshot và kết quả không đổi khi Mongo chuyển document sang BSON rồi đọc lại")
    void test_insertAttempt_007() {
        org.springframework.data.mongodb.core.convert.MongoCustomConversions conversions =
                org.springframework.data.mongodb.core.convert.MongoCustomConversions.create(
                        adapter -> {});
        MongoMappingContext context = new MongoMappingContext();
        context.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        MappingMongoConverter converter =
                new MappingMongoConverter(NoOpDbRefResolver.INSTANCE, context);
        converter.setCustomConversions(conversions);
        converter.afterPropertiesSet();
        ExamAttemptDocument original = new ExamAttemptDocument();
        original.setId("attempt");
        original.setUserId("507f1f77bcf86cd799439011");
        original.setExamId("507f1f77bcf86cd799439012");
        original.setQuestions(PracticeFixtures.questions());
        original.setResponses(PracticeFixtures.responses());
        original.setSubmittedAt(Instant.EPOCH);
        java.util.List<QuestionAnswerEntity> richAnswers = PracticeFixtures.answers(true);
        richAnswers
                .get(0)
                .setAnswer(
                        AnswerContentService.withContent(
                                richAnswers.get(0).getAnswer(),
                                new ContentDTO(
                                        "<math_0> <img_0>",
                                        new VariablesDTO(
                                                java.util.Map.of("math_0", "F=ma"),
                                                java.util.Map.of("img_0", "media/answer.png")))));
        original.setResult(
                new PracticeRules(new ObjectMapper())
                        .grade(
                                PracticeFixtures.withShortGrade(
                                        PracticeFixtures.attempt(), richAnswers, true),
                                richAnswers,
                                Instant.EPOCH));
        Document bson = new Document();
        converter.write(original, bson);
        assertThat(bson.get("userId")).isInstanceOf(ObjectId.class);
        assertThat(bson).doesNotContainKeys("resultId", "scores", "history");
        Document embeddedResult = bson.get("result", Document.class);
        assertThat(embeddedResult)
                .containsEntry("status", "OFFICIAL")
                .containsEntry("total", new Decimal128(original.getResult().total()));
        assertThat(embeddedResult.getList("scores", Document.class))
                .hasSize(original.getResult().scores().size());
        assertThat(bson.getList("questions", Document.class).get(0)).containsEntry("_id", "mc");
        String questionId = "507f1f77bcf86cd799439013";
        Question question =
                PracticeFixtures.question(questionId, PracticeFixtures.questions().get(0).type());
        original.setQuestions(List.of(question));
        Document indexed = new Document();
        converter.write(original, indexed);
        Document mappedQuery =
                new QueryMapper(converter)
                        .getMappedObject(
                                Query.query(Criteria.where("questions.id").is(questionId))
                                        .getQueryObject(),
                                context.getRequiredPersistentEntity(ExamAttemptDocument.class));
        assertThat(mappedQuery)
                .containsEntry(
                        "questions._id",
                        indexed.getList("questions", Document.class).get(0).get("_id"));
        original.setQuestions(PracticeFixtures.questions());
        assertThat(converter.read(ExamAttemptDocument.class, bson)).isEqualTo(original);
    }

    @Test
    @DisplayName(
            "trả về 200 và query chỉ hiển thị đáp án đã có nội dung và sẵn sàng khi moderator xem hàng chờ")
    void test_listAnswers_008() {
        when(mongo.find(any(Query.class), eq(QuestionAnswerDocument.class))).thenReturn(List.of());
        repo.listAnswers(0);
        ArgumentCaptor<Query> q = ArgumentCaptor.forClass(Query.class);
        verify(mongo).find(q.capture(), eq(QuestionAnswerDocument.class));
        assertThat(q.getValue().getQueryObject().get("generationStatus")).isEqualTo("READY");
        assertThat(q.getValue().getQueryObject().get("answer", org.bson.Document.class))
                .containsEntry("$ne", null);
    }

    @Test
    @DisplayName("trả về 200 và query claim đúng câu và phiên bản khi xử lý đáp án của bài nộp")
    void test_claimAnswer_009() {
        repo.claimAnswer("q", Instant.EPOCH);
        ArgumentCaptor<Query> q = ArgumentCaptor.forClass(Query.class);
        verify(mongo)
                .findAndModify(
                        q.capture(), any(Update.class), any(), eq(QuestionAnswerDocument.class));
        assertThat(q.getValue().getQueryObject())
                .containsEntry("_id", "q")
                .containsEntry("generationStatus", "QUEUED");
    }

    @Test
    @DisplayName(
            "trả về 200 và query có owner và điều kiện khóa khi claim bài nộp để tránh xử lý trùng")
    void test_claimSubmission_010() {
        repo.claimSubmission("owner", "attempt", Instant.EPOCH);
        ArgumentCaptor<Query> q = ArgumentCaptor.forClass(Query.class);
        verify(mongo)
                .findAndModify(
                        q.capture(), any(Update.class), any(), eq(ExamAttemptDocument.class));
        assertThat(q.getValue().getQueryObject().toString())
                .contains("owner", "attempt", "claimToken", "nextProcessAt");
    }

    @Test
    @DisplayName("trả về 200 và bản ghi chưa có trạng thái chờ duyệt khi tạo placeholder đáp án")
    void test_ensureAnswer_011() {
        repo.ensureAnswer(PracticeFixtures.questions().get(0));
        ArgumentCaptor<QuestionAnswerDocument> doc =
                ArgumentCaptor.forClass(QuestionAnswerDocument.class);
        verify(mongo).insert(doc.capture());
        assertThat(doc.getValue().getId()).isEqualTo(PracticeFixtures.questions().get(0).id());
        assertThat(doc.getValue().getAnswer()).isNull();
        assertThat(doc.getValue().getStatus()).isNull();
        assertThat(doc.getValue().getGenerationStatus()).isEqualTo("QUEUED");
    }

    @Test
    @DisplayName(
            "trả về 200 và query không reset đáp án đang chạy hoặc đã có nội dung khi người dùng yêu cầu thử lại")
    void test_retryAnswer_012() {
        repo.retryAnswer("q");
        ArgumentCaptor<Query> q = ArgumentCaptor.forClass(Query.class);
        verify(mongo).updateFirst(q.capture(), any(Update.class), eq(QuestionAnswerDocument.class));
        assertThat(q.getValue().getQueryObject().toString())
                .contains("FAILED", "UNKNOWN", "answer")
                .doesNotContain("RUNNING");
    }

    @Test
    @DisplayName("trả về 200 và lưu thành công khi token claim còn hiệu lực và Mongo khớp bài")
    void test_saveShortAnswerEvaluations_013() {
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(ExamAttemptDocument.class)))
                .thenReturn(UpdateResult.acknowledged(1, 1L, null));
        assertThat(repo.saveShortAnswerEvaluations("attempt", "token", List.of(), Instant.EPOCH))
                .isTrue();
        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        verify(mongo)
                .updateFirst(query.capture(), any(Update.class), eq(ExamAttemptDocument.class));
        assertThat(query.getValue().getQueryObject())
                .containsEntry("_id", "attempt")
                .containsEntry("claimToken", "token");
        assertThat(query.getValue().getQueryObject().get("nextProcessAt", Document.class))
                .containsKey("$gt");
    }

    @Test
    @DisplayName("trả về 200 và không lưu khi claim đã hết hạn hoặc token không còn khớp")
    void test_saveShortAnswerEvaluations_014() {
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(ExamAttemptDocument.class)))
                .thenReturn(UpdateResult.acknowledged(0, 0L, null));
        assertThat(
                        repo.saveShortAnswerEvaluations(
                                "attempt", "old-token", List.of(), Instant.EPOCH))
                .isFalse();
    }

    @Test
    @DisplayName("trả về 200 và lease đủ thời gian chấm AI khi worker claim bài")
    void test_claimAttempt_015() {
        repo.claimAttempt(Instant.EPOCH);
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongo)
                .findAndModify(
                        any(Query.class), update.capture(), any(), eq(ExamAttemptDocument.class));
        assertThat(update.getValue().getUpdateObject().get("$set", Document.class))
                .containsEntry("nextProcessAt", Instant.EPOCH.plusSeconds(360));
    }

    @Test
    @DisplayName("trả về 200 và thành công khi duyệt đáp án và lưu yêu cầu chấm lại")
    void test_reviseAnswer_016() {
        when(mongo.updateFirst(
                        any(Query.class), any(Update.class), eq(QuestionAnswerDocument.class)))
                .thenReturn(UpdateResult.acknowledged(1, 1L, null));
        assertThat(
                        repo.reviseAnswer(
                                "mc",
                                Instant.EPOCH,
                                PracticeFixtures.answers(false).get(0).getAnswer(),
                                "APPROVED",
                                "moderator",
                                Instant.EPOCH))
                .isTrue();
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongo)
                .updateFirst(any(Query.class), update.capture(), eq(QuestionAnswerDocument.class));
        assertThat(update.getValue().getUpdateObject().get("$set", Document.class))
                .containsEntry("updatedAt", Instant.EPOCH.plusMillis(1))
                .containsEntry("needsRegrade", true);
    }

    @Test
    @DisplayName("trả về 200 và không ghi kết quả khi đáp án thay đổi trong lúc chấm")
    void test_finishAttempt_017() {
        ExamAttemptDocument doc = new ExamAttemptDocument();
        doc.setNeedsRegrade(true);
        when(mongo.findOne(any(Query.class), eq(ExamAttemptDocument.class))).thenReturn(doc);
        when(mongo.findAndModify(
                        any(Query.class), any(Update.class), any(), eq(ExamAttemptDocument.class)))
                .thenReturn(doc);
        assertThat(
                        repo.finishAttempt(
                                "attempt",
                                "claim",
                                new Result("OFFICIAL", BigDecimal.TEN, List.of(), Instant.EPOCH),
                                null,
                                Instant.EPOCH))
                .isNull();
        verify(mongo, never()).save(any());
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongo)
                .findAndModify(
                        any(Query.class), update.capture(), any(), eq(ExamAttemptDocument.class));
        assertThat(update.getValue().getUpdateObject().get("$set", Document.class))
                .containsEntry("needsRegrade", true)
                .doesNotContainKey("result");
    }

    @Test
    @DisplayName("trả về 200 và thành công khi đánh dấu chấm lại các bài chứa câu hỏi vừa duyệt")
    void test_scheduleRegrade_018() {
        QuestionAnswerDocument answer = new QuestionAnswerDocument();
        answer.setId("mc");
        when(mongo.findAndModify(
                        any(Query.class),
                        any(Update.class),
                        any(),
                        eq(QuestionAnswerDocument.class)))
                .thenReturn(answer);
        assertThat(repo.scheduleRegrade()).isTrue();
        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateMulti(query.capture(), update.capture(), eq(ExamAttemptDocument.class));
        assertThat(query.getValue().getQueryObject()).containsEntry("questions.id", "mc");
        assertThat(update.getValue().getUpdateObject().get("$set", Document.class))
                .containsEntry("needsRegrade", true);
        verify(mongo)
                .findAndModify(
                        query.capture(), update.capture(), any(), eq(QuestionAnswerDocument.class));
        assertThat(query.getValue().getQueryObject()).containsEntry("needsRegrade", true);
        assertThat(update.getValue().getUpdateObject().get("$set", Document.class))
                .containsEntry("needsRegrade", false);
    }

    @Test
    @DisplayName("trả về 200 và false khi không có đáp án cần chấm lại")
    void test_scheduleRegrade_019() {
        assertThat(repo.scheduleRegrade()).isFalse();
        verify(mongo, never())
                .updateMulti(any(Query.class), any(Update.class), eq(ExamAttemptDocument.class));
    }

    @Test
    @DisplayName("trả về 200 và kết quả cũ khi chấm lại thất bại")
    void test_finishAttempt_020() {
        ExamAttemptDocument doc = new ExamAttemptDocument();
        doc.setResult(new Result("PROVISIONAL", BigDecimal.ONE, List.of(), Instant.EPOCH));
        when(mongo.findOne(any(Query.class), eq(ExamAttemptDocument.class))).thenReturn(doc);
        when(mongo.findAndModify(
                        any(Query.class), any(Update.class), any(), eq(ExamAttemptDocument.class)))
                .thenReturn(doc);
        assertThat(
                        repo.finishAttempt("attempt", "claim", null, "error", Instant.EPOCH)
                                .getResult()
                                .total())
                .isEqualTo(BigDecimal.ONE);
        verify(mongo, never()).save(any());
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongo)
                .findAndModify(
                        any(Query.class), update.capture(), any(), eq(ExamAttemptDocument.class));
        assertThat(update.getValue().getUpdateObject().get("$set", Document.class))
                .containsEntry("needsRegrade", true)
                .containsEntry("status", "PROVISIONAL")
                .doesNotContainKey("result");
    }

    @Test
    @DisplayName("trả về 500 và lỗi khởi tạo khi dữ liệu practice cũ chưa được reset")
    void test_constructor_021() {
        when(mongo.exists(any(Query.class), eq(QuestionAnswerDocument.class))).thenReturn(true);
        assertThatThrownBy(() -> new PracticeRepositoryImpl(mongo, "deepseek-flash"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("maintenance reset");
    }

    @Test
    @DisplayName("trả về 500 và lỗi khởi tạo khi dữ liệu kết quả tách riêng chưa được gộp")
    void test_constructor_022() {
        when(mongo.exists(any(Query.class), eq(ExamAttemptDocument.class))).thenReturn(false, true);

        assertThatThrownBy(() -> new PracticeRepositoryImpl(mongo, "deepseek-flash"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("maintenance migration");
    }

    @Test
    @DisplayName("trả về 200 và kết quả nhúng trong bài làm khi chủ sở hữu xem chi tiết")
    void test_findAttempt_023() {
        Result result = new Result("OFFICIAL", BigDecimal.TEN, List.of(), Instant.EPOCH);
        ExamAttemptDocument doc = new ExamAttemptDocument();
        doc.setResult(result);
        when(mongo.findOne(any(Query.class), eq(ExamAttemptDocument.class))).thenReturn(doc);

        assertThat(repo.findAttempt("owner", "attempt").getResult()).isEqualTo(result);
        verify(mongo, never()).findById(any(), any(Class.class));
    }

    @Test
    @DisplayName("trả về 200 và lease 360 giây khi claim đáp án để đủ thời gian chờ batch AI")
    void test_claimAnswer_024() {
        repo.claimAnswer("q", Instant.EPOCH);
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongo)
                .findAndModify(
                        any(Query.class),
                        update.capture(),
                        any(),
                        eq(QuestionAnswerDocument.class));
        assertThat(update.getValue().getUpdateObject().get("$set", Document.class))
                .containsEntry("claimExpiresAt", Instant.EPOCH.plusSeconds(360));
    }
}
