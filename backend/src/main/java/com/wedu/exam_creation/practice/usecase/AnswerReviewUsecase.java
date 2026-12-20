package com.wedu.exam_creation.practice.usecase;

import com.wedu.exam_creation.common.dto.exam.response.ExamPracticeSourceDTO.QuestionSource;
import com.wedu.exam_creation.common.exception.ConflictException;
import com.wedu.exam_creation.common.exception.NotFoundException;
import com.wedu.exam_creation.practice.domain.IPracticeRepository;
import com.wedu.exam_creation.practice.domain.PracticeModels.Answer;
import com.wedu.exam_creation.practice.domain.PracticeModels.Question;
import com.wedu.exam_creation.practice.domain.QuestionAnswerEntity;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.AnswerDetail;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.Page;
import com.wedu.exam_creation.question.usecase.QuestionService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AnswerReviewUsecase {
    private final IPracticeRepository repo;
    private final PracticeRules rules;
    private final PracticeUsecase practice;
    private final AnswerContentService contents;
    private final QuestionService questions;

    public AnswerReviewUsecase(
            IPracticeRepository repo,
            PracticeRules rules,
            PracticeUsecase practice,
            AnswerContentService contents,
            QuestionService questions) {
        this.repo = repo;
        this.rules = rules;
        this.practice = practice;
        this.contents = contents;
        this.questions = questions;
    }

    private QuestionAnswerEntity get(String id) {
        QuestionAnswerEntity a = repo.findAnswer(id);
        if (a == null) throw new NotFoundException("Không tìm thấy đáp án");
        return a;
    }

    private Question question(String id) {
        QuestionSource source =
                questions.findPracticeByIds(List.of(id)).stream()
                        .findFirst()
                        .orElseThrow(() -> new NotFoundException("Không tìm thấy câu hỏi"));
        return new Question(
                source.id(),
                source.type(),
                rules.fingerprint(List.of(source.type(), source.question(), source.options())),
                source.question(),
                source.options());
    }

    private AnswerDetail dto(QuestionAnswerEntity a) {
        return new AnswerDetail(
                a.getId(),
                practice.display(question(a.getId())),
                practice.displayAnswer(a.getAnswer()),
                a.getStatus(),
                a.getGenerationStatus(),
                a.getUpdatedAt(),
                a.getReviewedBy(),
                a.getReviewedAt(),
                a.getMessage());
    }

    public Page<AnswerDetail> list(int page) {
        PracticeUsecase.validatePage(page);
        return new Page<>(
                repo.listAnswers(page).stream().map(this::dto).toList(),
                repo.countAnswers(),
                page,
                20);
    }

    public AnswerDetail detail(String id) {
        return dto(get(id));
    }

    public void edit(String id, Instant updatedAt, Answer answer, String reviewer) {
        edit(id, updatedAt, answer, reviewer, new LinkedMultiValueMap<>());
    }

    public void edit(
            String id,
            Instant updatedAt,
            Answer answer,
            String reviewer,
            MultiValueMap<String, MultipartFile> files) {
        QuestionAnswerEntity a = get(id);
        if (updatedAt == null
                || !updatedAt.equals(a.getUpdatedAt())
                || "APPROVED".equals(a.getStatus())
                || "RUNNING".equals(a.getGenerationStatus())
                || "QUEUED".equals(a.getGenerationStatus()))
            throw new ConflictException("Đáp án đã thay đổi hoặc không thể chỉnh sửa");
        List<String> created = new ArrayList<>();
        Answer prepared;
        try {
            prepared = contents.prepareEdit(answer, a.getAnswer(), files, created);
            rules.validateAnswer(question(a.getId()), prepared);
        } catch (RuntimeException failure) {
            contents.cleanup(created);
            throw failure;
        }
        try {
            revise(a, updatedAt, prepared, "PENDING_REVIEW", reviewer);
        } catch (ConflictException conflict) {
            contents.cleanup(created);
            throw conflict;
        }
    }

    public void approve(String id, Instant updatedAt, String reviewer) {
        QuestionAnswerEntity a = get(id);
        rules.validateAnswer(question(a.getId()), a.getAnswer());
        revise(a, updatedAt, a.getAnswer(), "APPROVED", reviewer);
    }

    public void needsAttention(String id, Instant updatedAt, String reviewer) {
        QuestionAnswerEntity a = get(id);
        revise(a, updatedAt, a.getAnswer(), "NEEDS_ATTENTION", reviewer);
    }

    private void revise(
            QuestionAnswerEntity a,
            Instant updatedAt,
            Answer answer,
            String status,
            String reviewer) {
        if (updatedAt == null
                || !repo.reviseAnswer(
                        a.getId(), updatedAt, answer, status, reviewer, Instant.now()))
            throw new ConflictException(
                    "Đáp án đã thay đổi, đã duyệt hoặc AI đang xử lý. Vui lòng tải lại");
    }
}
