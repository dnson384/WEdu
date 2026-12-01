package com.wedu.exam_creation.practice.infrastructure;

import com.wedu.exam_creation.practice.domain.ExamAttemptEntity;
import com.wedu.exam_creation.practice.domain.IPracticeRepository;
import com.wedu.exam_creation.practice.domain.PracticeModels.Answer;
import com.wedu.exam_creation.practice.domain.PracticeModels.Question;
import com.wedu.exam_creation.practice.domain.PracticeModels.Result;
import com.wedu.exam_creation.practice.domain.PracticeModels.ShortAnswerEvaluation;
import com.wedu.exam_creation.practice.domain.QuestionAnswerEntity;
import com.wedu.exam_creation.practice.infrastructure.document.ExamAttemptDocument;
import com.wedu.exam_creation.practice.infrastructure.document.QuestionAnswerDocument;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

@Repository
public class PracticeRepositoryImpl implements IPracticeRepository {
    private final MongoTemplate mongo;
    private final String model;

    public PracticeRepositoryImpl(
            MongoTemplate mongo, @Value("${ai.deepseek.model}") String model) {
        this.mongo = mongo;
        this.model = model;
        mongo.indexOps(ExamAttemptDocument.class)
                .ensureIndex(
                        new Index()
                                .on("userId", Sort.Direction.ASC)
                                .on("submissionKey", Sort.Direction.ASC)
                                .unique());
        mongo.indexOps(ExamAttemptDocument.class)
                .ensureIndex(
                        new Index()
                                .on("userId", Sort.Direction.ASC)
                                .on("submittedAt", Sort.Direction.DESC));
        mongo.indexOps(ExamAttemptDocument.class)
                .ensureIndex(
                        new Index()
                                .on("status", Sort.Direction.ASC)
                                .on("nextProcessAt", Sort.Direction.ASC));
        mongo.indexOps(QuestionAnswerDocument.class)
                .ensureIndex(
                        new Index()
                                .on("generationStatus", Sort.Direction.ASC)
                                .on("claimExpiresAt", Sort.Direction.ASC));
    }

    private ExamAttemptEntity attempt(ExamAttemptDocument doc) {
        if (doc == null) return null;
        ExamAttemptEntity entity = new ExamAttemptEntity();
        BeanUtils.copyProperties(doc, entity);
        return entity;
    }

    private QuestionAnswerEntity answer(QuestionAnswerDocument doc) {
        if (doc == null) return null;
        QuestionAnswerEntity entity = new QuestionAnswerEntity();
        BeanUtils.copyProperties(doc, entity);
        return entity;
    }

    private Query attempts(String user, String exam) {
        Criteria criteria = Criteria.where("userId").is(user);
        if (exam != null && !exam.isBlank()) criteria.and("examId").is(exam);
        return new Query(criteria);
    }

    public ExamAttemptEntity findAttempt(String user, String id) {
        return attempt(
                mongo.findOne(
                        Query.query(Criteria.where("_id").is(id).and("userId").is(user)),
                        ExamAttemptDocument.class));
    }

    public ExamAttemptEntity findSubmission(String user, String key) {
        return attempt(
                mongo.findOne(
                        Query.query(Criteria.where("userId").is(user).and("submissionKey").is(key)),
                        ExamAttemptDocument.class));
    }

    public ExamAttemptEntity insertAttempt(ExamAttemptEntity entity) {
        ExamAttemptDocument doc = new ExamAttemptDocument();
        BeanUtils.copyProperties(entity, doc);
        try {
            return attempt(mongo.insert(doc));
        } catch (DuplicateKeyException duplicate) {
            return findSubmission(entity.getUserId(), entity.getSubmissionKey());
        }
    }

    public List<ExamAttemptEntity> listAttempts(String user, String exam, int page) {
        return mongo
                .find(
                        attempts(user, exam)
                                .with(Sort.by(Sort.Direction.DESC, "submittedAt"))
                                .skip((long) page * 20)
                                .limit(20),
                        ExamAttemptDocument.class)
                .stream()
                .map(this::attempt)
                .toList();
    }

    public long countAttempts(String user, String exam) {
        return mongo.count(attempts(user, exam), ExamAttemptDocument.class);
    }

    public QuestionAnswerEntity findAnswer(String id) {
        return answer(mongo.findById(id, QuestionAnswerDocument.class));
    }

    public void ensureAnswer(Question q) {
        QuestionAnswerDocument doc = new QuestionAnswerDocument();
        doc.setId(q.id() + ":" + q.version());
        doc.setQuestion(q);
        doc.setGenerationStatus("QUEUED");
        doc.setSource("AI");
        try {
            mongo.insert(doc);
        } catch (DuplicateKeyException existing) {
            /* Shared answer already exists. */
        }
    }

    private Query pending() {
        return Query.query(
                Criteria.where("status")
                        .in("PENDING_REVIEW", "NEEDS_ATTENTION")
                        .and("generationStatus")
                        .is("READY")
                        .and("answer")
                        .ne(null));
    }

    public List<QuestionAnswerEntity> listAnswers(int page) {
        return mongo
                .find(
                        pending().with(Sort.by("_id")).skip((long) page * 20).limit(20),
                        QuestionAnswerDocument.class)
                .stream()
                .map(this::answer)
                .toList();
    }

    public long countAnswers() {
        return mongo.count(pending(), QuestionAnswerDocument.class);
    }

    public boolean reviseAnswer(
            String id, long revision, Answer value, String status, String reviewer, Instant now) {
        Criteria criteria =
                Criteria.where("_id")
                        .is(id)
                        .and("revision")
                        .is(revision)
                        .and("status")
                        .ne("APPROVED")
                        .and("generationStatus")
                        .nin("QUEUED", "RUNNING");
        Update update =
                new Update()
                        .set("answer", value)
                        .set("status", status)
                        .set("generationStatus", "READY")
                        .set("message", null)
                        .set("reviewedBy", reviewer)
                        .set("reviewedAt", now)
                        .inc("revision", 1);
        if ("PENDING_REVIEW".equals(status)) update.set("source", "MODERATOR");
        return mongo.updateFirst(Query.query(criteria), update, QuestionAnswerDocument.class)
                        .getModifiedCount()
                == 1;
    }

    public void retryAnswer(String id) {
        mongo.updateFirst(
                Query.query(
                        Criteria.where("_id")
                                .is(id)
                                .and("generationStatus")
                                .in("FAILED", "UNKNOWN")
                                .and("answer")
                                .is(null)),
                new Update().set("generationStatus", "QUEUED").set("message", null),
                QuestionAnswerDocument.class);
    }

    public QuestionAnswerEntity claimAnswer(String id, Instant now) {
        return answer(
                mongo.findAndModify(
                        Query.query(
                                Criteria.where("_id").is(id).and("generationStatus").is("QUEUED")),
                        new Update()
                                .set("generationStatus", "RUNNING")
                                .set("model", model)
                                .set("claimToken", UUID.randomUUID().toString())
                                .set("claimExpiresAt", now.plusSeconds(60)),
                        FindAndModifyOptions.options().returnNew(true),
                        QuestionAnswerDocument.class));
    }

    public void finishAnswer(String id, String token, Answer value, String status, String message) {
        mongo.updateFirst(
                Query.query(
                        Criteria.where("_id")
                                .is(id)
                                .and("claimToken")
                                .is(token)
                                .and("generationStatus")
                                .is("RUNNING")),
                new Update()
                        .set("answer", value)
                        .set("generationStatus", status)
                        .set("status", value == null ? null : "PENDING_REVIEW")
                        .set("message", message)
                        .set("generatedAt", value == null ? null : Instant.now())
                        .inc("revision", 1)
                        .unset("claimToken")
                        .unset("claimExpiresAt"),
                QuestionAnswerDocument.class);
    }

    public void expireAnswerClaims(Instant now) {
        mongo.updateMulti(
                Query.query(
                        Criteria.where("generationStatus")
                                .is("RUNNING")
                                .and("claimExpiresAt")
                                .lt(now)),
                new Update()
                        .set("generationStatus", "UNKNOWN")
                        .set(
                                "message",
                                "Lượt gọi AI bị gián đoạn. Bài đã lưu; bạn có thể yêu cầu thử lại.")
                        .unset("claimToken"),
                QuestionAnswerDocument.class);
    }

    public ExamAttemptEntity claimAttempt(Instant now) {
        return attempt(
                mongo.findAndModify(
                        Query.query(
                                        Criteria.where("status")
                                                .in("PROVISIONAL", "WAITING_ANSWERS")
                                                .and("nextProcessAt")
                                                .lte(now))
                                .with(Sort.by("nextProcessAt")),
                        new Update()
                                .set("nextProcessAt", now.plusSeconds(360))
                                .set("claimToken", UUID.randomUUID().toString()),
                        FindAndModifyOptions.options().returnNew(true),
                        ExamAttemptDocument.class));
    }

    public ExamAttemptEntity claimSubmission(String userId, String id, Instant now) {
        Criteria available =
                new Criteria()
                        .orOperator(
                                Criteria.where("claimToken").is(null),
                                Criteria.where("nextProcessAt").lte(now));
        Criteria criteria =
                new Criteria()
                        .andOperator(
                                Criteria.where("_id")
                                        .is(id)
                                        .and("userId")
                                        .is(userId)
                                        .and("status")
                                        .ne("OFFICIAL"),
                                available);
        return attempt(
                mongo.findAndModify(
                        Query.query(criteria),
                        new Update()
                                .set("status", "PROCESSING")
                                .set("claimToken", UUID.randomUUID().toString())
                                .set("nextProcessAt", now.plusSeconds(360)),
                        FindAndModifyOptions.options().returnNew(true),
                        ExamAttemptDocument.class));
    }

    public void expireAttemptClaims(Instant now) {
        mongo.updateMulti(
                Query.query(Criteria.where("status").is("PROCESSING").and("nextProcessAt").lt(now)),
                new Update()
                        .set("status", "WAITING_ANSWERS")
                        .set("message", "Bài đã lưu nhưng xử lý bị gián đoạn. Vui lòng thử lại.")
                        .unset("claimToken"),
                ExamAttemptDocument.class);
    }

    public boolean saveShortAnswerEvaluations(
            String id, String token, List<ShortAnswerEvaluation> evaluations, Instant now) {
        return mongo.updateFirst(
                                Query.query(
                                        Criteria.where("_id")
                                                .is(id)
                                                .and("claimToken")
                                                .is(token)
                                                .and("nextProcessAt")
                                                .gt(now)),
                                new Update().set("shortAnswerEvaluations", evaluations),
                                ExamAttemptDocument.class)
                        .getMatchedCount()
                == 1;
    }

    public ExamAttemptEntity finishAttempt(
            String id, String token, Result result, String message, Instant now) {
        ExamAttemptDocument current =
                mongo.findOne(
                        Query.query(Criteria.where("_id").is(id).and("claimToken").is(token)),
                        ExamAttemptDocument.class);
        if (current == null) return null;
        if (result != null
                && current.getResult() != null
                && current.getResult().signature().equals(result.signature())) {
            result = current.getResult();
        }
        Update update =
                new Update()
                        .set("status", result == null ? "WAITING_ANSWERS" : result.status())
                        .set("result", result)
                        .set("message", message)
                        .set("nextProcessAt", now.plusSeconds(message == null ? 15 : 60))
                        .unset("claimToken");
        if (current.getResult() != null
                && (result == null || !current.getResult().signature().equals(result.signature())))
            update.push("history", current.getResult());
        return attempt(
                mongo.findAndModify(
                        Query.query(Criteria.where("_id").is(id).and("claimToken").is(token)),
                        update,
                        FindAndModifyOptions.options().returnNew(true),
                        ExamAttemptDocument.class));
    }
}
