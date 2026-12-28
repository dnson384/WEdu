package com.wedu.exam_creation.question.usecase;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.wedu.exam_creation.ai.domain.entity.AiUsageEntity;
import com.wedu.exam_creation.ai.dto.AiAgentGenerationResultDTO;
import com.wedu.exam_creation.ai.dto.AiAgentUsageDTO;
import com.wedu.exam_creation.ai.properties.DeepSeekProperties;
import com.wedu.exam_creation.ai.usecase.AiAgentQuestionGenerationAdapter;
import com.wedu.exam_creation.ai.usecase.AiUsageService;
import com.wedu.exam_creation.common.dto.ai.request.GenerateQuestionRequestDTO;
import com.wedu.exam_creation.common.dto.ai.response.AIQuestionResponseDTO;
import com.wedu.exam_creation.common.dto.chapter.response.ChapterResponseDTO;
import com.wedu.exam_creation.common.dto.chapter.response.LessonDataResponseDTO;
import com.wedu.exam_creation.common.dto.exam.response.ExamGeneratedDTO;
import com.wedu.exam_creation.common.dto.exam.response.ExamPracticeSourceDTO;
import com.wedu.exam_creation.common.dto.exam.response.ExamQuestionGeneratedDTO;
import com.wedu.exam_creation.common.dto.question.NewQuestionDTO;
import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import com.wedu.exam_creation.common.dto.question.response.PendingQuestionDTO;
import com.wedu.exam_creation.common.dto.question.response.PendingQuestionPageDTO;
import com.wedu.exam_creation.common.dto.question.response.QuestionDTO;
import com.wedu.exam_creation.common.dto.question.response.QuestionReviewStateDTO;
import com.wedu.exam_creation.common.dto.user.response.CommonUserResponseAllDTO;
import com.wedu.exam_creation.common.exception.AIGenerationException;
import com.wedu.exam_creation.common.exception.ConflictException;
import com.wedu.exam_creation.common.exception.InternalServerException;
import com.wedu.exam_creation.notification.telegram.TelegramNotificationService;
import com.wedu.exam_creation.question.domain.entity.QuestionEntity;
import com.wedu.exam_creation.question.domain.repository.IQuestionRepository;
import com.wedu.exam_creation.question.dto.mapper.QuestionDTOMapper;
import com.wedu.exam_creation.question.dto.request.ExamMatrixDetailDTO;
import com.wedu.exam_creation.questionReview.usecase.QuestionReviewService;
import com.wedu.exam_creation.user.usecase.UserService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
public class QuestionService {
    private final IQuestionRepository repo;
    private final QuestionDTOMapper mapper;
    private final AiAgentQuestionGenerationAdapter aiAgentQuestionGenerationAdapter;
    private final AiUsageService aiUsageService;
    private final DeepSeekProperties deepSeekProperties;
    private final TelegramNotificationService telegramNotificationService;
    private final QuestionReviewService questionReviewService;
    @Autowired private UserService users;

    public QuestionService(
            IQuestionRepository repo,
            QuestionDTOMapper mapper,
            AiAgentQuestionGenerationAdapter aiAgentQuestionGenerationAdapter,
            AiUsageService aiUsageService,
            DeepSeekProperties deepSeekProperties,
            TelegramNotificationService telegramNotificationService,
            QuestionReviewService questionReviewService) {
        this.repo = repo;
        this.mapper = mapper;
        this.aiAgentQuestionGenerationAdapter = aiAgentQuestionGenerationAdapter;
        this.aiUsageService = aiUsageService;
        this.deepSeekProperties = deepSeekProperties;
        this.telegramNotificationService = telegramNotificationService;
        this.questionReviewService = questionReviewService;
    }

    public List<String> insertFromDocx(List<NewQuestionDTO> questions) {
        return insert(questions, "APPROVED");
    }

    public PendingQuestionPageDTO findPending(
            int page,
            String search,
            String questionType,
            List<String> chapterIds,
            List<String> lessonIds) {
        long total = repo.countPending(search, questionType, chapterIds, lessonIds);

        List<QuestionEntity> questions =
                repo.findPending(page, search, questionType, chapterIds, lessonIds);

        Map<String, QuestionReviewStateDTO> reviews =
                questionReviewService.states(
                        questions.stream().map(QuestionEntity::getId).toList());

        return new PendingQuestionPageDTO(
                questions.stream()
                        .map(
                                entity -> {
                                    PendingQuestionDTO dto = mapper.entityToPendingDTO(entity);
                                    attachReview(dto, reviews.get(entity.getId()));
                                    return dto;
                                })
                        .toList(),
                page,
                10,
                total,
                (total + 9) / 10);
    }

    public PendingQuestionDTO getPendingForEdit(String id) {
        QuestionEntity entity = repo.findById(id);

        if (!"PENDING_REVIEW".equals(entity.getStatus())) {
            throw new ConflictException("Câu hỏi không còn chờ duyệt. Vui lòng tải lại danh sách");
        }

        PendingQuestionDTO dto = mapper.entityToPendingDTO(entity);
        attachReview(dto, questionReviewService.state(id));
        return dto;
    }

    private void attachReview(PendingQuestionDTO dto, QuestionReviewStateDTO review) {
        if (review == null) return;

        dto.setReviewRevision(review.getRevision());
        dto.setRegenerationCount(review.getRegenerationCount());
        dto.setLatestRegeneratedQuestion(review.getLatestQuestion());
    }

    public void commitPendingReview(
            String id, String status, QuestionDTO candidate, Instant version) {
        if (!repo.updatePendingState(
                id,
                status,
                candidate == null ? null : mapper.contentDTOToEntity(candidate.getQuestion()),
                candidate == null
                        ? null
                        : candidate.getOptions().stream().map(mapper::contentDTOToEntity).toList(),
                version)) {
            throw new ConflictException("Câu hỏi đã thay đổi. Vui lòng tải lại danh sách");
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void updatePendingContent(
            String id,
            ContentDTO question,
            List<ContentDTO> options,
            Instant expectedUpdatedAt,
            long reviewRevision) {
        PendingQuestionDTO current = getPendingForEdit(id);
        if (!Objects.equals(current.getUpdatedAt(), expectedUpdatedAt)
                || current.getReviewRevision() != reviewRevision) {
            throw new ConflictException("Câu hỏi đã thay đổi. Vui lòng tải lại danh sách");
        }

        QuestionDTO candidate = current.getLatestRegeneratedQuestion();
        if (candidate == null) {
            updatePendingContent(id, question, options, expectedUpdatedAt);
        } else {
            candidate.setQuestion(question);
            candidate.setOptions(options);
            commitPendingReview(id, "PENDING_REVIEW", null, expectedUpdatedAt);
            questionReviewService.saveCandidate(id, candidate, reviewRevision, false);
        }
    }

    public void updatePendingContent(
            String id, ContentDTO question, List<ContentDTO> options, Instant expectedUpdatedAt) {
        if (!repo.updatePendingContent(
                id,
                mapper.contentDTOToEntity(question),
                options.stream().map(mapper::contentDTOToEntity).toList(),
                expectedUpdatedAt)) {
            throw new ConflictException(
                    "Câu hỏi đã thay đổi. Vui lòng tải lại danh sách trước khi chỉnh sửa");
        }
    }

    private List<String> insert(List<NewQuestionDTO> questions, String status) {
        List<QuestionEntity> newQuestionsEntity =
                questions.stream()
                        .map(
                                question -> {
                                    QuestionEntity entity = mapper.newQuestionDTOToEntity(question);
                                    entity.setStatus(status);
                                    return entity;
                                })
                        .toList();
        return repo.saveQuestions(newQuestionsEntity);
    }

    public List<QuestionDTO> findByIds(List<String> ids) {
        List<QuestionEntity> questions = repo.findByIds(ids);
        return questions.stream().map(mapper::entityToCommonDTO).toList();
    }

    public List<ExamPracticeSourceDTO.QuestionSource> findPracticeByIds(List<String> ids) {
        List<QuestionEntity> found = repo.findByIds(ids);
        return found.stream()
                .map(
                        entity -> {
                            QuestionDTO dto = mapper.entityToCommonDTO(entity);
                            return new ExamPracticeSourceDTO.QuestionSource(
                                    dto.getId(),
                                    dto.getQuestionType(),
                                    entity.getStatus(),
                                    dto.getQuestion(),
                                    dto.getOptions());
                        })
                .toList();
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ExamGeneratedDTO generateExamQuestions(
            String accountType,
            List<ChapterResponseDTO> categories,
            List<ExamMatrixDetailDTO> matrixDetails)
            throws JsonProcessingException {
        return generateExamQuestions(accountType, categories, matrixDetails, null);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ExamGeneratedDTO generateExamQuestions(
            String accountType,
            List<ChapterResponseDTO> categories,
            List<ExamMatrixDetailDTO> matrixDetails,
            String userId)
            throws JsonProcessingException {
        List<String> errors = new ArrayList<>();
        List<NewQuestionDTO> pendingQuestions = new ArrayList<>();

        List<GenerateQuestionRequestDTO> aiRequests = new ArrayList<>();

        // Tạo mảng lessonId không trùng id
        List<String> uniqueLessonIds =
                matrixDetails.stream().map(ExamMatrixDetailDTO::getLessonId).distinct().toList();

        if (uniqueLessonIds.isEmpty()) {
            return null;
        }

        // Lấy toàn bộ câu hỏi
        List<QuestionEntity> allQuestionsInLessons = repo.findByLessonIds(uniqueLessonIds);

        // Tạo pool chứa các câu hỏi có thể dùng
        List<QuestionEntity> availablePool = new ArrayList<>(allQuestionsInLessons);

        Map<String, ExamQuestionGeneratedDTO> groupedResult = new LinkedHashMap<>();

        for (ExamMatrixDetailDTO detail : matrixDetails) {
            if (detail.getLimit() <= 0) {
                continue;
            }

            // Lọc câu hỏi khớp với điều kiện
            List<QuestionEntity> matchingQuestions =
                    availablePool.stream().filter(q -> matchesConfig(q, detail)).toList();

            List<QuestionEntity> shuffledMatches = new ArrayList<>(matchingQuestions);
            Collections.shuffle(shuffledMatches);

            // Lấy lượng câu hỏi cần thiết (nếu thiếu thì lấy tối đa số đang có)
            int takeCount = Math.min(detail.getLimit(), shuffledMatches.size());
            List<QuestionEntity> selectedQuestions = shuffledMatches.subList(0, takeCount);

            // Tính toán và ghi nhận số lượng thiếu cho cặp này
            ChapterResponseDTO curChapter =
                    categories.stream()
                            .filter(cate -> cate.getId().equals(detail.getChapterId()))
                            .findFirst()
                            .orElse(null);

            if (curChapter == null) {
                continue;
            }

            LessonDataResponseDTO curLesson =
                    curChapter.getLessons().stream()
                            .filter(l -> l.getId().equals(detail.getLessonId()))
                            .findFirst()
                            .orElse(null);

            if (curLesson == null) {
                continue;
            }

            // Thiếu cầu hỏi
            int missingCount = detail.getLimit() - takeCount;
            if (missingCount > 0) {
                String errorMsg =
                        String.format(
                                "Thiếu %d câu hỏi | Chương: %s | Bài: %s | Loại: %s | Mức độ: %s | YCCĐ: %s",
                                missingCount,
                                curChapter.getName(),
                                curLesson.getName(),
                                detail.getQuestionType(),
                                detail.getDifficultyLevel(),
                                detail.getLearningOutcome());
                errors.add(errorMsg);

                GenerateQuestionRequestDTO requestDTO =
                        new GenerateQuestionRequestDTO(
                                missingCount,
                                curChapter.getId(),
                                curChapter.getName(),
                                curLesson.getId(),
                                curLesson.getName(),
                                detail.getExerciseType(),
                                detail.getQuestionType(),
                                detail.getDifficultyLevel(),
                                detail.getLearningOutcome(),
                                List.of());

                // Tách câu cùng cấu hình từ snapshot ban đầu, kể cả câu đã chọn vào đề
                List<QuestionEntity> duplicateConfigQuestions =
                        findQuestionsWithSameConfig(allQuestionsInLessons, requestDTO);
                requestDTO.setExistingQuestions(
                        duplicateConfigQuestions.stream().map(mapper::entityToCommonDTO).toList());

                aiRequests.add(requestDTO);
            }

            if (!selectedQuestions.isEmpty()) {
                // QUAN TRỌNG: Xóa các câu đã chọn khỏi pool để không bị bốc trùng ở vòng lặp sau
                availablePool.removeAll(selectedQuestions);

                List<String> selectedIds =
                        selectedQuestions.stream().map(QuestionEntity::getId).toList();

                String groupKey = detail.getQuestionType() + "_" + detail.getDifficultyLevel();

                // Gom nhóm
                ExamQuestionGeneratedDTO group =
                        groupedResult.computeIfAbsent(
                                groupKey,
                                k ->
                                        new ExamQuestionGeneratedDTO(
                                                detail.getQuestionType(),
                                                detail.getDifficultyLevel(),
                                                new ArrayList<>()));

                group.getQuestionIds().addAll(selectedIds);
            }
        }

        // Gọi AI Generate câu hỏi nếu là tài khoản plus
        if (accountType.equals("PLUS") && !aiRequests.isEmpty()) {
            if (userId != null) {
                CommonUserResponseAllDTO user = users.findById(userId);
                if (user == null
                        || !"PLUS".equals(user.getAccountType())
                        || !Boolean.TRUE.equals(user.getIsActive())) {
                    throw new ConflictException(
                            "Quyền PLUS không còn hiệu lực. Vui lòng tải lại tài khoản.");
                }
            }
            List<AIQuestionResponseDTO> generatedQuestions = generateQuestionsViaAgent(aiRequests);
            validateGeneratedQuestions(aiRequests, generatedQuestions);

            List<NewQuestionDTO> aiQuestions = toNewQuestionDTO(generatedQuestions);
            aiQuestions.forEach(question -> question.setId(new ObjectId().toHexString()));
            pendingQuestions.addAll(aiQuestions);
            List<String> newQuestionIds = aiQuestions.stream().map(NewQuestionDTO::getId).toList();

            int cursor = 0;
            for (GenerateQuestionRequestDTO request : aiRequests) {
                int count = request.getNumberOfQuestions();
                List<String> idsForThisRequest = newQuestionIds.subList(cursor, cursor + count);
                cursor += count;

                String groupKey = request.getQuestionType() + "_" + request.getDifficultyLevel();
                ExamQuestionGeneratedDTO group =
                        groupedResult.computeIfAbsent(
                                groupKey,
                                k ->
                                        new ExamQuestionGeneratedDTO(
                                                request.getQuestionType(),
                                                request.getDifficultyLevel(),
                                                new ArrayList<>()));
                group.getQuestionIds().addAll(idsForThisRequest);
            }
        }

        return new ExamGeneratedDTO(
                new ArrayList<>(groupedResult.values()), errors, pendingQuestions);
    }

    List<QuestionEntity> findQuestionsWithSameConfig(
            List<QuestionEntity> questions, GenerateQuestionRequestDTO request) {
        if (request == null) {
            return List.of();
        }
        return questions.stream()
                .filter(
                        question ->
                                matchesConfig(
                                        question,
                                        request.getChapterId(),
                                        request.getLessonId(),
                                        request.getExerciseType(),
                                        request.getDifficultyLevel(),
                                        request.getQuestionType(),
                                        request.getLearningOutcome()))
                .toList();
    }

    private boolean matchesConfig(QuestionEntity question, ExamMatrixDetailDTO detail) {
        return matchesConfig(
                question,
                detail.getChapterId(),
                detail.getLessonId(),
                detail.getExerciseType(),
                detail.getDifficultyLevel(),
                detail.getQuestionType(),
                detail.getLearningOutcome());
    }

    private boolean matchesConfig(
            QuestionEntity question,
            String chapterId,
            String lessonId,
            String exerciseType,
            String difficultyLevel,
            String questionType,
            String learningOutcome) {
        return Objects.equals(question.getChapterId(), chapterId)
                && Objects.equals(question.getLessonId(), lessonId)
                && Objects.equals(question.getExerciseType(), exerciseType)
                && Objects.equals(question.getDifficultyLevel(), difficultyLevel)
                && Objects.equals(question.getQuestionType(), questionType)
                && learningOutcome != null
                && question.getLearningOutcomes() != null
                && question.getLearningOutcomes().contains(learningOutcome);
    }

    private void validateGeneratedQuestions(
            List<GenerateQuestionRequestDTO> requests, List<AIQuestionResponseDTO> questions) {
        int expectedCount =
                requests.stream().mapToInt(GenerateQuestionRequestDTO::getNumberOfQuestions).sum();
        if (questions == null || questions.size() != expectedCount) {
            throw new AIGenerationException("AI trả về số lượng câu hỏi không khớp yêu cầu");
        }
        int cursor = 0;
        for (GenerateQuestionRequestDTO request : requests) {
            for (int i = 0; i < request.getNumberOfQuestions(); i++) {
                AIQuestionResponseDTO question = questions.get(cursor++);
                if (question == null
                        || !Objects.equals(request.getChapterId(), question.getChapterId())
                        || !Objects.equals(request.getLessonId(), question.getLessonId())
                        || !Objects.equals(request.getExerciseType(), question.getExerciseType())
                        || !Objects.equals(request.getQuestionType(), question.getQuestionType())
                        || !Objects.equals(
                                request.getDifficultyLevel(), question.getDifficultyLevel())
                        || !Objects.equals(
                                request.getLearningOutcome(), question.getLearningOutcome())) {
                    throw new AIGenerationException("AI trả về câu hỏi không khớp bản đặc tả");
                }
            }
        }
    }

    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void savePendingQuestions(List<NewQuestionDTO> pendingQuestions) {
        List<String> expectedIds = pendingQuestions.stream().map(NewQuestionDTO::getId).toList();
        List<String> savedIds = insert(pendingQuestions, "PENDING_REVIEW");
        if (!expectedIds.equals(savedIds)) {
            throw new InternalServerException("Không thể lưu đúng các câu hỏi đã chuẩn bị cho đề");
        }
        questionReviewService.createForQuestions(savedIds);
    }

    public void notifyGeneratedQuestions(List<String> ids) {
        if (ids.isEmpty()) return;
        try {
            telegramNotificationService.notifyPendingReview(ids);
        } catch (RuntimeException failure) {
            log.warn(
                    "Đề đã lưu nhưng chưa gửi được thông báo câu hỏi chờ duyệt; loại lỗi: {}",
                    failure.getClass().getSimpleName());
        }
    }

    private List<AIQuestionResponseDTO> generateQuestionsViaAgent(
            List<GenerateQuestionRequestDTO> aiRequests) {
        AiUsageEntity usage = aiUsageService.begin(deepSeekProperties.getModel());
        try {
            AiAgentGenerationResultDTO result =
                    aiAgentQuestionGenerationAdapter.generateQuestions(aiRequests);
            AiAgentUsageDTO usageDTO = result.getUsage();
            if (usageDTO == null) {
                aiUsageService.complete(usage, null, null, null, null);
            } else {
                aiUsageService.complete(
                        usage,
                        usageDTO.getPromptTokens(),
                        usageDTO.getCompletionTokens(),
                        usageDTO.getTotalTokens(),
                        usageDTO.getCacheHitTokens());
            }
            return result.getQuestions();
        } catch (RuntimeException failure) {
            aiUsageService.complete(usage, null, null, null, null);
            throw failure;
        }
    }

    private List<NewQuestionDTO> toNewQuestionDTO(List<AIQuestionResponseDTO> aiQuestions) {
        List<NewQuestionDTO> newQuestionDTOS = new ArrayList<>();

        for (AIQuestionResponseDTO ai : aiQuestions) {
            NewQuestionDTO dto =
                    new NewQuestionDTO(
                            null,
                            ai.getChapterId(),
                            ai.getLessonId(),
                            ai.getExerciseType(),
                            ai.getDifficultyLevel(),
                            List.of(ai.getLearningOutcome()),
                            ai.getQuestionType(),
                            ai.getQuestion(),
                            ai.getOptions());

            newQuestionDTOS.add(dto);
        }

        return newQuestionDTOS;
    }
}
