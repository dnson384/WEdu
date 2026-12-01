package com.wedu.exam_creation.practice.usecase;

import com.wedu.exam_creation.common.exception.*;
import com.wedu.exam_creation.practice.domain.*;
import com.wedu.exam_creation.practice.domain.PracticeModels.Answer;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.*;
import java.time.Instant;
import org.springframework.stereotype.Service;

@Service
public class AnswerReviewUsecase {
    private final IPracticeRepository repo;
    private final PracticeRules rules;
    private final PracticeUsecase practice;
    private final AnswerContentService contents;

    public AnswerReviewUsecase(
            IPracticeRepository repo,
            PracticeRules rules,
            PracticeUsecase practice,
            AnswerContentService contents) {
        this.repo = repo;
        this.rules = rules;
        this.practice = practice;
        this.contents = contents;
    }

    private QuestionAnswerEntity get(String id) {
        QuestionAnswerEntity a = repo.findAnswer(id);
        if (a == null) throw new NotFoundException("Không tìm thấy đáp án");
        return a;
    }

    private AnswerDetail dto(QuestionAnswerEntity a) {
        return new AnswerDetail(
                a.getId(),
                practice.display(a.getQuestion()),
                practice.displayAnswer(a.getAnswer()),
                a.getStatus(),
                a.getGenerationStatus(),
                a.getRevision(),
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

    public void edit(String id, long revision, Answer answer, String reviewer) {
        edit(id, revision, answer, reviewer, new org.springframework.util.LinkedMultiValueMap<>());
    }

    public void edit(
            String id,
            long revision,
            Answer answer,
            String reviewer,
            org.springframework.util.MultiValueMap<
                            String, org.springframework.web.multipart.MultipartFile>
                    files) {
        QuestionAnswerEntity a = get(id);
        if (revision < 0
                || a.getRevision() != revision
                || "APPROVED".equals(a.getStatus())
                || "RUNNING".equals(a.getGenerationStatus())
                || "QUEUED".equals(a.getGenerationStatus()))
            throw new ConflictException("Đáp án đã thay đổi hoặc không thể chỉnh sửa");
        java.util.List<String> created = new java.util.ArrayList<>();
        Answer prepared;
        try {
            prepared = contents.prepareEdit(answer, a.getAnswer(), files, created);
            rules.validateAnswer(a.getQuestion(), prepared);
        } catch (RuntimeException failure) {
            contents.cleanup(created);
            throw failure;
        }
        try {
            revise(a, revision, prepared, "PENDING_REVIEW", reviewer);
        } catch (ConflictException conflict) {
            contents.cleanup(created);
            throw conflict;
        }
    }

    public void approve(String id, long revision, String reviewer) {
        QuestionAnswerEntity a = get(id);
        rules.validateAnswer(a.getQuestion(), a.getAnswer());
        revise(a, revision, a.getAnswer(), "APPROVED", reviewer);
    }

    public void needsAttention(String id, long revision, String reviewer) {
        QuestionAnswerEntity a = get(id);
        revise(a, revision, a.getAnswer(), "NEEDS_ATTENTION", reviewer);
    }

    private void revise(
            QuestionAnswerEntity a, long revision, Answer answer, String status, String reviewer) {
        if (revision < 0
                || !repo.reviseAnswer(a.getId(), revision, answer, status, reviewer, Instant.now()))
            throw new ConflictException(
                    "Đáp án đã thay đổi, đã duyệt hoặc AI đang xử lý. Vui lòng tải lại");
    }
}
