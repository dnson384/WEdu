package com.wedu.exam_creation.practice.infrastructure;

import com.wedu.exam_creation.practice.domain.ExamAttemptEntity;
import com.wedu.exam_creation.practice.domain.ExamResultEntity;
import com.wedu.exam_creation.practice.domain.IPracticeRepository;
import com.wedu.exam_creation.practice.domain.PracticeModels.Answer;
import com.wedu.exam_creation.practice.domain.PracticeModels.Question;
import com.wedu.exam_creation.practice.domain.PracticeModels.Result;
import com.wedu.exam_creation.practice.domain.PracticeModels.Score;
import com.wedu.exam_creation.practice.domain.PracticeModels.ShortAnswerEvaluation;
import com.wedu.exam_creation.practice.domain.QuestionAnswerEntity;
import com.wedu.exam_creation.practice.infrastructure.document.ExamAttemptDocument;
import com.wedu.exam_creation.practice.infrastructure.document.ExamResultDocument;
import com.wedu.exam_creation.practice.infrastructure.document.QuestionAnswerDocument;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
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
import org.springframework.transaction.annotation.Transactional;

@Repository
public class PracticeRepositoryImpl implements IPracticeRepository {
    private final MongoTemplate mongo;
    private final String model;

    public PracticeRepositoryImpl(
            MongoTemplate mongo, @Value("${ai.deepseek.model}") String model) {
        this.mongo = mongo;
        this.model = model;
        if (mongo.exists(
                        Query.query(Criteria.where("question").exists(true)),
                        QuestionAnswerDocument.class)
                || mongo.exists(
                        Query.query(Criteria.where("history").exists(true)),
                        ExamAttemptDocument.class)) {
            throw new IllegalStateException(
                    "Legacy practice data requires maintenance reset before startup");
        }
        mongo.indexOps(QuestionAnswerDocument.class)
                .ensureIndex(new Index().on("needsRegrade", Sort.Direction.ASC));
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
                                .on("needsRegrade", Sort.Direction.ASC)
                                .on("nextProcessAt", Sort.Direction.ASC));
        mongo.indexOps(ExamAttemptDocument.class)
                .ensureIndex(new Index().on("questions._id", Sort.Direction.ASC));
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
        if (doc.getResultId() != null) {
            ExamResultDocument persisted =
                    mongo.findById(doc.getResultId(), ExamResultDocument.class);
            if (persisted == null) throw new IllegalStateException("Missing practice result");
            ExamResultEntity result =
                    new ExamResultEntity(
                            persisted.id(),
                            persisted.totalScore(),
                            persisted.status(),
                            persisted.gradedAt());
            entity.setResult(
                    new Result(
                            result.status(),
                            result.totalScore(),
                            doc.getScores(),
                            result.gradedAt()));
        }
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

    @Transactional(readOnly = true)
    public ExamAttemptEntity findAttempt(String user, String id) {
        return attempt(
                mongo.findOne(
                        Query.query(Criteria.where("_id").is(id).and("userId").is(user)),
                        ExamAttemptDocument.class));
    }

    @Transactional(readOnly = true)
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

    @Transactional(readOnly = true)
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
        doc.setId(q.id());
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
            String id,
            Instant updatedAt,
            Answer value,
            String status,
            String reviewer,
            Instant now) {
        Criteria criteria =
                Criteria.where("_id")
                        .is(id)
                        .and("updatedAt")
                        .is(updatedAt)
                        .and("status")
                        .ne("APPROVED")
                        .and("generationStatus")
                        .nin("QUEUED", "RUNNING");
        if (updatedAt == null) return false;
        Instant nextUpdatedAt = now.truncatedTo(ChronoUnit.MILLIS);
        if (!nextUpdatedAt.isAfter(updatedAt)) nextUpdatedAt = updatedAt.plusMillis(1);
        Update update =
                new Update()
                        .set("answer", value)
                        .set("status", status)
                        .set("generationStatus", "READY")
                        .set("message", null)
                        .set("reviewedBy", reviewer)
                        .set("reviewedAt", now)
                        .set("updatedAt", nextUpdatedAt)
                        .set("needsRegrade", true);
        if ("PENDING_REVIEW".equals(status)) update.set("source", "MODERATOR");
        return mongo.updateFirst(Query.query(criteria), update, QuestionAnswerDocument.class)
                        .getModifiedCount()
                == 1;
    }

    @Transactional
    public boolean scheduleRegrade() {
        QuestionAnswerDocument answer =
                mongo.findAndModify(
                        Query.query(Criteria.where("needsRegrade").is(true)),
                        new Update().set("needsRegrade", false),
                        FindAndModifyOptions.options().returnNew(true),
                        QuestionAnswerDocument.class);
        if (answer == null) return false;
        mongo.updateMulti(
                Query.query(
                        Criteria.where("questions.id")
                                .is(answer.getId())
                                .and("status")
                                .ne("OFFICIAL")),
                new Update().set("needsRegrade", true),
                ExamAttemptDocument.class);
        return true;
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
                        .set("updatedAt", Instant.now().truncatedTo(ChronoUnit.MILLIS))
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
                                                .and("needsRegrade")
                                                .is(true)
                                                .and("nextProcessAt")
                                                .lte(now))
                                .with(Sort.by("nextProcessAt")),
                        new Update()
                                .set("nextProcessAt", now.plusSeconds(360))
                                .set("needsRegrade", false)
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
                                .set("needsRegrade", false)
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
                        .set("needsRegrade", true)
                        .unset("claimToken"),
                ExamAttemptDocument.class);
        mongo.updateMulti(
                Query.query(
                        Criteria.where("claimToken")
                                .ne(null)
                                .and("status")
                                .in("PROVISIONAL", "WAITING_ANSWERS")
                                .and("nextProcessAt")
                                .lte(now)),
                new Update().set("needsRegrade", true).unset("claimToken"),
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

    @Transactional
    public ExamAttemptEntity finishAttempt(
            String id, String token, Result result, String message, Instant now) {
        Query ownedClaim =
                Query.query(
                        Criteria.where("_id")
                                .is(id)
                                .and("claimToken")
                                .is(token)
                                .and("nextProcessAt")
                                .gt(now));
        ExamAttemptDocument current = mongo.findOne(ownedClaim, ExamAttemptDocument.class);
        if (current == null) return null;
        ExamAttemptEntity previous = attempt(current);
        boolean stale = current.isNeedsRegrade();
        if (result != null && !stale) {
            for (Score score : result.scores()) {
                QuestionAnswerEntity reference = findAnswer(score.questionId());
                if (reference == null
                        || !"READY".equals(reference.getGenerationStatus())
                        || "NEEDS_ATTENTION".equals(reference.getStatus())
                        || !Objects.equals(reference.getAnswer(), score.answer())
                        || score.official() != "APPROVED".equals(reference.getStatus())) {
                    stale = true;
                    break;
                }
            }
        }
        boolean success = result != null && !stale;
        Update update =
                new Update()
                        .set(
                                "status",
                                success
                                        ? result.status()
                                        : previous.getResult() == null
                                                ? "WAITING_ANSWERS"
                                                : previous.getResult().status())
                        .set("message", success ? null : message)
                        .set("needsRegrade", !success)
                        .set("nextProcessAt", success || stale ? now : now.plusSeconds(60))
                        .unset("claimToken");
        if (success) {
            update.set("resultId", id).set("scores", result.scores());
        }
        ExamAttemptDocument saved =
                mongo.findAndModify(
                        ownedClaim,
                        update,
                        FindAndModifyOptions.options().returnNew(true),
                        ExamAttemptDocument.class);
        if (saved == null) return null;
        if (success) {
            mongo.save(
                    new ExamResultDocument(id, result.total(), result.status(), result.gradedAt()));
        }
        return stale ? null : attempt(saved);
    }
}
