package com.wedu.exam_creation.exam.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wedu.exam_creation.chapter.usecase.ChapterService;
import com.wedu.exam_creation.common.domain.entity.MatrixDetailItemEntity;
import com.wedu.exam_creation.common.domain.entity.MatrixItemEntity;
import com.wedu.exam_creation.common.dto.chapter.response.ChapterResponseDTO;
import com.wedu.exam_creation.common.dto.draft.response.ChapterDraftDTO;
import com.wedu.exam_creation.common.dto.draft.response.DraftDTO;
import com.wedu.exam_creation.common.dto.draft.response.LessonDraftDTO;
import com.wedu.exam_creation.common.dto.draft.response.MatrixDetailItemDTO;
import com.wedu.exam_creation.common.dto.draft.response.MatrixItemDTO;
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
import com.wedu.exam_creation.draft.usecase.DraftService;
import com.wedu.exam_creation.draft.usecase.util.DraftUtil;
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
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

class ExamUsecaseTest {
    private final Instant timestamp = Instant.parse("2026-11-20T00:00:00Z");
    private final IExamRepository repo = mock(IExamRepository.class);
    private final QuestionService questions = mock(QuestionService.class);
    private final DraftService drafts = mock(DraftService.class);
    private final ExamResponseDTOMapper responses = mock(ExamResponseDTOMapper.class);
    private final ExamCommonDraftDTOMapper snapshots = mock(ExamCommonDraftDTOMapper.class);
    private final ChapterService chapters = mock(ChapterService.class);
    private final S3Service storage = mock(S3Service.class);
    private final ExamPersistenceService persistence = mock(ExamPersistenceService.class);
    private final ExamUsecase usecase =
            new ExamUsecase(
                    repo, questions, drafts, responses, snapshots, chapters, storage, persistence);

    private DraftDTO prepareGeneration() {
        LessonDraftDTO lesson =
                new LessonDraftDTO(
                        "l",
                        "Bài",
                        List.of(
                                new MatrixItemDTO("Đúng sai", "Nhận biết", 1),
                                new MatrixItemDTO("Nhiều lựa chọn", "Thông hiểu", 1),
                                new MatrixItemDTO("Nhiều lựa chọn", "Vận dụng", 1)),
                        List.of(
                                new MatrixDetailItemDTO(
                                        "Dạng", "Nhận biết", "Yêu cầu", "Đúng sai", 1),
                                new MatrixDetailItemDTO(
                                        "Dạng", "Thông hiểu", "Yêu cầu", "Nhiều lựa chọn", 1),
                                new MatrixDetailItemDTO(
                                        "Dạng", "Vận dụng", "Yêu cầu", "Nhiều lựa chọn", 1),
                                new MatrixDetailItemDTO(
                                        "Bỏ qua", "Nhận biết", "Yêu cầu", "Đúng sai", 0)));
        DraftDTO draft =
                new DraftDTO(
                        "draft",
                        "owner",
                        "Đề",
                        6,
                        PracticeModels.TYPES,
                        List.of(new ChapterDraftDTO("c", "Chương", List.of(lesson))),
                        timestamp,
                        timestamp);
        when(drafts.getDraft("draft", "owner")).thenReturn(draft);
        when(snapshots.lessonDraftDTOToLessonExamEntity(lesson)).thenReturn(snapshot(lesson));
        when(chapters.getByIds(List.of("c")))
                .thenReturn(List.of(new ChapterResponseDTO("c", "Vật lý", "Chương", List.of())));
        return draft;
    }

    private LessonExamEntity snapshot(LessonDraftDTO lesson) {
        return new LessonExamEntity(
                lesson.getId(),
                lesson.getName(),
                lesson.getMatrix().stream()
                        .map(
                                row ->
                                        new MatrixItemEntity(
                                                row.getQuestionType(),
                                                row.getDifficultyLevel(),
                                                row.getSelectedCount()))
                        .toList(),
                lesson.getMatrixDetails().stream()
                        .map(
                                row ->
                                        new MatrixDetailItemEntity(
                                                row.getExerciseType(),
                                                row.getDifficultyLevel(),
                                                row.getLearningOutcome(),
                                                row.getQuestionType(),
                                                row.getSelectedCount()))
                        .toList());
    }

    private List<ExamQuestionGeneratedDTO> completeQuestions(String trueFalseId) {
        return List.of(
                new ExamQuestionGeneratedDTO("Đúng sai", "Nhận biết", List.of(trueFalseId)),
                new ExamQuestionGeneratedDTO("Nhiều lựa chọn", "Thông hiểu", List.of("q2")),
                new ExamQuestionGeneratedDTO("Nhiều lựa chọn", "Vận dụng", List.of("q3")));
    }

    private List<ExamMatrixDetailDTO> expectedDetails() {
        return List.of(
                new ExamMatrixDetailDTO("c", "l", "Dạng", "Nhận biết", "Yêu cầu", "Đúng sai", 1),
                new ExamMatrixDetailDTO(
                        "c", "l", "Dạng", "Thông hiểu", "Yêu cầu", "Nhiều lựa chọn", 1),
                new ExamMatrixDetailDTO(
                        "c", "l", "Dạng", "Vận dụng", "Yêu cầu", "Nhiều lựa chọn", 1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"FREE", "PLUS"})
    @DisplayName("trả về 200 và ID và errors cùng snapshot đã lưu khi sinh đề có các ô được chọn")
    void test_generateExam_001(String accountType) throws Exception {
        DraftDTO draft = prepareGeneration();
        List<ChapterResponseDTO> context =
                List.of(new ChapterResponseDTO("c", "Vật lý", "Chương", List.of()));
        ExamGeneratedDTO generated =
                new ExamGeneratedDTO(completeQuestions("q1"), List.of("Thiếu câu ở ô khác"));
        when(questions.generateExamQuestions(eq(accountType), eq(context), anyList(), eq("owner")))
                .thenReturn(generated);
        when(persistence.save(any(ExamEntity.class), anyList())).thenReturn("exam");
        ExamGeneratedResponseDTO result;
        try (MockedStatic<Instant> clock = mockStatic(Instant.class)) {
            clock.when(Instant::now).thenReturn(timestamp);
            result = usecase.generateExam("draft", "owner", accountType);
        }
        assertThat(result).isEqualTo(new ExamGeneratedResponseDTO("exam", generated.getErrors()));
        ArgumentCaptor<ExamEntity> saved = ArgumentCaptor.forClass(ExamEntity.class);
        verify(persistence).save(saved.capture(), eq(List.of()));
        assertThat(saved.getValue())
                .isEqualTo(
                        new ExamEntity(
                                null,
                                "owner",
                                "Đề",
                                List.of(
                                        new ChapterExamEntity(
                                                List.of(
                                                        snapshot(
                                                                draft.getChapters()
                                                                        .get(0)
                                                                        .getLessons()
                                                                        .get(0))),
                                                "c",
                                                "Chương")),
                                completeQuestions("q1").stream()
                                        .map(
                                                group ->
                                                        new QuestionExamEntity(
                                                                group.getQuestionType(),
                                                                group.getDifficultyLevel(),
                                                                group.getQuestionIds()))
                                        .toList(),
                                timestamp,
                                timestamp));
        verify(questions).generateExamQuestions(accountType, context, expectedDetails(), "owner");
        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName(
            "trả về 404 và NotFoundException và không sinh hoặc lưu đề khi nháp không thuộc owner")
    void test_generateExam_002() {
        when(drafts.getDraft("draft", "other"))
                .thenThrow(new NotFoundException("Không tồn tại nháp"));
        assertThatThrownBy(() -> usecase.generateExam("draft", "other", "FREE"))
                .isInstanceOf(NotFoundException.class);
        verifyNoInteractions(repo, questions, chapters, snapshots);
    }

    @Test
    @DisplayName("trả về 500 và InternalServerException và không lưu khi dịch vụ sinh đề trả null")
    void test_generateExam_003() {
        prepareGeneration();
        assertThatThrownBy(() -> usecase.generateExam("draft", "owner", "FREE"))
                .isInstanceOf(InternalServerException.class)
                .hasMessage("Lỗi trong quá trình sinh đề");
        verifyNoInteractions(repo);
    }

    @Test
    @DisplayName("trả về 500 và lỗi dịch vụ câu hỏi và không lưu khi sinh câu hỏi thất bại")
    void test_generateExam_004() throws Exception {
        prepareGeneration();
        IllegalStateException failure = new IllegalStateException("generation failed");
        when(questions.generateExamQuestions(eq("PLUS"), anyList(), anyList(), eq("owner")))
                .thenThrow(failure);
        assertThatThrownBy(() -> usecase.generateExam("draft", "owner", "PLUS")).isSameAs(failure);
        verifyNoInteractions(repo);
    }

    @Test
    @DisplayName("trả về 500 và lỗi repository khi sinh câu hỏi thành công nhưng lưu đề thất bại")
    void test_generateExam_005() throws Exception {
        prepareGeneration();
        when(questions.generateExamQuestions(eq("FREE"), anyList(), anyList(), eq("owner")))
                .thenReturn(new ExamGeneratedDTO(completeQuestions("q1"), List.of()));
        IllegalStateException failure = new IllegalStateException("save failed");
        when(persistence.save(any(ExamEntity.class), anyList())).thenThrow(failure);
        assertThatThrownBy(() -> usecase.generateExam("draft", "owner", "FREE")).isSameAs(failure);
    }

    @Test
    @DisplayName(
            "trả về 404 và lỗi chapter và không sinh hoặc lưu khi không đọc được context chương")
    void test_generateExam_006() {
        prepareGeneration();
        NotFoundException failure = new NotFoundException("Không tồn tại chương");
        when(chapters.getByIds(List.of("c"))).thenThrow(failure);
        assertThatThrownBy(() -> usecase.generateExam("draft", "owner", "FREE")).isSameAs(failure);
        verifyNoInteractions(questions, repo);
    }

    @Test
    @DisplayName("trả về 200 và DTO đúng thứ tự khi owner có nhiều đề")
    void test_getAllUserExams_007() {
        ExamEntity first = new ExamEntity();
        first.setId("e1");
        ExamEntity second = new ExamEntity();
        second.setId("e2");
        ExamDTO firstDTO = new ExamDTO("e1", "Đề 1", List.of(), 1);
        ExamDTO secondDTO = new ExamDTO("e2", "Đề 2", List.of(), 2);
        when(repo.getAllUserExams("owner")).thenReturn(List.of(first, second));
        when(responses.convertToExamResponse(first)).thenReturn(firstDTO);
        when(responses.convertToExamResponse(second)).thenReturn(secondDTO);
        assertThat(usecase.getAllUserExams("owner")).containsExactly(firstDTO, secondDTO);
    }

    @Test
    @DisplayName("trả về 404 và NotFoundException khi repository báo owner chưa có đề")
    void test_getAllUserExams_008() {
        NotFoundException failure = new NotFoundException("Danh sách bài kiểm tra trống");
        when(repo.getAllUserExams("owner")).thenThrow(failure);
        assertThatThrownBy(() -> usecase.getAllUserExams("owner")).isSameAs(failure);
        verifyNoInteractions(responses);
    }

    @Test
    @DisplayName("trả về 200 và danh sách rỗng khi repository trả danh sách đề rỗng")
    void test_getAllUserExams_009() {
        when(repo.getAllUserExams("owner")).thenReturn(List.of());
        assertThat(usecase.getAllUserExams("owner")).isEmpty();
        verifyNoInteractions(responses);
    }

    @Test
    @DisplayName(
            "trả về 200 và chi tiết được map khi đọc đúng owner và gom ID câu hỏi của mọi nhóm")
    void test_getExamById_010() {
        ExamEntity exam = new ExamEntity();
        exam.setQuestions(
                List.of(
                        new QuestionExamEntity("Đúng sai", "Nhận biết", List.of("q1", "q2")),
                        new QuestionExamEntity("Trả lời ngắn", "Thông hiểu", List.of("q3"))));
        List<QuestionDTO> found = List.of(new QuestionDTO());
        ExamDetailDTO detail = new ExamDetailDTO("exam", "owner", "Đề", List.of());
        when(repo.getExamById("owner", "exam")).thenReturn(exam);
        when(questions.findByIds(List.of("q1", "q2", "q3"))).thenReturn(found);
        when(responses.convertToExamDetailResponse(exam, found, storage)).thenReturn(detail);
        assertThat(usecase.getExamById("owner", "exam")).isSameAs(detail);
    }

    @Test
    @DisplayName("trả về 404 và NotFoundException và không đọc câu hỏi khi đề không thuộc owner")
    void test_getExamById_011() {
        when(repo.getExamById("other", "exam"))
                .thenThrow(new NotFoundException("Không tồn tại bài kiểm tra"));
        assertThatThrownBy(() -> usecase.getExamById("other", "exam"))
                .isInstanceOf(NotFoundException.class);
        verifyNoInteractions(questions, responses, storage);
    }

    @Test
    @DisplayName("trả về 500 và lỗi câu hỏi và không map chi tiết khi không hydrate được câu hỏi")
    void test_getExamById_012() {
        ExamEntity exam = new ExamEntity();
        exam.setQuestions(List.of());
        when(repo.getExamById("owner", "exam")).thenReturn(exam);
        IllegalStateException failure = new IllegalStateException("read failed");
        when(questions.findByIds(List.of())).thenThrow(failure);
        assertThatThrownBy(() -> usecase.getExamById("owner", "exam")).isSameAs(failure);
        verifyNoInteractions(responses);
    }

    @Test
    @DisplayName("trả về 200 và danh sách gần đây đúng thứ tự repository khi owner có đề")
    void test_getRecentExams_013() {
        ExamEntity first = new ExamEntity();
        first.setId("e2");
        ExamEntity second = new ExamEntity();
        second.setId("e1");
        ExamDTO firstDTO = new ExamDTO("e2", "Mới", List.of(), 2);
        ExamDTO secondDTO = new ExamDTO("e1", "Cũ", List.of(), 1);
        when(repo.getRecentExams("owner")).thenReturn(List.of(first, second));
        when(responses.convertToExamResponse(first)).thenReturn(firstDTO);
        when(responses.convertToExamResponse(second)).thenReturn(secondDTO);
        assertThat(usecase.getRecentExams("owner")).containsExactly(firstDTO, secondDTO);
    }

    @Test
    @DisplayName("trả về 200 và danh sách rỗng khi owner chưa có đề gần đây")
    void test_getRecentExams_014() {
        when(repo.getRecentExams("owner")).thenReturn(List.of());
        assertThat(usecase.getRecentExams("owner")).isEmpty();
        verifyNoInteractions(responses);
    }

    @Test
    @DisplayName("trả về 500 và lỗi repository khi không đọc được đề gần đây")
    void test_getRecentExams_015() {
        IllegalStateException failure = new IllegalStateException("read failed");
        when(repo.getRecentExams("owner")).thenThrow(failure);
        assertThatThrownBy(() -> usecase.getRecentExams("owner")).isSameAs(failure);
        verifyNoInteractions(responses);
    }

    @Test
    @DisplayName("trả về 200 và true và không xóa câu hỏi khi xóa được đề của owner")
    void test_deleteExam_016() {
        when(repo.deleteExam("owner", "exam")).thenReturn(true);
        assertThat(usecase.deleteExam("owner", "exam")).isTrue();
        verify(repo).deleteExam("owner", "exam");
        verifyNoInteractions(questions, storage, drafts);
    }

    @Test
    @DisplayName(
            "trả về 404 và NotFoundException khi đề cần xóa không tồn tại hoặc không thuộc owner")
    void test_deleteExam_017() {
        assertThatThrownBy(() -> usecase.deleteExam("other", "exam"))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Không tìm thấy đề kiểm tra để xóa");
        verify(repo).deleteExam("other", "exam");
    }

    @Test
    @DisplayName("trả về 500 và lỗi repository khi thao tác xóa đề thất bại")
    void test_deleteExam_018() {
        IllegalStateException failure = new IllegalStateException("delete failed");
        when(repo.deleteExam("owner", "exam")).thenThrow(failure);
        assertThatThrownBy(() -> usecase.deleteExam("owner", "exam")).isSameAs(failure);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "chaptersEmpty",
                "lessonsNull",
                "lessonsEmpty",
                "matrixNull",
                "matrixEmpty",
                "detailsEmpty"
            })
    @DisplayName(
            "trả về 422 và UnprocessableEntityException khi snapshot không có đủ dòng ma trận và đặc tả")
    void test_getExamMatrixById_019(String missing) {
        LessonExamEntity lesson =
                new LessonExamEntity(
                        "l",
                        "Bài",
                        List.of(new MatrixItemEntity("Đúng sai", "Thông hiểu", 1)),
                        List.of(
                                new MatrixDetailItemEntity(
                                        "Dạng", "Thông hiểu", "Yêu cầu", "Đúng sai", 1)));
        ChapterExamEntity chapter = new ChapterExamEntity(List.of(lesson), "c", "Chương");
        ExamEntity exam = new ExamEntity();
        exam.setChapters(List.of(chapter));
        switch (missing) {
            case "chaptersEmpty" -> exam.setChapters(List.of());
            case "lessonsNull" -> chapter.setLessons(null);
            case "lessonsEmpty" -> chapter.setLessons(List.of());
            case "matrixNull" -> lesson.setMatrix(null);
            case "matrixEmpty" -> lesson.setMatrix(List.of());
            case "detailsEmpty" -> lesson.setMatrixDetails(List.of());
            default -> throw new IllegalArgumentException(missing);
        }
        when(repo.getExamById("owner", "exam")).thenReturn(exam);
        assertThatThrownBy(() -> usecase.getExamMatrixById("owner", "exam"))
                .isInstanceOf(UnprocessableEntityException.class);
        verifyNoInteractions(questions, drafts, storage);
    }

    @Test
    @DisplayName("trả về 500 và lỗi repository khi không đọc được snapshot đề")
    void test_getExamMatrixById_020() {
        IllegalStateException failure = new IllegalStateException("read failed");
        when(repo.getExamById("owner", "exam")).thenThrow(failure);
        assertThatThrownBy(() -> usecase.getExamMatrixById("owner", "exam")).isSameAs(failure);
    }

    @Test
    @DisplayName(
            "trả về 200 và đề không có errors và giữ đủ snapshot khi nháp có nhiều chương và bài")
    void test_generateExam_021() throws Exception {
        DraftDTO draft = prepareGeneration();
        LessonDraftDTO second =
                new LessonDraftDTO(
                        "l2",
                        "Bài 2",
                        List.of(new MatrixItemDTO("Đúng sai", "Nhận biết", 0)),
                        List.of(
                                new MatrixDetailItemDTO(
                                        "Dạng", "Nhận biết", "Yêu cầu", "Đúng sai", 0)));
        LessonDraftDTO third =
                new LessonDraftDTO("l3", "Bài 3", second.getMatrix(), second.getMatrixDetails());
        LessonExamEntity secondSnapshot = snapshot(second);
        LessonExamEntity thirdSnapshot = snapshot(third);
        draft.setChapters(
                List.of(
                        draft.getChapters().get(0),
                        new ChapterDraftDTO("c2", "Chương 2", List.of(second, third))));
        when(snapshots.lessonDraftDTOToLessonExamEntity(second)).thenReturn(secondSnapshot);
        when(snapshots.lessonDraftDTOToLessonExamEntity(third)).thenReturn(thirdSnapshot);
        List<ChapterResponseDTO> context =
                List.of(
                        new ChapterResponseDTO("c", "Vật lý", "Chương", List.of()),
                        new ChapterResponseDTO("c2", "Vật lý", "Chương 2", List.of()));
        when(chapters.getByIds(List.of("c", "c2"))).thenReturn(context);
        when(questions.generateExamQuestions(eq("FREE"), eq(context), anyList(), eq("owner")))
                .thenReturn(new ExamGeneratedDTO(completeQuestions("q1"), List.of()));
        when(persistence.save(any(ExamEntity.class), anyList())).thenReturn("exam");
        assertThat(usecase.generateExam("draft", "owner", "FREE"))
                .isEqualTo(new ExamGeneratedResponseDTO("exam", List.of()));
        ArgumentCaptor<ExamEntity> saved = ArgumentCaptor.forClass(ExamEntity.class);
        verify(persistence).save(saved.capture(), eq(List.of()));
        assertThat(saved.getValue().getChapters())
                .extracting(ChapterExamEntity::getId)
                .containsExactly("c", "c2");
        assertThat(saved.getValue().getChapters().get(1))
                .isEqualTo(
                        new ChapterExamEntity(
                                List.of(secondSnapshot, thirdSnapshot), "c2", "Chương 2"));
        verify(questions).generateExamQuestions("FREE", context, expectedDetails(), "owner");
    }

    @Test
    @DisplayName(
            "trả về 200 và snapshot đủ trường theo thứ tự chương bài khi có nhiều chương và chương không có lessons")
    void test_getExamMatrixById_022() {
        LessonExamEntity first =
                new LessonExamEntity(
                        "l1",
                        "Bài 1",
                        List.of(new MatrixItemEntity("Đúng sai", "Thông hiểu", 0)),
                        List.of(
                                new MatrixDetailItemEntity(
                                        "Dạng 1", "Thông hiểu", "Yêu cầu 1", "Đúng sai", 0)));
        LessonExamEntity second =
                new LessonExamEntity(
                        "l2",
                        "Bài 2",
                        List.of(new MatrixItemEntity("Trả lời ngắn", "Nhận biết", 2)),
                        List.of(
                                new MatrixDetailItemEntity(
                                        "Dạng 2", "Nhận biết", "Yêu cầu 2", "Trả lời ngắn", 2)));
        ExamEntity exam = new ExamEntity();
        exam.setName("Đề");
        exam.setChapters(
                List.of(
                        new ChapterExamEntity(null, "skip", "Không có bài"),
                        new ChapterExamEntity(List.of(first), "c1", "Chương 1"),
                        new ChapterExamEntity(List.of(second), "c2", "Chương 2")));
        when(repo.getExamById("owner", "exam")).thenReturn(exam);
        assertThat(usecase.getExamMatrixById("owner", "exam"))
                .isEqualTo(
                        new ExamMatrixDTO(
                                "Đề",
                                List.of(
                                        new ExamMatrixDTO.MatrixRowDTO(
                                                "Chương 1", "Bài 1", "Đúng sai", "Thông hiểu", 0),
                                        new ExamMatrixDTO.MatrixRowDTO(
                                                "Chương 2",
                                                "Bài 2",
                                                "Trả lời ngắn",
                                                "Nhận biết",
                                                2)),
                                List.of(
                                        new ExamMatrixDTO.MatrixDetailRowDTO(
                                                "Chương 1",
                                                "Bài 1",
                                                "Đúng sai",
                                                "Thông hiểu",
                                                0,
                                                "Dạng 1",
                                                "Yêu cầu 1"),
                                        new ExamMatrixDTO.MatrixDetailRowDTO(
                                                "Chương 2",
                                                "Bài 2",
                                                "Trả lời ngắn",
                                                "Nhận biết",
                                                2,
                                                "Dạng 2",
                                                "Yêu cầu 2"))));
        verifyNoInteractions(questions, storage, drafts, chapters, snapshots, responses);
    }

    @Test
    @DisplayName("trả về 200 và snapshot đúng thứ tự gồm số lượng 0 khi đề có đủ ma trận và đặc tả")
    void test_getExamMatrixById_023() {
        LessonExamEntity lesson =
                new LessonExamEntity(
                        "l",
                        "Bài tiếng Việt",
                        List.of(
                                new MatrixItemEntity("Đúng sai", "Thông hiểu", 0),
                                new MatrixItemEntity("Nhiều lựa chọn", "Nhận biết", 3)),
                        List.of(
                                new MatrixDetailItemEntity(
                                        "Dạng bài",
                                        "Thông hiểu",
                                        "Yêu cầu cần đạt",
                                        "Đúng sai",
                                        0)));
        ExamEntity exam = new ExamEntity();
        exam.setName("Đề kiểm tra");
        exam.setChapters(List.of(new ChapterExamEntity(List.of(lesson), "c", "Chương 1")));
        when(repo.getExamById("owner", "exam")).thenReturn(exam);

        ExamMatrixDTO result = usecase.getExamMatrixById("owner", "exam");

        assertThat(result.getExamName()).isEqualTo("Đề kiểm tra");
        assertThat(result.getMatrix()).extracting("selectedCount").containsExactly(0, 3);
        assertThat(result.getMatrix().get(0).getChapterName()).isEqualTo("Chương 1");
        assertThat(result.getMatrix().get(0).getLessonName()).isEqualTo("Bài tiếng Việt");
        assertThat(result.getMatrixDetails().get(0).getLearningOutcome())
                .isEqualTo("Yêu cầu cần đạt");
        assertThat(result.getMatrixDetails().get(0).getExerciseType()).isEqualTo("Dạng bài");
        verify(repo).getExamById("owner", "exam");
        verifyNoMoreInteractions(repo);
        verifyNoInteractions(questions, drafts, responses, snapshots, chapters, storage);
    }

    @Test
    @DisplayName("trả về 404 và NotFoundException khi đề không thuộc owner hoặc không tồn tại")
    void test_getExamMatrixById_024() {
        when(repo.getExamById("other", "exam"))
                .thenThrow(new NotFoundException("Không tồn tại bài kiểm tra"));
        assertThatThrownBy(() -> usecase.getExamMatrixById("other", "exam"))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("trả về 422 và UnprocessableEntityException khi đề không có snapshot chương")
    void test_getExamMatrixById_025() {
        when(repo.getExamById("owner", "exam")).thenReturn(new ExamEntity());
        assertThatThrownBy(() -> usecase.getExamMatrixById("owner", "exam"))
                .isInstanceOf(UnprocessableEntityException.class);
    }

    @Test
    @DisplayName("trả về 422 và UnprocessableEntityException khi bài có ma trận nhưng thiếu đặc tả")
    void test_getExamMatrixById_026() {
        LessonExamEntity lesson =
                new LessonExamEntity(
                        "l",
                        "Bài",
                        List.of(new MatrixItemEntity("Đúng sai", "Thông hiểu", 1)),
                        null);
        ExamEntity exam = new ExamEntity();
        exam.setChapters(List.of(new ChapterExamEntity(List.of(lesson), "c", "Chương")));
        when(repo.getExamById("owner", "exam")).thenReturn(exam);
        assertThatThrownBy(() -> usecase.getExamMatrixById("owner", "exam"))
                .isInstanceOf(UnprocessableEntityException.class);
    }

    @Test
    @DisplayName(
            "trả về 422 và UnprocessableEntityException khi bài sau thiếu đặc tả dù bài đầu đủ ma trận")
    void test_getExamMatrixById_027() {
        List<MatrixItemEntity> matrix = List.of(new MatrixItemEntity("Đúng sai", "Thông hiểu", 1));
        LessonExamEntity complete =
                new LessonExamEntity(
                        "l1",
                        "Bài 1",
                        matrix,
                        List.of(
                                new MatrixDetailItemEntity(
                                        "Dạng", "Thông hiểu", "Yêu cầu", "Đúng sai", 1)));
        LessonExamEntity incomplete = new LessonExamEntity("l2", "Bài 2", matrix, List.of());
        ExamEntity exam = new ExamEntity();
        exam.setChapters(
                List.of(new ChapterExamEntity(List.of(complete, incomplete), "c", "Chương")));
        when(repo.getExamById("owner", "exam")).thenReturn(exam);

        assertThatThrownBy(() -> usecase.getExamMatrixById("owner", "exam"))
                .isInstanceOf(UnprocessableEntityException.class)
                .hasMessage("Đề kiểm tra thiếu ma trận hoặc bản đặc tả ma trận đề");
        verifyNoInteractions(questions, storage);
    }

    @Test
    @DisplayName("trả về 400 và BadRequestException khi nháp cũ không có đủ ba loại câu")
    void test_generateExam_028() {
        DraftDTO draft = prepareGeneration();
        draft.setQuestionTypes(List.of("Đúng sai"));
        assertThatThrownBy(() -> usecase.generateExam("draft", "owner", "PLUS"))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(questions);
    }

    @Test
    @DisplayName("trả về 200 và ID gốc và nội dung cùng trạng thái khi đọc nguồn đề đúng owner")
    void test_getPracticeSource_029() {
        ExamEntity exam = new ExamEntity();
        exam.setName("Đề");
        exam.setQuestions(List.of(new QuestionExamEntity("Đúng sai", "Mức", List.of("q"))));
        when(repo.getExamById("owner", "exam")).thenReturn(exam);
        ExamPracticeSourceDTO.QuestionSource q =
                new ExamPracticeSourceDTO.QuestionSource(
                        "q", "Đúng sai", "APPROVED", null, List.of());
        when(questions.findPracticeByIds(List.of("q"))).thenReturn(List.of(q));
        assertThat(usecase.getPracticeSource("owner", "exam").questions()).containsExactly(q);
    }

    @Test
    @DisplayName("trả về 200 và danh sách ID còn nguyên khi câu hỏi gốc đã bị xóa")
    void test_getPracticeSource_030() {
        ExamEntity exam = new ExamEntity();
        exam.setQuestions(List.of(new QuestionExamEntity("Đúng sai", "Mức", List.of("q"))));
        when(repo.getExamById("owner", "exam")).thenReturn(exam);
        when(questions.findPracticeByIds(List.of("q")))
                .thenThrow(new NotFoundException("Không có câu"));
        assertThat(usecase.getPracticeSource("owner", "exam").questionIds()).containsExactly("q");
        assertThat(usecase.getPracticeSource("owner", "exam").questions()).isEmpty();
    }

    @Test
    @DisplayName("trả về 200 và ID đề khi AI chạy ngoài transaction và Telegram chỉ gọi sau commit")
    void test_generateExam_031() throws Exception {
        prepareGeneration();
        ExamTransactionTestSupport.Transactions manager =
                new ExamTransactionTestSupport.Transactions();
        ExamPersistenceService writer =
                ExamTransactionTestSupport.transactional(
                        new ExamPersistenceService(repo, questions),
                        ExamPersistenceService.class,
                        manager);
        ExamUsecase coordinator =
                ExamTransactionTestSupport.transactional(
                        new ExamUsecase(
                                repo, questions, drafts, responses, snapshots, chapters, storage,
                                writer),
                        ExamUsecase.class,
                        manager);
        NewQuestionDTO pending = NewQuestionDTO.builder().id("507f1f77bcf86cd799439011").build();
        try {
            when(questions.generateExamQuestions(eq("PLUS"), anyList(), anyList(), eq("owner")))
                    .thenAnswer(
                            call -> {
                                assertThat(manager.active).isFalse();
                                return new ExamGeneratedDTO(
                                        completeQuestions(pending.getId()),
                                        List.of(),
                                        List.of(pending));
                            });
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new AssertionError(failure);
        }
        doAnswer(
                        call -> {
                            assertThat(manager.active).isTrue();
                            return null;
                        })
                .when(questions)
                .savePendingQuestions(List.of(pending));
        when(repo.saveExam(any()))
                .thenAnswer(
                        call -> {
                            assertThat(manager.active).isTrue();
                            return "exam";
                        });
        doAnswer(
                        call -> {
                            assertThat(manager.active).isFalse();
                            assertThat(manager.commits).isEqualTo(1);
                            return null;
                        })
                .when(questions)
                .notifyGeneratedQuestions(List.of(pending.getId()));
        new org.springframework.transaction.support.TransactionTemplate(manager)
                .executeWithoutResult(
                        status -> {
                            try {
                                assertThat(
                                                coordinator
                                                        .generateExam("draft", "owner", "PLUS")
                                                        .getExamId())
                                        .isEqualTo("exam");
                            } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
                                throw new AssertionError(failure);
                            }
                            assertThat(manager.active).isTrue();
                            status.setRollbackOnly();
                        });
        assertThat(manager.commits).isEqualTo(1);
        assertThat(manager.rollbacks).isEqualTo(1);
        org.mockito.InOrder order = inOrder(questions, repo);
        order.verify(questions)
                .generateExamQuestions(eq("PLUS"), anyList(), anyList(), eq("owner"));
        order.verify(questions).savePendingQuestions(List.of(pending));
        order.verify(repo).saveExam(any());
        order.verify(questions).notifyGeneratedQuestions(List.of(pending.getId()));
    }

    @Test
    @DisplayName(
            "trả về 500 và lỗi AI mà không gọi writer hoặc thông báo khi chuẩn bị câu hỏi thất bại")
    void test_generateExam_032() throws Exception {
        prepareGeneration();
        when(questions.generateExamQuestions(eq("PLUS"), anyList(), anyList(), eq("owner")))
                .thenThrow(new IllegalStateException("provider failure"));
        assertThatThrownBy(() -> usecase.generateExam("draft", "owner", "PLUS"))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(persistence);
        verify(questions, never()).notifyGeneratedQuestions(anyList());
    }

    @Test
    @DisplayName(
            "trả về 500 và lỗi persistence mà không gửi thông báo khi transaction lưu đề thất bại")
    void test_generateExam_033() throws Exception {
        prepareGeneration();
        when(questions.generateExamQuestions(eq("PLUS"), anyList(), anyList(), eq("owner")))
                .thenReturn(new ExamGeneratedDTO(completeQuestions("q1"), List.of()));
        when(persistence.save(any(), anyList()))
                .thenThrow(new IllegalStateException("database failure"));
        assertThatThrownBy(() -> usecase.generateExam("draft", "owner", "PLUS"))
                .isInstanceOf(IllegalStateException.class);
        verify(questions, never()).notifyGeneratedQuestions(anyList());
    }

    @Test
    @DisplayName("trả về 400 và BadRequestException khi nháp chứa ma trận cũ vượt tổng lệnh hỏi")
    void test_generateExam_034() {
        DraftDTO draft = prepareGeneration();
        draft.getChapters().get(0).getLessons().get(0).getMatrix().get(0).setSelectedCount(2);
        assertThatThrownBy(() -> usecase.generateExam("draft", "owner", "FREE"))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(questions, persistence);
    }

    @Test
    @DisplayName("trả về 200 và ID đề và cảnh báo khi FREE còn thiếu câu hỏi")
    void test_generateExam_035() throws Exception {
        prepareGeneration();
        List<String> errors = List.of("Thiếu 1 câu hỏi");
        when(questions.generateExamQuestions(eq("FREE"), anyList(), anyList(), eq("owner")))
                .thenReturn(new ExamGeneratedDTO(List.of(completeQuestions("q1").get(0)), errors));
        when(persistence.save(any(), anyList())).thenReturn("exam");
        assertThat(usecase.generateExam("draft", "owner", "FREE"))
                .isEqualTo(new ExamGeneratedResponseDTO("exam", errors));
    }

    @Test
    @DisplayName("trả về 500 và InternalServerException khi kết quả PLUS thiếu câu so với ma trận")
    void test_generateExam_036() throws Exception {
        prepareGeneration();
        when(questions.generateExamQuestions(eq("PLUS"), anyList(), anyList(), eq("owner")))
                .thenReturn(
                        new ExamGeneratedDTO(
                                List.of(completeQuestions("q1").get(0)), List.of("Thiếu câu")));
        assertThatThrownBy(() -> usecase.generateExam("draft", "owner", "PLUS"))
                .isInstanceOf(InternalServerException.class);
        verifyNoInteractions(persistence);
    }

    @Test
    @DisplayName(
            "trả về 200 và đề chứa 28 câu thực tế và giới hạn truy xuất đúng khi nháp có 40 lệnh hỏi")
    void test_generateExam_037() throws Exception {
        LessonDraftDTO lesson = new LessonDraftDTO("l", "Bài", List.of(), List.of());
        List<ChapterDraftDTO> selected =
                List.of(new ChapterDraftDTO("c", "Chương", List.of(lesson)));
        DraftUtil util = new DraftUtil();
        util.generateMatrix(selected, PracticeModels.TYPES, 40);
        util.generateMatrixDetails(List.of(), List.of(lesson));
        DraftDTO draft =
                new DraftDTO(
                        "draft",
                        "owner",
                        "Đề",
                        40,
                        PracticeModels.TYPES,
                        selected,
                        timestamp,
                        timestamp);
        when(drafts.getDraft("draft", "owner")).thenReturn(draft);
        when(snapshots.lessonDraftDTOToLessonExamEntity(lesson)).thenReturn(snapshot(lesson));
        when(chapters.getByIds(List.of("c")))
                .thenReturn(List.of(new ChapterResponseDTO("c", "Vật lý", "Chương", List.of())));
        when(questions.generateExamQuestions(eq("FREE"), anyList(), anyList(), eq("owner")))
                .thenAnswer(
                        call -> {
                            List<ExamMatrixDetailDTO> requests = call.getArgument(2);
                            List<ExamQuestionGeneratedDTO> groups =
                                    requests.stream()
                                            .map(
                                                    request ->
                                                            new ExamQuestionGeneratedDTO(
                                                                    request.getQuestionType(),
                                                                    request.getDifficultyLevel(),
                                                                    IntStream.range(
                                                                                    0,
                                                                                    request
                                                                                            .getLimit())
                                                                            .mapToObj(
                                                                                    i ->
                                                                                            request
                                                                                                            .getQuestionType()
                                                                                                    + request
                                                                                                            .getDifficultyLevel()
                                                                                                    + i)
                                                                            .toList()))
                                            .toList();
                            return new ExamGeneratedDTO(groups, List.of());
                        });
        when(persistence.save(any(), anyList())).thenReturn("exam");
        assertThat(usecase.generateExam("draft", "owner", "FREE"))
                .isEqualTo(new ExamGeneratedResponseDTO("exam", List.of()));
        ArgumentCaptor<ExamEntity> saved = ArgumentCaptor.forClass(ExamEntity.class);
        verify(persistence).save(saved.capture(), eq(List.of()));
        List<QuestionExamEntity> groups = saved.getValue().getQuestions();
        assertThat(
                        PracticeModels.TYPES.stream()
                                .map(
                                        type ->
                                                groups.stream()
                                                        .filter(
                                                                group ->
                                                                        type.equals(
                                                                                group
                                                                                        .getQuestionType()))
                                                        .mapToInt(
                                                                group ->
                                                                        group.getQuestionIds()
                                                                                .size())
                                                        .sum())
                                .toList())
                .containsExactly(18, 4, 6);
        assertThat(groups.stream().mapToInt(group -> group.getQuestionIds().size()).sum())
                .isEqualTo(28);
        assertThat(saved.getValue().getChapters().get(0).getLessons().get(0))
                .isEqualTo(snapshot(lesson));
    }

    @Test
    @DisplayName(
            "trả về 400 và BadRequestException khi nháp cũ vượt 100 lệnh hỏi trước khi sinh đề")
    void test_generateExam_038() {
        DraftDTO draft =
                new DraftDTO(
                        "draft",
                        "owner",
                        "Đề",
                        101,
                        PracticeModels.TYPES,
                        List.of(),
                        timestamp,
                        timestamp);
        when(drafts.getDraft("draft", "owner")).thenReturn(draft);

        assertThatThrownBy(() -> usecase.generateExam("draft", "owner", "FREE"))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Tối đa 100 lệnh hỏi");
        verifyNoInteractions(questions, persistence);
    }
}
