package com.wedu.exam_creation.practice.usecase;

import com.wedu.exam_creation.common.dto.exam.response.ExamPracticeSourceDTO;
import com.wedu.exam_creation.common.dto.exam.response.ExamPracticeSourceDTO.QuestionSource;
import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import com.wedu.exam_creation.common.dto.question.response.VariablesDTO;
import com.wedu.exam_creation.common.dto.user.response.CommonUserResponseAllDTO;
import com.wedu.exam_creation.common.exception.BadRequestException;
import com.wedu.exam_creation.common.exception.ConflictException;
import com.wedu.exam_creation.common.exception.ForbiddenException;
import com.wedu.exam_creation.common.exception.InternalServerException;
import com.wedu.exam_creation.common.exception.NotFoundException;
import com.wedu.exam_creation.exam.usecase.ExamService;
import com.wedu.exam_creation.practice.domain.ExamAttemptEntity;
import com.wedu.exam_creation.practice.domain.IPracticeRepository;
import com.wedu.exam_creation.practice.domain.PracticeModels;
import com.wedu.exam_creation.practice.domain.PracticeModels.Answer;
import com.wedu.exam_creation.practice.domain.PracticeModels.Question;
import com.wedu.exam_creation.practice.domain.PracticeModels.Result;
import com.wedu.exam_creation.practice.domain.PracticeModels.Score;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.AttemptDetail;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.AttemptSummary;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.Page;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.Prepared;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.Submission;
import com.wedu.exam_creation.storage.service.S3Service;
import com.wedu.exam_creation.user.usecase.UserService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PracticeUsecase {
    private final IPracticeRepository repo;
    private final ExamService exams;
    private final UserService users;
    private final PracticeRules rules;
    private final S3Service storage;
    private final PracticeSubmissionService submissions;
    private final AnswerContentService contents;

    public PracticeUsecase(
            IPracticeRepository repo,
            ExamService exams,
            UserService users,
            PracticeRules rules,
            S3Service storage,
            PracticeSubmissionService submissions,
            AnswerContentService contents) {
        this.repo = repo;
        this.exams = exams;
        this.users = users;
        this.rules = rules;
        this.storage = storage;
        this.submissions = submissions;
        this.contents = contents;
    }

    public static void validatePage(int page) {
        if (page < 0 || page > 100000) throw new BadRequestException("Trang không hợp lệ");
    }

    private boolean plus(String userId) {
        CommonUserResponseAllDTO user = users.findById(userId);
        return user != null
                && Boolean.TRUE.equals(user.getIsActive())
                && "ROLE_TEACHER".equals(user.getRole())
                && "PLUS".equals(user.getAccountType())
                && (user.getPlusExpiresAt() == null
                        || user.getPlusExpiresAt().isAfter(Instant.now()));
    }

    private void requirePlus(String userId) {
        if (!plus(userId))
            throw new ForbiddenException("Chỉ giáo viên PLUS còn hiệu lực được làm và nộp bài");
    }

    private Prepared load(String userId, String examId) {
        ExamPracticeSourceDTO exam = exams.getPracticeSource(userId, examId);
        List<String> ids = exam.questionIds();
        Map<String, QuestionSource> byId = new HashMap<>();
        exam.questions().forEach(q -> byId.put(q.id(), q));
        List<Question> snapshot = new ArrayList<>();
        List<String> reasons = new ArrayList<>();
        int unapproved = 0;
        for (String id : ids) {
            QuestionSource q = byId.get(id);
            if (q == null) {
                reasons.add("Có câu hỏi không còn tồn tại");
                continue;
            }
            if (!"APPROVED".equals(q.status())) unapproved++;
            if (q.question() == null
                    || q.type() == null
                    || q.question().getTemplate() == null
                    || q.question().getTemplate().isBlank()
                    || q.options() == null
                    || q.options().stream()
                            .anyMatch(
                                    option ->
                                            option == null
                                                    || option.getTemplate() == null
                                                    || option.getTemplate().isBlank())
                    || (!"Trả lời ngắn".equals(q.type()) && q.options().isEmpty())) {
                reasons.add("Có câu hỏi thiếu nội dung hoặc phương án");
                continue;
            }
            String version = rules.fingerprint(List.of(q.type(), q.question(), q.options()));
            snapshot.add(new Question(q.id(), q.type(), version, q.question(), q.options()));
        }
        if (unapproved > 0)
            reasons.add(
                    "Đề có "
                            + unapproved
                            + " câu hỏi chưa được xác nhận; chưa thể làm bài hoặc tạo đáp án cho các câu này.");
        if (ids.size() != new HashSet<>(ids).size()) reasons.add("Đề có câu hỏi trùng lặp");
        if (!snapshot.stream()
                .map(Question::type)
                .collect(Collectors.toSet())
                .equals(new HashSet<>(PracticeModels.TYPES)))
            reasons.add("Đề phải có đủ ba loại: Nhiều lựa chọn, Đúng sai và Trả lời ngắn");
        snapshot.sort(
                Comparator.comparingInt((Question q) -> PracticeModels.TYPES.indexOf(q.type()))
                        .thenComparing(Question::id));
        return new Prepared(
                examId,
                exam.name(),
                rules.fingerprint(snapshot),
                snapshot,
                reasons.stream().distinct().toList());
    }

    public Prepared prepare(String userId, String examId) {
        Prepared raw = load(userId, examId);
        List<String> reasons = new ArrayList<>(raw.reasons());
        if (!plus(userId)) reasons.add("Tính năng làm đề dành cho giáo viên PLUS");
        return new Prepared(
                examId,
                raw.name(),
                raw.version(),
                raw.questions().stream().map(this::display).toList(),
                reasons);
    }

    private ContentDTO displayContent(ContentDTO content) {
        VariablesDTO original = content.getVariables();
        Map<String, String> images = new HashMap<>();
        if (original != null && original.getImage() != null)
            original.getImage()
                    .forEach((key, value) -> images.put(key, storage.generatePresignedUrl(value)));
        return new ContentDTO(
                content.getTemplate(),
                new VariablesDTO(
                        original == null || original.getMath() == null
                                ? Map.of()
                                : original.getMath(),
                        images));
    }

    public Question display(Question q) {
        return new Question(
                q.id(),
                q.type(),
                q.version(),
                displayContent(q.question()),
                q.options().stream().map(this::displayContent).toList());
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public AttemptDetail submit(String userId, String examId, Submission input) {
        requirePlus(userId);
        if (input == null
                || input.idempotencyKey() == null
                || !input.idempotencyKey().matches("[a-zA-Z0-9-]{16,80}")
                || input.responses() == null)
            throw new BadRequestException("Dữ liệu nộp bài không hợp lệ");
        String hash = rules.fingerprint(List.of(examId, input));
        ExamAttemptEntity previous = repo.findSubmission(userId, input.idempotencyKey());
        if (previous != null)
            return toDetail(submissions.complete(sameSubmission(previous, hash), true));
        Prepared prepared = load(userId, examId);
        if (!prepared.reasons().isEmpty())
            throw new ConflictException(String.join(". ", prepared.reasons()));
        if (!prepared.version().equals(input.version()))
            throw new ConflictException(
                    "Nội dung đề đã thay đổi. Vui lòng tải lại đề trước khi nộp");
        rules.validateResponses(prepared.questions(), input.responses());
        ExamAttemptEntity entity = new ExamAttemptEntity();
        entity.setId(UUID.randomUUID().toString());
        entity.setUserId(userId);
        entity.setExamId(examId);
        entity.setExamName(prepared.name());
        entity.setSubmissionKey(input.idempotencyKey());
        entity.setSubmissionHash(hash);
        entity.setQuestions(prepared.questions());
        entity.setResponses(input.responses());
        entity.setSubmittedAt(Instant.now());
        entity.setStatus("PROCESSING");
        entity.setNextProcessAt(Instant.now().plusSeconds(360));
        return toDetail(
                submissions.complete(sameSubmission(repo.insertAttempt(entity), hash), false));
    }

    private ExamAttemptEntity sameSubmission(ExamAttemptEntity attempt, String hash) {
        if (attempt == null) throw new InternalServerException("Chưa thể đọc lại bài đã nộp");
        if (!hash.equals(attempt.getSubmissionHash()))
            throw new ConflictException("Khóa nộp bài đã được dùng cho nội dung khác");
        return attempt;
    }

    private ExamAttemptEntity owned(String userId, String id) {
        ExamAttemptEntity attempt = repo.findAttempt(userId, id);
        if (attempt == null) throw new NotFoundException("Không tìm thấy lượt làm bài");
        return attempt;
    }

    public AttemptDetail detail(String userId, String id) {
        return toDetail(owned(userId, id));
    }

    public Answer displayAnswer(Answer answer) {
        return contents.display(answer);
    }

    private Result displayResult(Result result) {
        if (result == null) return null;
        return new Result(
                result.status(),
                result.total(),
                result.scores().stream()
                        .map(
                                score ->
                                        new Score(
                                                score.questionId(),
                                                score.earned(),
                                                score.maximum(),
                                                score.official(),
                                                displayAnswer(score.answer())))
                        .toList(),
                result.gradedAt());
    }

    private AttemptDetail toDetail(ExamAttemptEntity a) {
        return new AttemptDetail(
                a.getId(),
                a.getExamId(),
                a.getExamName(),
                a.getSubmittedAt(),
                a.getQuestions().stream().map(this::display).toList(),
                a.getResponses(),
                a.getStatus(),
                displayResult(a.getResult()),
                a.getMessage());
    }

    public Page<AttemptSummary> history(String userId, String examId, int page) {
        validatePage(page);
        return new Page<>(
                repo.listAttempts(userId, examId, page).stream()
                        .map(
                                a ->
                                        new AttemptSummary(
                                                a.getId(),
                                                a.getExamId(),
                                                a.getExamName(),
                                                a.getSubmittedAt(),
                                                a.getStatus(),
                                                a.getResult() == null
                                                        ? null
                                                        : a.getResult().total()))
                        .toList(),
                repo.countAttempts(userId, examId),
                page,
                20);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public AttemptDetail retry(String userId, String id) {
        requirePlus(userId);
        ExamAttemptEntity a = owned(userId, id);
        return toDetail(submissions.complete(a, true));
    }
}
