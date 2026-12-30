package com.wedu.exam_creation.exam.usecase;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.wedu.exam_creation.chapter.usecase.ChapterService;
import com.wedu.exam_creation.common.dto.chapter.response.ChapterResponseDTO;
import com.wedu.exam_creation.common.dto.draft.response.ChapterDraftDTO;
import com.wedu.exam_creation.common.dto.draft.response.DraftDTO;
import com.wedu.exam_creation.common.dto.draft.response.LessonDraftDTO;
import com.wedu.exam_creation.common.dto.draft.response.MatrixDetailItemDTO;
import com.wedu.exam_creation.common.dto.exam.response.ExamDetailDTO;
import com.wedu.exam_creation.common.dto.exam.response.ExamGeneratedDTO;
import com.wedu.exam_creation.common.dto.exam.response.ExamMatrixDTO;
import com.wedu.exam_creation.common.dto.exam.response.ExamPracticeSourceDTO;
import com.wedu.exam_creation.common.dto.exam.response.ExamQuestionGeneratedDTO;
import com.wedu.exam_creation.common.dto.question.NewQuestionDTO;
import com.wedu.exam_creation.common.dto.question.response.QuestionDTO;
import com.wedu.exam_creation.common.exception.BadRequestException;
import com.wedu.exam_creation.common.exception.InternalServerException;
import com.wedu.exam_creation.common.exception.NotFoundException;
import com.wedu.exam_creation.common.exception.UnprocessableEntityException;
import com.wedu.exam_creation.common.util.MatrixAllocation;
import com.wedu.exam_creation.draft.usecase.DraftService;
import com.wedu.exam_creation.exam.domain.entity.ChapterExamEntity;
import com.wedu.exam_creation.exam.domain.entity.ExamEntity;
import com.wedu.exam_creation.exam.domain.entity.LessonExamEntity;
import com.wedu.exam_creation.exam.domain.entity.QuestionExamEntity;
import com.wedu.exam_creation.exam.domain.repository.IExamRepository;
import com.wedu.exam_creation.exam.dto.mapper.ExamCommonDraftDTOMapper;
import com.wedu.exam_creation.exam.dto.mapper.ExamResponseDTOMapper;
import com.wedu.exam_creation.exam.dto.response.ExamDTO;
import com.wedu.exam_creation.exam.dto.response.ExamGeneratedResponseDTO;
import com.wedu.exam_creation.practice.domain.PracticeModels;
import com.wedu.exam_creation.question.dto.request.ExamMatrixDetailDTO;
import com.wedu.exam_creation.question.usecase.QuestionService;
import com.wedu.exam_creation.storage.service.S3Service;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ExamUsecase {
    private final IExamRepository repo;
    private final QuestionService questionService;
    private final DraftService draftService;
    private final ExamResponseDTOMapper mapperResponseDTO;
    private final ExamCommonDraftDTOMapper examCommonDraftDTOMapper;
    private final ChapterService chapterService;
    private final S3Service s3Service;
    private final ExamPersistenceService persistence;

    public ExamUsecase(
            IExamRepository repo,
            QuestionService questionService,
            DraftService draftService,
            ExamResponseDTOMapper mapperResponseDTO,
            ExamCommonDraftDTOMapper examCommonDraftDTOMapper,
            ChapterService chapterService,
            S3Service s3Service,
            ExamPersistenceService persistence) {
        this.repo = repo;
        this.questionService = questionService;
        this.draftService = draftService;
        this.mapperResponseDTO = mapperResponseDTO;
        this.examCommonDraftDTOMapper = examCommonDraftDTOMapper;
        this.chapterService = chapterService;
        this.s3Service = s3Service;
        this.persistence = persistence;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ExamGeneratedResponseDTO generateExam(String draftId, String userId, String accountType)
            throws JsonProcessingException {
        DraftDTO draft = draftService.getDraft(draftId, userId);
        if (draft.getQuestionsCount() == null
                || draft.getQuestionsCount() < 3
                || !PracticeModels.TYPES.equals(draft.getQuestionTypes())) {
            throw new BadRequestException(
                    "Nháp cũ chưa đủ ba loại câu. Vui lòng tạo lại cấu hình đề");
        }
        if (draft.getQuestionsCount() > 100) {
            throw new BadRequestException("Tối đa 100 lệnh hỏi");
        }

        MatrixAllocation.validateMatrix(
                draft.getChapters(), draft.getQuestionTypes(), draft.getQuestionsCount(), true);

        List<ChapterExamEntity> chaptersExam = new ArrayList<>();

        List<ExamMatrixDetailDTO> examMatrixDetailDTOS = new ArrayList<>();
        for (ChapterDraftDTO chapter : draft.getChapters()) {
            List<LessonDraftDTO> lessonsDTO = chapter.getLessons();
            List<LessonExamEntity> lessonExamEntities =
                    lessonsDTO.stream()
                            .map(examCommonDraftDTOMapper::lessonDraftDTOToLessonExamEntity)
                            .toList();

            chaptersExam.add(
                    new ChapterExamEntity(lessonExamEntities, chapter.getId(), chapter.getName()));

            for (LessonDraftDTO lesson : chapter.getLessons()) {
                for (MatrixDetailItemDTO matrixDetail : lesson.getMatrixDetails()) {
                    if (matrixDetail.getSelectedCount() > 0) {
                        examMatrixDetailDTOS.add(
                                new ExamMatrixDetailDTO(
                                        chapter.getId(),
                                        lesson.getId(),
                                        matrixDetail.getExerciseType(),
                                        matrixDetail.getDifficultyLevel(),
                                        matrixDetail.getLearningOutcome(),
                                        matrixDetail.getQuestionType(),
                                        matrixDetail.getSelectedCount()));
                    }
                }
            }
        }

        List<String> chapterIds = draft.getChapters().stream().map(ChapterDraftDTO::getId).toList();
        List<ChapterResponseDTO> categories = chapterService.getByIds(chapterIds);

        ExamGeneratedDTO examGeneratedResult =
                questionService.generateExamQuestions(
                        accountType, categories, examMatrixDetailDTOS, userId);

        if (examGeneratedResult == null) {
            throw new InternalServerException("Lỗi trong quá trình sinh đề");
        }

        List<ExamQuestionGeneratedDTO> questions = examGeneratedResult.getQuestions();
        validateGeneratedQuestions(examMatrixDetailDTOS, examGeneratedResult, accountType);

        ExamEntity payload =
                new ExamEntity(
                        null,
                        draft.getUserId(),
                        draft.getExamName(),
                        chaptersExam,
                        questions.stream()
                                .map(
                                        q ->
                                                new QuestionExamEntity(
                                                        q.getQuestionType(),
                                                        q.getDifficultyLevel(),
                                                        q.getQuestionIds()))
                                .toList(),
                        Instant.now(),
                        Instant.now());

        String examId = persistence.save(payload, examGeneratedResult.getPendingQuestions());
        questionService.notifyGeneratedQuestions(
                examGeneratedResult.getPendingQuestions().stream()
                        .map(NewQuestionDTO::getId)
                        .toList());
        List<String> errors = examGeneratedResult.getErrors();

        return new ExamGeneratedResponseDTO(examId, errors);
    }

    private record QuestionGroup(String type, String level) {}

    private void validateGeneratedQuestions(
            List<ExamMatrixDetailDTO> details, ExamGeneratedDTO result, String accountType) {
        Map<QuestionGroup, Integer> expected = new HashMap<>();
        for (ExamMatrixDetailDTO detail : details) {
            expected.merge(
                    new QuestionGroup(detail.getQuestionType(), detail.getDifficultyLevel()),
                    detail.getLimit(),
                    Integer::sum);
        }
        Map<QuestionGroup, Integer> actual = new HashMap<>();
        Set<String> ids = new HashSet<>();
        for (ExamQuestionGeneratedDTO group : result.getQuestions()) {
            QuestionGroup key =
                    new QuestionGroup(group.getQuestionType(), group.getDifficultyLevel());
            int count = actual.merge(key, group.getQuestionIds().size(), Integer::sum);
            if (count > expected.getOrDefault(key, 0)) throw invalidGeneration();
            for (String id : group.getQuestionIds()) {
                if (id == null || !ids.add(id)) throw invalidGeneration();
            }
        }
        if (!expected.equals(actual)
                && ("PLUS".equals(accountType) || result.getErrors().isEmpty()))
            throw invalidGeneration();
    }

    private InternalServerException invalidGeneration() {
        return new InternalServerException(
                "Kết quả sinh đề không khớp với phân bổ câu hỏi trong ma trận");
    }

    public List<ExamDTO> getAllUserExams(String userId) {
        List<ExamEntity> examEntities = repo.getAllUserExams(userId);

        return examEntities.stream().map(mapperResponseDTO::convertToExamResponse).toList();
    }

    public ExamDetailDTO getExamById(String userId, String examId) {
        ExamEntity exam = repo.getExamById(userId, examId);

        List<String> questionIds =
                exam.getQuestions().stream()
                        .flatMap(questionExam -> questionExam.getQuestionIds().stream())
                        .toList();

        List<QuestionDTO> questions = questionService.findByIds(questionIds);

        return mapperResponseDTO.convertToExamDetailResponse(exam, questions, s3Service);
    }

    public ExamPracticeSourceDTO getPracticeSource(String userId, String examId) {
        ExamEntity exam = repo.getExamById(userId, examId);
        List<String> ids =
                exam.getQuestions().stream()
                        .flatMap(group -> group.getQuestionIds().stream())
                        .toList();
        List<ExamPracticeSourceDTO.QuestionSource> found;
        try {
            found = questionService.findPracticeByIds(ids);
        } catch (NotFoundException missing) {
            found = List.of();
        }
        return new ExamPracticeSourceDTO(exam.getName(), ids, found);
    }

    public ExamMatrixDTO getExamMatrixById(String userId, String examId) {
        ExamEntity exam = repo.getExamById(userId, examId);
        List<ExamMatrixDTO.MatrixRowDTO> matrix = new ArrayList<>();
        List<ExamMatrixDTO.MatrixDetailRowDTO> details = new ArrayList<>();
        if (exam.getChapters() != null) {
            for (ChapterExamEntity chapter : exam.getChapters()) {
                if (chapter.getLessons() == null) continue;
                for (LessonExamEntity lesson : chapter.getLessons()) {
                    if (lesson.getMatrix() == null
                            || lesson.getMatrixDetails() == null
                            || lesson.getMatrix().isEmpty()
                            || lesson.getMatrixDetails().isEmpty()) {
                        throw new UnprocessableEntityException(
                                "Đề kiểm tra thiếu ma trận hoặc bản đặc tả ma trận đề");
                    }
                    lesson.getMatrix()
                            .forEach(
                                    row ->
                                            matrix.add(
                                                    new ExamMatrixDTO.MatrixRowDTO(
                                                            chapter.getName(),
                                                            lesson.getName(),
                                                            row.getQuestionType(),
                                                            row.getDifficultyLevel(),
                                                            row.getSelectedCount())));
                    lesson.getMatrixDetails()
                            .forEach(
                                    row ->
                                            details.add(
                                                    new ExamMatrixDTO.MatrixDetailRowDTO(
                                                            chapter.getName(),
                                                            lesson.getName(),
                                                            row.getQuestionType(),
                                                            row.getDifficultyLevel(),
                                                            row.getSelectedCount(),
                                                            row.getExerciseType(),
                                                            row.getLearningOutcome())));
                }
            }
        }
        if (matrix.isEmpty() || details.isEmpty()) {
            throw new UnprocessableEntityException(
                    "Đề kiểm tra thiếu ma trận hoặc bản đặc tả ma trận đề");
        }
        return new ExamMatrixDTO(exam.getName(), matrix, details);
    }

    public List<ExamDTO> getRecentExams(String userId) {
        List<ExamEntity> examEntities = repo.getRecentExams(userId);
        return examEntities.stream().map(mapperResponseDTO::convertToExamResponse).toList();
    }

    public boolean deleteExam(String userId, String examId) {
        boolean deleteResult = repo.deleteExam(userId, examId);

        if (!deleteResult) {
            throw new NotFoundException("Không tìm thấy đề kiểm tra để xóa");
        }
        return true;
    }
}
