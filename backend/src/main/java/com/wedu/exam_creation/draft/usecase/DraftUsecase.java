package com.wedu.exam_creation.draft.usecase;

import com.wedu.exam_creation.chapter.usecase.ChapterService;
import com.wedu.exam_creation.common.domain.entity.MatrixItemEntity;
import com.wedu.exam_creation.common.dto.chapter.response.ChapterResponseDTO;
import com.wedu.exam_creation.common.dto.draft.response.ChapterDraftDTO;
import com.wedu.exam_creation.common.dto.draft.response.DraftDTO;
import com.wedu.exam_creation.common.dto.draft.response.LessonDraftDTO;
import com.wedu.exam_creation.common.exception.BadRequestException;
import com.wedu.exam_creation.common.exception.NotFoundException;
import com.wedu.exam_creation.draft.domain.entity.DraftEntity;
import com.wedu.exam_creation.draft.domain.payload.UpdateChaptersPayload;
import com.wedu.exam_creation.draft.domain.payload.UpdateLessonsPayload;
import com.wedu.exam_creation.draft.domain.payload.UpdateMatrixDetailsPayload;
import com.wedu.exam_creation.draft.domain.payload.UpdateMatrixPayload;
import com.wedu.exam_creation.draft.domain.payload.UpdateParam;
import com.wedu.exam_creation.draft.domain.repository.IDraftRepository;
import com.wedu.exam_creation.draft.dto.mapper.DraftDTOMapper;
import com.wedu.exam_creation.draft.dto.request.CreateDraftDTO;
import com.wedu.exam_creation.draft.dto.request.UpdateDraftDTO;
import com.wedu.exam_creation.draft.usecase.util.DraftUtil;
import com.wedu.exam_creation.practice.domain.PracticeModels;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class DraftUsecase {
    private final IDraftRepository repo;
    private final ChapterService chapterService;
    private final DraftDTOMapper mapper;
    private final DraftUtil util;

    public DraftUsecase(
            IDraftRepository repo,
            ChapterService chapterService,
            DraftDTOMapper mapper,
            DraftUtil util) {
        this.repo = repo;
        this.chapterService = chapterService;
        this.mapper = mapper;
        this.util = util;
    }

    public String createDraft(CreateDraftDTO payload, String userId) {
        if (payload == null
                || payload.getQuestionsCount() == null
                || payload.getQuestionsCount() < 3
                || payload.getExamName() == null
                || payload.getExamName().isBlank()) {
            throw new BadRequestException("Cần tên đề và ít nhất 3 lệnh hỏi");
        }
        if (payload.getQuestionsCount() > 100) {
            throw new BadRequestException("Tối đa 100 lệnh hỏi");
        }
        DraftEntity payloadDomain =
                new DraftEntity(
                        null,
                        userId,
                        payload.getExamName(),
                        payload.getQuestionsCount(),
                        PracticeModels.TYPES,
                        new ArrayList<>(),
                        Instant.now(),
                        Instant.now());
        return repo.createDraft(payloadDomain);
    }

    public DraftDTO getDraft(String draftId, String userId) {
        DraftEntity draft = repo.getDraft(draftId, userId);
        return mapper.toDTO(draft);
    }

    public boolean updateChapters(String draftId, UpdateDraftDTO payload, String userId) {
        UpdateChaptersPayload payloadDomain =
                new UpdateChaptersPayload(
                        draftId,
                        userId,
                        payload.getAdd().stream()
                                .map(item -> new UpdateParam(item.getId(), item.getName()))
                                .toList(),
                        payload.getDel());

        return repo.updateChapters(payloadDomain);
    }

    public boolean updateLessons(
            String draftId, String chapterId, UpdateDraftDTO payload, String userId) {
        UpdateLessonsPayload payloadDomain =
                new UpdateLessonsPayload(
                        draftId,
                        userId,
                        chapterId,
                        payload.getAdd().stream()
                                .map(item -> new UpdateParam(item.getId(), item.getName()))
                                .toList(),
                        payload.getDel());

        return repo.updateLessons(payloadDomain);
    }

    public boolean generateMatrix(String draftId, String userId) {
        DraftDTO draft = getDraft(draftId, userId);

        List<ChapterDraftDTO> newDraftChapters = new ArrayList<>(draft.getChapters());
        util.generateMatrix(newDraftChapters, draft.getQuestionTypes(), draft.getQuestionsCount());

        List<UpdateMatrixPayload> payload = new ArrayList<>();
        for (ChapterDraftDTO chapter : newDraftChapters) {
            for (LessonDraftDTO lesson : chapter.getLessons()) {
                payload.add(
                        new UpdateMatrixPayload(
                                draftId,
                                userId,
                                chapter.getId(),
                                lesson.getId(),
                                lesson.getMatrix().stream()
                                        .map(
                                                m ->
                                                        new MatrixItemEntity(
                                                                m.getQuestionType(),
                                                                m.getDifficultyLevel(),
                                                                m.getSelectedCount()))
                                        .toList()));
            }
        }

        return repo.updateMatrix(payload);
    }

    public boolean generateMatrixDetails(String draftId, String userId) {
        DraftDTO draft = getDraft(draftId, userId);

        List<String> chapterIds = draft.getChapters().stream().map(ChapterDraftDTO::getId).toList();
        List<ChapterResponseDTO> categories = chapterService.getByIds(chapterIds);
        util.validateMatrix(draft, false);

        List<LessonDraftDTO> allDraftLessons = new ArrayList<>();
        for (ChapterDraftDTO chapter : draft.getChapters()) {
            for (LessonDraftDTO lesson : chapter.getLessons()) {
                allDraftLessons.add(
                        new LessonDraftDTO(
                                lesson.getId(),
                                lesson.getName(),
                                lesson.getMatrix(),
                                lesson.getMatrixDetails()));
            }
        }

        util.generateMatrixDetails(categories, allDraftLessons);

        List<UpdateMatrixDetailsPayload> payload = new ArrayList<>();

        for (ChapterDraftDTO chapter : draft.getChapters()) {
            for (LessonDraftDTO lesson : chapter.getLessons()) {
                allDraftLessons.stream()
                        .filter(l -> l.getId().equals(lesson.getId()))
                        .findFirst()
                        .ifPresent(l -> lesson.setMatrixDetails(l.getMatrixDetails()));

                if (lesson.getMatrixDetails() != null && !lesson.getMatrixDetails().isEmpty()) {
                    payload.add(
                            new UpdateMatrixDetailsPayload(
                                    draft.getId(),
                                    userId,
                                    chapter.getId(),
                                    lesson.getId(),
                                    lesson.getMatrixDetails().stream()
                                            .map(mapper::detailDTOToEntity)
                                            .toList()));
                }
            }
        }
        util.validateMatrix(draft, true);
        return repo.updateMatrixDetails(payload);
    }

    public List<DraftDTO> getRecentDraft(String userId) {
        List<DraftEntity> draftEntities = repo.getRecentDraft(userId);
        return draftEntities.stream().map(mapper::toDTO).toList();
    }

    public List<DraftDTO> getAllUserDrafts(String userId) {
        List<DraftEntity> draftEntities = repo.getAllUserDrafts(userId);
        return draftEntities.stream().map(mapper::toDTO).toList();
    }

    public boolean deleteDraft(String draftId, String userId) {
        boolean deleteResult = repo.deleteDraft(draftId, userId);

        if (!deleteResult) {
            throw new NotFoundException("Không tìm thấy đề kiểm tra để xóa");
        }
        return true;
    }
}
