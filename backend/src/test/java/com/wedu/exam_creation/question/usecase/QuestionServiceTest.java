package com.wedu.exam_creation.question.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyBoolean;
import static org.mockito.Mockito.anyList;
import static org.mockito.Mockito.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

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
import com.wedu.exam_creation.common.exception.NotFoundException;
import com.wedu.exam_creation.exam.usecase.ExamTransactionTestSupport;
import com.wedu.exam_creation.notification.telegram.TelegramNotificationService;
import com.wedu.exam_creation.question.domain.entity.ContentEntity;
import com.wedu.exam_creation.question.domain.entity.QuestionEntity;
import com.wedu.exam_creation.question.domain.repository.IQuestionRepository;
import com.wedu.exam_creation.question.dto.mapper.QuestionDTOMapper;
import com.wedu.exam_creation.question.dto.request.ExamMatrixDetailDTO;
import com.wedu.exam_creation.questionReview.usecase.QuestionReviewService;
import com.wedu.exam_creation.user.usecase.UserService;
import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

class QuestionServiceTest {
    private final IQuestionRepository repository = mock(IQuestionRepository.class);
    private final QuestionDTOMapper mapper = mock(QuestionDTOMapper.class);
    private final AiAgentQuestionGenerationAdapter ai =
            mock(AiAgentQuestionGenerationAdapter.class);
    private final AiUsageService aiUsageService = mock(AiUsageService.class);
    private final DeepSeekProperties deepSeekProperties = new DeepSeekProperties();
    private final TelegramNotificationService telegram = mock(TelegramNotificationService.class);
    private final QuestionReviewService reviews = mock(QuestionReviewService.class);
    private final UserService users = mock(UserService.class);
    private final QuestionService service =
            new QuestionService(
                    repository, mapper, ai, aiUsageService, deepSeekProperties, telegram, reviews);
    private final List<ChapterResponseDTO> chapters =
            List.of(
                    new ChapterResponseDTO(
                            "chapter",
                            "subject",
                            "Chapter",
                            List.of(new LessonDataResponseDTO("lesson", "Lesson", List.of()))));
    private final List<ExamMatrixDetailDTO> matrix =
            List.of(
                    new ExamMatrixDetailDTO(
                            "chapter", "lesson", "exercise", "difficulty", "outcome", "type", 1));

    @BeforeEach
    void wireUserService() {
        ReflectionTestUtils.setField(service, "users", users);
        deepSeekProperties.setModel("deepseek-chat");
        when(aiUsageService.begin(any())).thenReturn(new AiUsageEntity());
        when(ai.generateQuestions(anyList()))
                .thenAnswer(
                        invocation -> {
                            List<AIQuestionResponseDTO> requested = invocation.getArgument(0);
                            return new AiAgentGenerationResultDTO(
                                    requested,
                                    new AiAgentUsageDTO("deepseek-chat", 1L, 1L, 2L, 0L, 1));
                        });
    }

    @Test
    @DisplayName("trả về 409 và ConflictException khi câu hỏi đã được duyệt")
    void test_getPendingForEdit_001() {
        when(repository.findById("id"))
                .thenReturn(QuestionEntity.builder().status("APPROVED").build());
        assertThatThrownBy(() -> service.getPendingForEdit("id"))
                .isInstanceOf(ConflictException.class);
        verifyNoInteractions(mapper);
    }

    @Test
    @DisplayName("trả về 409 và ConflictException khi cập nhật nội dung không khớp phiên bản")
    void test_updatePendingContent_002() {
        Instant version = Instant.parse("2026-10-29T00:00:00Z");
        ContentDTO content = new ContentDTO();
        assertThatThrownBy(() -> service.updatePendingContent("id", content, List.of(), version))
                .isInstanceOf(ConflictException.class);
        verify(repository).updatePendingContent(eq("id"), isNull(), eq(List.of()), eq(version));
    }

    @Test
    @DisplayName("trả về 200 và DTO và metadata phân trang khi repository trả câu hỏi chờ duyệt")
    void test_findPending_003() {
        QuestionEntity entity = QuestionEntity.builder().id("question-id").build();
        PendingQuestionDTO dto = new PendingQuestionDTO();
        dto.setId("question-id");
        when(repository.countPending("search", "Đúng sai", List.of("chapter"), List.of("lesson")))
                .thenReturn(19L);
        when(repository.findPending(1, "search", "Đúng sai", List.of("chapter"), List.of("lesson")))
                .thenReturn(List.of(entity));
        when(mapper.entityToPendingDTO(entity)).thenReturn(dto);

        PendingQuestionPageDTO result =
                service.findPending(1, "search", "Đúng sai", List.of("chapter"), List.of("lesson"));

        assertThat(result.getItems()).containsExactly(dto);
        assertThat(result.getPage()).isEqualTo(1);
        assertThat(result.getSize()).isEqualTo(10);
        assertThat(result.getTotalElements()).isEqualTo(19);
        assertThat(result.getTotalPages()).isEqualTo(2);
        verify(mapper).entityToPendingDTO(entity);
    }

    @Test
    @DisplayName("trả về 200 và tổng kết quả giữ nguyên khi trang được yêu cầu rỗng")
    void test_findPending_004() {
        when(repository.countPending("", "", List.of(), List.of())).thenReturn(9L);
        when(repository.findPending(1, "", "", List.of(), List.of())).thenReturn(List.of());

        PendingQuestionPageDTO result = service.findPending(1, "", "", List.of(), List.of());

        assertThat(result.getItems()).isEmpty();
        assertThat(result.getTotalElements()).isEqualTo(9);
        assertThat(result.getTotalPages()).isEqualTo(1);
        verifyNoInteractions(mapper);
    }

    @Test
    @DisplayName(
            "trả về 200 và không có ngoại lệ và lưu riêng bản sinh lại khi chỉnh sửa bản mới nhất")
    void test_updatePendingContent_005() {
        Instant version = Instant.parse("2026-10-31T00:00:00Z");
        QuestionEntity original =
                QuestionEntity.builder()
                        .id("id")
                        .status("PENDING_REVIEW")
                        .updatedAt(version)
                        .build();
        QuestionDTO candidate = new QuestionDTO();
        candidate.setId("id");
        givenPending(original);
        when(reviews.state("id")).thenReturn(new QuestionReviewStateDTO(2, 3, candidate));
        when(repository.updatePendingState("id", "PENDING_REVIEW", null, null, version))
                .thenReturn(true);
        ContentDTO content = new ContentDTO();
        content.setTemplate("Đã sửa bản mới nhất");
        service.updatePendingContent("id", content, List.of(), version, 3);
        verify(repository).updatePendingState("id", "PENDING_REVIEW", null, null, version);
        verify(repository, never()).updatePendingContent(any(), any(), any(), any());
        verify(reviews).saveCandidate("id", candidate, 3, false);
        assertThat(candidate.getQuestion().getTemplate()).isEqualTo("Đã sửa bản mới nhất");
    }

    @Test
    @DisplayName(
            "trả về 409 và ConflictException và dừng lưu bản sinh lại khi guard cập nhật thất bại")
    void test_updatePendingContent_006() {
        Instant version = Instant.parse("2026-10-31T00:00:00Z");
        givenPending(
                QuestionEntity.builder()
                        .id("id")
                        .status("PENDING_REVIEW")
                        .updatedAt(version)
                        .build());
        when(reviews.state("id")).thenReturn(new QuestionReviewStateDTO(1, 1, new QuestionDTO()));
        assertThatThrownBy(
                        () ->
                                service.updatePendingContent(
                                        "id", new ContentDTO(), List.of(), version, 1))
                .isInstanceOf(ConflictException.class);
        verify(reviews, never()).saveCandidate(any(), any(), anyLong(), anyBoolean());
    }

    @ParameterizedTest
    @CsvSource({"FREE,true", "PLUS,false"})
    @DisplayName("trả về 409 và ConflictException khi tài khoản đã mất PLUS hoặc bị khóa")
    void test_generateExamQuestions_007(String currentAccountType, boolean active) {
        givenBankWithoutMatch();
        CommonUserResponseAllDTO current = new CommonUserResponseAllDTO();
        current.setAccountType(currentAccountType);
        current.setIsActive(active);
        when(users.findById("teacher")).thenReturn(current);

        assertThatThrownBy(() -> service.generateExamQuestions("PLUS", chapters, matrix, "teacher"))
                .isInstanceOf(ConflictException.class);
        verifyNoInteractions(ai);
    }

    @Test
    @DisplayName(
            "trả về 500 và lỗi AI gốc khi tài khoản PLUS đang hoạt động và nhà cung cấp thất bại")
    void test_generateExamQuestions_008() throws Exception {
        givenBankWithoutMatch();
        CommonUserResponseAllDTO current = new CommonUserResponseAllDTO();
        current.setAccountType("PLUS");
        current.setIsActive(true);
        when(users.findById("teacher")).thenReturn(current);
        IllegalStateException providerFailure =
                new IllegalStateException("test provider unavailable");
        when(ai.generateQuestions(anyList())).thenThrow(providerFailure);

        assertThatThrownBy(() -> service.generateExamQuestions("PLUS", chapters, matrix, "teacher"))
                .isSameAs(providerFailure);
        verify(users).findById("teacher");
        verify(ai).generateQuestions(anyList());
    }

    @Test
    @DisplayName("trả về 200 và thông báo thiếu câu khi tài khoản FREE cần thêm câu hỏi")
    void test_generateExamQuestions_009() throws Exception {
        givenBankWithoutMatch();

        ExamGeneratedDTO result =
                service.generateExamQuestions("FREE", chapters, matrix, "teacher");
        assertThat(result.getErrors()).singleElement().asString().contains("Thiếu 1 câu hỏi");
        verifyNoInteractions(ai, users);
    }

    @Test
    @DisplayName("trả về 200 và ID đã lưu khi nhập DOCX với trạng thái APPROVED")
    void test_insertFromDocx_010() {
        NewQuestionDTO input = new NewQuestionDTO();
        QuestionEntity mapped = QuestionEntity.builder().build();
        when(mapper.newQuestionDTOToEntity(input)).thenReturn(mapped);
        when(repository.saveQuestions(List.of(mapped))).thenReturn(List.of("docx-1"));

        assertThat(service.insertFromDocx(List.of(input))).containsExactly("docx-1");

        assertThat(mapped.getStatus()).isEqualTo("APPROVED");
        verifyNoInteractions(ai, telegram, reviews);
    }

    @Test
    @DisplayName("trả về 200 và DTO kèm bản sinh lại khi mở câu hỏi chờ duyệt đã có review")
    void test_getPendingForEdit_011() {
        QuestionEntity pending = QuestionEntity.builder().id("id").status("PENDING_REVIEW").build();
        givenPending(pending);
        QuestionDTO candidate = new QuestionDTO();
        when(reviews.state("id")).thenReturn(new QuestionReviewStateDTO(2, 3, candidate));

        PendingQuestionDTO result = service.getPendingForEdit("id");

        assertThat(result.getRegenerationCount()).isEqualTo(2);
        assertThat(result.getReviewRevision()).isEqualTo(3);
        assertThat(result.getLatestRegeneratedQuestion()).isSameAs(candidate);
    }

    @Test
    @DisplayName("trả về 200 và không có ngoại lệ khi duyệt bản sinh lại và lưu nội dung đã ánh xạ")
    void test_commitPendingReview_012() {
        Instant version = Instant.parse("2026-11-22T00:00:00Z");
        QuestionDTO candidate = new QuestionDTO();
        ContentDTO question = new ContentDTO();
        ContentDTO option = new ContentDTO();
        question.setTemplate("Câu mới");
        option.setTemplate("Phương án");
        candidate.setQuestion(question);
        candidate.setOptions(List.of(option));
        ContentEntity mappedQuestion = new ContentEntity();
        ContentEntity mappedOption = new ContentEntity();
        when(mapper.contentDTOToEntity(question)).thenReturn(mappedQuestion);
        when(mapper.contentDTOToEntity(option)).thenReturn(mappedOption);
        when(repository.updatePendingState(
                        "id", "APPROVED", mappedQuestion, List.of(mappedOption), version))
                .thenReturn(true);

        service.commitPendingReview("id", "APPROVED", candidate, version);

        verify(repository)
                .updatePendingState(
                        "id", "APPROVED", mappedQuestion, List.of(mappedOption), version);
    }

    @Test
    @DisplayName("trả về 200 và các DTO đã ánh xạ khi tìm câu hỏi theo danh sách ID")
    void test_findByIds_013() {
        QuestionEntity entity = QuestionEntity.builder().id("id").build();
        QuestionDTO dto = new QuestionDTO();
        when(repository.findByIds(List.of("id"))).thenReturn(List.of(entity));
        when(mapper.entityToCommonDTO(entity)).thenReturn(dto);

        assertThat(service.findByIds(List.of("id"))).containsExactly(dto);
    }

    @Test
    @DisplayName("trả về 200 và câu AI đã chuẩn bị cùng ID khi PLUS cần bù câu mà chưa ghi DB")
    void test_generateExamQuestions_014() throws Exception {
        givenBankWithoutMatch();
        CommonUserResponseAllDTO current = new CommonUserResponseAllDTO();
        current.setAccountType("PLUS");
        current.setIsActive(true);
        when(users.findById("teacher")).thenReturn(current);
        AIQuestionResponseDTO generated =
                new AIQuestionResponseDTO(
                        "chapter",
                        "lesson",
                        "exercise",
                        "difficulty",
                        "outcome",
                        "type",
                        new ContentDTO(),
                        List.of());
        when(ai.generateQuestions(anyList()))
                .thenReturn(
                        new AiAgentGenerationResultDTO(
                                List.of(generated),
                                new AiAgentUsageDTO("deepseek-chat", 1L, 1L, 2L, 0L, 1)));
        ExamGeneratedDTO result =
                service.generateExamQuestions("PLUS", chapters, matrix, "teacher");
        assertThat(result.getPendingQuestions()).hasSize(1);
        String preparedId = result.getPendingQuestions().get(0).getId();
        assertThat(org.bson.types.ObjectId.isValid(preparedId)).isTrue();
        assertThat(result.getQuestions())
                .singleElement()
                .satisfies(group -> assertThat(group.getQuestionIds()).containsExactly(preparedId));
        verify(repository, never()).saveQuestions(anyList());
        verifyNoInteractions(mapper, reviews, telegram);
        ArgumentCaptor<List<GenerateQuestionRequestDTO>> requests = ArgumentCaptor.captor();
        verify(ai).generateQuestions(requests.capture());
        assertThat(requests.getValue())
                .singleElement()
                .satisfies(
                        request -> {
                            assertThat(request.getNumberOfQuestions()).isEqualTo(1);
                            assertThat(request.getLessonId()).isEqualTo("lesson");
                        });
    }

    @Test
    @DisplayName("trả về 200 và null khi ma trận không có ô yêu cầu câu hỏi")
    void test_generateExamQuestions_015() throws Exception {
        assertThat(service.generateExamQuestions("PLUS", chapters, List.of(), "teacher")).isNull();

        verifyNoInteractions(repository, ai, users, reviews, telegram);
    }

    @Test
    @DisplayName(
            "trả về 404 và NotFoundException gốc khi ngân hàng không có câu nào cho các bài yêu cầu")
    void test_generateExamQuestions_016() {
        NotFoundException missing = new NotFoundException("Không tìm thấy câu hỏi nào");
        when(repository.findByLessonIds(List.of("lesson"))).thenThrow(missing);

        assertThatThrownBy(() -> service.generateExamQuestions("PLUS", chapters, matrix, "teacher"))
                .isSameAs(missing);
        verifyNoInteractions(ai, users, reviews, telegram);
    }

    @Test
    @DisplayName("trả về 200 và mỗi ID một lần khi hai ô ma trận cùng khớp một câu trong ngân hàng")
    void test_generateExamQuestions_017() throws Exception {
        QuestionEntity matching =
                QuestionEntity.builder()
                        .id("bank-1")
                        .chapterId("chapter")
                        .lessonId("lesson")
                        .exerciseType("exercise")
                        .difficultyLevel("difficulty")
                        .questionType("type")
                        .learningOutcomes(List.of("outcome"))
                        .build();
        when(repository.findByLessonIds(List.of("lesson"))).thenReturn(List.of(matching));

        ExamGeneratedDTO result =
                service.generateExamQuestions(
                        "FREE", chapters, List.of(matrix.get(0), matrix.get(0)));

        assertThat(result.getQuestions())
                .singleElement()
                .satisfies(group -> assertThat(group.getQuestionIds()).containsExactly("bank-1"));
        assertThat(result.getErrors()).hasSize(1);
        verifyNoInteractions(ai, users);
    }

    @Test
    @DisplayName(
            "trả về 200 và không có ngoại lệ và lưu nội dung gốc khi câu chờ duyệt chưa có bản sinh lại")
    void test_updatePendingContent_018() {
        Instant version = Instant.parse("2026-11-22T00:00:00Z");
        givenPending(
                QuestionEntity.builder()
                        .id("id")
                        .status("PENDING_REVIEW")
                        .updatedAt(version)
                        .build());
        ContentDTO content = new ContentDTO();
        ContentEntity mapped = new ContentEntity();
        when(mapper.contentDTOToEntity(content)).thenReturn(mapped);
        when(repository.updatePendingContent("id", mapped, List.of(), version)).thenReturn(true);

        service.updatePendingContent("id", content, List.of(), version, 0);

        verify(repository).updatePendingContent("id", mapped, List.of(), version);
        verify(reviews, never()).saveCandidate(any(), any(), anyLong(), anyBoolean());
    }

    private void givenPending(QuestionEntity entity) {
        PendingQuestionDTO dto = new PendingQuestionDTO();
        dto.setId(entity.getId());
        dto.setUpdatedAt(entity.getUpdatedAt());
        when(repository.findById(entity.getId())).thenReturn(entity);
        when(mapper.entityToPendingDTO(entity)).thenReturn(dto);
    }

    private void givenBankWithoutMatch() {
        QuestionEntity irrelevant = QuestionEntity.builder().lessonId("another-lesson").build();
        when(repository.findByLessonIds(List.of("lesson"))).thenReturn(List.of(irrelevant));
    }

    @Test
    @DisplayName("trả về 200 và nội dung cùng trạng thái câu hỏi khi lấy nguồn làm bài")
    void test_findPracticeByIds_019() {
        QuestionEntity entity = new QuestionEntity();
        entity.setStatus("PENDING_REVIEW");
        QuestionDTO dto = new QuestionDTO();
        dto.setId("q");
        dto.setQuestionType("Đúng sai");
        when(repository.findByIds(List.of("q"))).thenReturn(List.of(entity));
        when(mapper.entityToCommonDTO(entity)).thenReturn(dto);
        assertThat(service.findPracticeByIds(List.of("q")).get(0).status())
                .isEqualTo("PENDING_REVIEW");
        assertThat(service.findPracticeByIds(List.of("q")).get(0).id()).isEqualTo("q");
    }

    @Test
    @DisplayName("trả về 404 và NotFoundException khi không tìm thấy câu hỏi cho lượt làm")
    void test_findPracticeByIds_020() {
        when(repository.findByIds(List.of("missing")))
                .thenThrow(new NotFoundException("Không có câu"));
        assertThatThrownBy(() -> service.findPracticeByIds(List.of("missing")))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("trả về 200 và không có ngoại lệ khi lưu đúng ID câu chờ duyệt và tạo review")
    void test_savePendingQuestions_021() {
        NewQuestionDTO input = NewQuestionDTO.builder().id("507f1f77bcf86cd799439011").build();
        QuestionEntity entity = QuestionEntity.builder().id(input.getId()).build();
        when(mapper.newQuestionDTOToEntity(input)).thenReturn(entity);
        when(repository.saveQuestions(List.of(entity))).thenReturn(List.of(input.getId()));
        service.savePendingQuestions(List.of(input));
        assertThat(entity.getStatus()).isEqualTo("PENDING_REVIEW");
        InOrder order = inOrder(repository, reviews);
        order.verify(repository).saveQuestions(List.of(entity));
        order.verify(reviews).createForQuestions(List.of(input.getId()));
        verifyNoInteractions(ai, telegram);
    }

    @Test
    @DisplayName("trả về 500 và lỗi persistence và không tạo review khi lưu câu AI thất bại")
    void test_savePendingQuestions_022() {
        NewQuestionDTO input = NewQuestionDTO.builder().id("507f1f77bcf86cd799439011").build();
        when(mapper.newQuestionDTOToEntity(input)).thenReturn(new QuestionEntity());
        when(repository.saveQuestions(anyList()))
                .thenThrow(new IllegalStateException("database unavailable"));
        assertThatThrownBy(() -> service.savePendingQuestions(List.of(input)))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(reviews, telegram);
    }

    @Test
    @DisplayName("trả về 500 và lỗi để transaction rollback khi tạo review thất bại")
    void test_savePendingQuestions_023() {
        NewQuestionDTO input = NewQuestionDTO.builder().id("507f1f77bcf86cd799439011").build();
        when(mapper.newQuestionDTOToEntity(input)).thenReturn(new QuestionEntity());
        when(repository.saveQuestions(anyList())).thenReturn(List.of(input.getId()));
        doThrow(new IllegalStateException("review unavailable"))
                .when(reviews)
                .createForQuestions(List.of(input.getId()));
        assertThatThrownBy(() -> service.savePendingQuestions(List.of(input)))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(telegram);
    }

    @Test
    @DisplayName("trả về 500 và InternalServerException khi ID được lưu không khớp ID đã chuẩn bị")
    void test_savePendingQuestions_024() {
        NewQuestionDTO input = NewQuestionDTO.builder().id("507f1f77bcf86cd799439011").build();
        when(mapper.newQuestionDTOToEntity(input)).thenReturn(new QuestionEntity());
        when(repository.saveQuestions(anyList())).thenReturn(List.of("other"));
        assertThatThrownBy(() -> service.savePendingQuestions(List.of(input)))
                .isInstanceOf(InternalServerException.class);
        verifyNoInteractions(reviews, telegram);
    }

    @Test
    @DisplayName("trả về 200 và không có ngoại lệ khi thông báo câu hỏi sau khi đề đã lưu")
    void test_notifyGeneratedQuestions_025() {
        service.notifyGeneratedQuestions(List.of("id"));
        verify(telegram).notifyPendingReview(List.of("id"));
    }

    @Test
    @DisplayName("trả về 200 và không có ngoại lệ khi Telegram thất bại sau khi đề đã lưu")
    void test_notifyGeneratedQuestions_026() {
        doThrow(new IllegalStateException("external failure"))
                .when(telegram)
                .notifyPendingReview(List.of("id"));
        org.assertj.core.api.Assertions.assertThatCode(
                        () -> service.notifyGeneratedQuestions(List.of("id")))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("trả về 200 và không có ngoại lệ và không gọi Telegram khi không có câu AI")
    void test_notifyGeneratedQuestions_027() {
        service.notifyGeneratedQuestions(List.of());
        verifyNoInteractions(telegram);
    }

    @Test
    @DisplayName(
            "trả về 200 và câu AI đã chuẩn bị ngoài transaction khi caller đang có transaction")
    void test_generateExamQuestions_028() {
        givenBankWithoutMatch();
        ExamTransactionTestSupport.Transactions manager =
                new ExamTransactionTestSupport.Transactions();
        QuestionService proxy =
                ExamTransactionTestSupport.transactional(service, QuestionService.class, manager);
        AIQuestionResponseDTO generated =
                new AIQuestionResponseDTO(
                        "chapter",
                        "lesson",
                        "exercise",
                        "difficulty",
                        "outcome",
                        "type",
                        new ContentDTO(),
                        List.of());
        when(ai.generateQuestions(anyList()))
                .thenAnswer(
                        call -> {
                            assertThat(manager.active).isFalse();
                            return new AiAgentGenerationResultDTO(
                                    List.of(generated),
                                    new AiAgentUsageDTO("deepseek-chat", 1L, 1L, 2L, 0L, 1));
                        });
        new org.springframework.transaction.support.TransactionTemplate(manager)
                .executeWithoutResult(
                        status -> {
                            assertThat(manager.active).isTrue();
                            try {
                                assertThat(
                                                proxy.generateExamQuestions(
                                                                "PLUS", chapters, matrix)
                                                        .getPendingQuestions())
                                        .hasSize(1);
                            } catch (JsonProcessingException failure) {
                                throw new AssertionError(failure);
                            }
                            assertThat(manager.active).isTrue();
                            status.setRollbackOnly();
                        });
        verify(repository, never()).saveQuestions(anyList());
        verifyNoInteractions(reviews, telegram);
    }

    @Test
    @DisplayName(
            "trả về 500 và IllegalTransactionStateException khi ghi câu AI ngoài transaction của đề")
    void test_savePendingQuestions_029() {
        ExamTransactionTestSupport.Transactions manager =
                new ExamTransactionTestSupport.Transactions();
        QuestionService proxy =
                ExamTransactionTestSupport.transactional(service, QuestionService.class, manager);
        assertThatThrownBy(() -> proxy.savePendingQuestions(List.of(new NewQuestionDTO())))
                .isInstanceOf(
                        org.springframework.transaction.IllegalTransactionStateException.class);
        verifyNoInteractions(repository, mapper, reviews);
    }

    @Test
    @DisplayName("trả về 200 và bốn câu đúng sai khi ngân hàng có ba câu và AI bổ sung một câu")
    void test_generateExamQuestions_030() throws Exception {
        List<ExamMatrixDetailDTO> trueFalseMatrix =
                List.of(
                        new ExamMatrixDetailDTO(
                                "chapter",
                                "lesson",
                                "exercise",
                                "difficulty",
                                "outcome",
                                "Đúng sai",
                                4));
        List<QuestionEntity> bank =
                IntStream.range(0, 3)
                        .mapToObj(
                                i ->
                                        QuestionEntity.builder()
                                                .id("bank-" + i)
                                                .chapterId("chapter")
                                                .lessonId("lesson")
                                                .exerciseType("exercise")
                                                .difficultyLevel("difficulty")
                                                .questionType("Đúng sai")
                                                .learningOutcomes(List.of("outcome"))
                                                .build())
                        .toList();
        when(repository.findByLessonIds(List.of("lesson"))).thenReturn(bank);
        AIQuestionResponseDTO generated =
                new AIQuestionResponseDTO(
                        "chapter",
                        "lesson",
                        "exercise",
                        "difficulty",
                        "outcome",
                        "Đúng sai",
                        new ContentDTO(),
                        List.of());
        when(ai.generateQuestions(anyList()))
                .thenReturn(
                        new AiAgentGenerationResultDTO(
                                List.of(generated),
                                new AiAgentUsageDTO("deepseek-chat", 1L, 1L, 2L, 0L, 1)));
        ExamGeneratedDTO result = service.generateExamQuestions("PLUS", chapters, trueFalseMatrix);
        assertThat(result.getQuestions())
                .singleElement()
                .satisfies(
                        group -> {
                            assertThat(group.getQuestionIds())
                                    .hasSize(4)
                                    .contains("bank-0", "bank-1", "bank-2");
                        });
        assertThat(result.getPendingQuestions()).hasSize(1);
        ArgumentCaptor<List<GenerateQuestionRequestDTO>> requests = ArgumentCaptor.captor();
        verify(ai).generateQuestions(requests.capture());
        assertThat(requests.getValue())
                .singleElement()
                .satisfies(
                        request -> {
                            assertThat(request.getNumberOfQuestions()).isEqualTo(1);
                            assertThat(request.getQuestionType()).isEqualTo("Đúng sai");
                        });
    }

    @Test
    @DisplayName("trả về 500 và AIGenerationException khi AI sinh thiếu hoặc thừa câu yêu cầu")
    void test_generateExamQuestions_031() throws Exception {
        givenBankWithoutMatch();
        AIQuestionResponseDTO generated =
                new AIQuestionResponseDTO(
                        "chapter",
                        "lesson",
                        "exercise",
                        "difficulty",
                        "outcome",
                        "type",
                        new ContentDTO(),
                        List.of());
        when(ai.generateQuestions(anyList()))
                .thenReturn(
                        new AiAgentGenerationResultDTO(
                                List.of(generated, generated),
                                new AiAgentUsageDTO("deepseek-chat", 1L, 1L, 2L, 0L, 1)));
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> service.generateExamQuestions("PLUS", chapters, matrix))
                    .isInstanceOf(AIGenerationException.class);
        }
        verify(repository, never()).saveQuestions(anyList());
    }

    @Test
    @DisplayName("trả về 500 và AIGenerationException khi AI trả câu hỏi sai loại")
    void test_generateExamQuestions_032() throws Exception {
        givenBankWithoutMatch();
        AIQuestionResponseDTO generated =
                new AIQuestionResponseDTO(
                        "chapter",
                        "lesson",
                        "exercise",
                        "difficulty",
                        "outcome",
                        "Đúng sai",
                        new ContentDTO(),
                        List.of());
        when(ai.generateQuestions(anyList()))
                .thenReturn(
                        new AiAgentGenerationResultDTO(
                                List.of(generated),
                                new AiAgentUsageDTO("deepseek-chat", 1L, 1L, 2L, 0L, 1)));
        assertThatThrownBy(() -> service.generateExamQuestions("PLUS", chapters, matrix))
                .isInstanceOf(AIGenerationException.class);
        verify(repository, never()).saveQuestions(anyList());
    }

    @Test
    @DisplayName(
            "trả về 200 và đúng các câu khớp sáu trường cấu hình khi bỏ qua tên, số lượng và trạng thái")
    void test_findQuestionsWithSameConfig_033() {
        GenerateQuestionRequestDTO request =
                new GenerateQuestionRequestDTO(
                        2,
                        "chapter",
                        "Chapter",
                        "lesson",
                        "Lesson",
                        "exercise",
                        "Đúng sai",
                        "Nhận biết",
                        "outcome",
                        List.of());
        QuestionEntity matching =
                bankQuestion(
                        "q1",
                        "chapter",
                        "lesson",
                        "exercise",
                        "Đúng sai",
                        "Nhận biết",
                        List.of("other", "outcome"));
        QuestionEntity pendingMatching =
                bankQuestion(
                        "q2",
                        "chapter",
                        "lesson",
                        "exercise",
                        "Đúng sai",
                        "Nhận biết",
                        List.of("outcome"));
        pendingMatching.setStatus("PENDING_REVIEW");

        List<QuestionEntity> bank =
                List.of(
                        matching,
                        pendingMatching,
                        bankQuestion(
                                "q3",
                                "other-chapter",
                                "lesson",
                                "exercise",
                                "Đúng sai",
                                "Nhận biết",
                                List.of("outcome")),
                        bankQuestion(
                                "q4",
                                "chapter",
                                "other-lesson",
                                "exercise",
                                "Đúng sai",
                                "Nhận biết",
                                List.of("outcome")),
                        bankQuestion(
                                "q5",
                                "chapter",
                                "lesson",
                                "other-exercise",
                                "Đúng sai",
                                "Nhận biết",
                                List.of("outcome")),
                        bankQuestion(
                                "q6",
                                "chapter",
                                "lesson",
                                "exercise",
                                "Trả lời ngắn",
                                "Nhận biết",
                                List.of("outcome")),
                        bankQuestion(
                                "q7",
                                "chapter",
                                "lesson",
                                "exercise",
                                "Đúng sai",
                                "Thông hiểu",
                                List.of("outcome")),
                        bankQuestion(
                                "q8",
                                "chapter",
                                "lesson",
                                "exercise",
                                "Đúng sai",
                                "Nhận biết",
                                List.of("other")),
                        bankQuestion(
                                "q9",
                                "chapter",
                                "lesson",
                                "exercise",
                                "Đúng sai",
                                "Nhận biết",
                                null));

        assertThat(service.findQuestionsWithSameConfig(bank, request))
                .containsExactly(matching, pendingMatching);
    }

    @Test
    @DisplayName("trả về 200 và danh sách rỗng khi không có câu hỏi nào trùng cấu hình")
    void test_findQuestionsWithSameConfig_034() {
        GenerateQuestionRequestDTO request =
                new GenerateQuestionRequestDTO(
                        1,
                        "chapter",
                        "Chapter",
                        "lesson",
                        "Lesson",
                        "exercise",
                        "Đúng sai",
                        "Nhận biết",
                        "outcome",
                        List.of());
        QuestionEntity other =
                bankQuestion(
                        "q1",
                        "chapter",
                        "lesson",
                        "exercise",
                        "Đúng sai",
                        "Thông hiểu",
                        List.of("outcome"));

        assertThat(service.findQuestionsWithSameConfig(List.of(other), request)).isEmpty();
    }

    @Test
    @DisplayName("trả về 200 và danh sách rỗng khi yêu cầu null hoặc thiếu yêu cầu cần đạt")
    void test_findQuestionsWithSameConfig_035() {
        QuestionEntity matching =
                bankQuestion(
                        "q1",
                        "chapter",
                        "lesson",
                        "exercise",
                        "Đúng sai",
                        "Nhận biết",
                        List.of("outcome"));
        GenerateQuestionRequestDTO missingOutcome =
                new GenerateQuestionRequestDTO(
                        1,
                        "chapter",
                        "Chapter",
                        "lesson",
                        "Lesson",
                        "exercise",
                        "Đúng sai",
                        "Nhận biết",
                        null,
                        List.of());

        assertThat(service.findQuestionsWithSameConfig(List.of(matching), null)).isEmpty();
        assertThat(service.findQuestionsWithSameConfig(List.of(matching), missingOutcome))
                .isEmpty();
    }

    @Test
    @DisplayName("trả về 200 và yêu cầu AI kèm các câu DTO cùng cấu hình khi có câu đã chọn vào đề")
    void test_generateExamQuestions_036() throws Exception {
        List<ExamMatrixDetailDTO> matrixNeedThree =
                List.of(
                        new ExamMatrixDetailDTO(
                                "chapter",
                                "lesson",
                                "exercise",
                                "Nhận biết",
                                "outcome",
                                "Đúng sai",
                                3));
        QuestionEntity first =
                bankQuestion(
                        "q1",
                        "chapter",
                        "lesson",
                        "exercise",
                        "Đúng sai",
                        "Nhận biết",
                        List.of("outcome"));
        QuestionEntity second =
                bankQuestion(
                        "q2",
                        "chapter",
                        "lesson",
                        "exercise",
                        "Đúng sai",
                        "Nhận biết",
                        List.of("outcome"));
        QuestionEntity irrelevant =
                bankQuestion(
                        "q3",
                        "chapter",
                        "lesson",
                        "exercise",
                        "Đúng sai",
                        "Thông hiểu",
                        List.of("outcome"));
        when(repository.findByLessonIds(List.of("lesson")))
                .thenReturn(List.of(first, second, irrelevant));
        QuestionDTO firstDto = new QuestionDTO();
        firstDto.setId("q1");
        QuestionDTO secondDto = new QuestionDTO();
        secondDto.setId("q2");
        when(mapper.entityToCommonDTO(first)).thenReturn(firstDto);
        when(mapper.entityToCommonDTO(second)).thenReturn(secondDto);
        AIQuestionResponseDTO generated =
                new AIQuestionResponseDTO(
                        "chapter",
                        "lesson",
                        "exercise",
                        "Nhận biết",
                        "outcome",
                        "Đúng sai",
                        new ContentDTO(),
                        List.of());
        when(ai.generateQuestions(anyList()))
                .thenReturn(
                        new AiAgentGenerationResultDTO(
                                List.of(generated),
                                new AiAgentUsageDTO("deepseek-chat", 1L, 1L, 2L, 0L, 1)));

        ExamGeneratedDTO result = service.generateExamQuestions("PLUS", chapters, matrixNeedThree);

        assertThat(result.getQuestions())
                .singleElement()
                .satisfies(
                        group ->
                                assertThat(group.getQuestionIds()).hasSize(3).contains("q1", "q2"));
        ArgumentCaptor<List<GenerateQuestionRequestDTO>> requests = ArgumentCaptor.captor();
        verify(ai).generateQuestions(requests.capture());
        assertThat(requests.getValue())
                .singleElement()
                .satisfies(
                        request -> {
                            assertThat(request.getNumberOfQuestions()).isEqualTo(1);
                            assertThat(request.getExistingQuestions())
                                    .containsExactly(firstDto, secondDto);
                        });
        verify(mapper, never()).entityToCommonDTO(irrelevant);
    }

    @Test
    @DisplayName(
            "trả về 200 và yêu cầu AI với existingQuestions rỗng khi không có câu DB cùng cấu hình")
    void test_generateExamQuestions_037() throws Exception {
        givenBankWithoutMatch();
        AIQuestionResponseDTO generated =
                new AIQuestionResponseDTO(
                        "chapter",
                        "lesson",
                        "exercise",
                        "difficulty",
                        "outcome",
                        "type",
                        new ContentDTO(),
                        List.of());
        when(ai.generateQuestions(anyList()))
                .thenReturn(
                        new AiAgentGenerationResultDTO(
                                List.of(generated),
                                new AiAgentUsageDTO("deepseek-chat", 1L, 1L, 2L, 0L, 1)));

        ExamGeneratedDTO result = service.generateExamQuestions("PLUS", chapters, matrix);

        assertThat(result.getPendingQuestions()).hasSize(1);
        ArgumentCaptor<List<GenerateQuestionRequestDTO>> requests = ArgumentCaptor.captor();
        verify(ai).generateQuestions(requests.capture());
        assertThat(requests.getValue())
                .singleElement()
                .satisfies(request -> assertThat(request.getExistingQuestions()).isEmpty());
        verifyNoInteractions(mapper);
    }

    private QuestionEntity bankQuestion(
            String id,
            String chapterId,
            String lessonId,
            String exerciseType,
            String questionType,
            String difficultyLevel,
            List<String> learningOutcomes) {
        return QuestionEntity.builder()
                .id(id)
                .chapterId(chapterId)
                .lessonId(lessonId)
                .exerciseType(exerciseType)
                .questionType(questionType)
                .difficultyLevel(difficultyLevel)
                .learningOutcomes(learningOutcomes)
                .status("APPROVED")
                .build();
    }
}
