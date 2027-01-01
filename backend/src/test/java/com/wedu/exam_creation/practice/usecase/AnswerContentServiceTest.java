package com.wedu.exam_creation.practice.usecase;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.wedu.exam_creation.common.dto.question.response.*;
import com.wedu.exam_creation.common.exception.*;
import com.wedu.exam_creation.practice.domain.PracticeModels.Answer;
import com.wedu.exam_creation.storage.service.S3Service;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.util.*;

class AnswerContentServiceTest {
    private final S3Service storage = mock(S3Service.class);
    private final AnswerContentService service = new AnswerContentService(storage);

    private ContentDTO content(
            String template, Map<String, String> math, Map<String, String> images) {
        return new ContentDTO(template, new VariablesDTO(math, images));
    }

    private Answer answer(ContentDTO content) {
        return new Answer(0, null, null, null, null, null, null, content);
    }

    @Test
    @DisplayName("trả về 200 và nội dung template thuần khi đọc lời giải chuỗi cũ")
    void test_content_001() {
        Answer old = new Answer(0, null, null, null, null, null, "Lời giải cũ");
        assertThat(AnswerContentService.content(old).getTemplate()).isEqualTo("Lời giải cũ");
        assertThat(AnswerContentService.content(old).getVariables().getMath()).isEmpty();
    }

    @Test
    @DisplayName("trả về 200 và không có ngoại lệ khi template khớp công thức và ảnh lưu trữ")
    void test_validate_002() {
        assertThatCode(
                        () ->
                                AnswerContentService.validate(
                                        content(
                                                "<math_0> <img_0>",
                                                Map.of("math_0", "F=ma"),
                                                Map.of("img_0", "media/a.png"))))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName(
            "trả về 400 và BadRequestException khi tham chiếu thiếu variables hoặc sai cú pháp")
    void test_validate_003() {
        for (String template : List.of("<math_0>", "<img_0>", "<math_bad>", "")) {
            assertThatThrownBy(
                            () ->
                                    AnswerContentService.validate(
                                            content(template, Map.of(), Map.of())))
                    .isInstanceOf(BadRequestException.class);
        }
    }

    @Test
    @DisplayName("trả về 400 và BadRequestException khi variables dư hoặc ảnh là URL bên ngoài")
    void test_validate_004() {
        assertThatThrownBy(
                        () ->
                                AnswerContentService.validate(
                                        content("Text", Map.of("math_0", "x"), Map.of())))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(
                        () ->
                                AnswerContentService.validate(
                                        content(
                                                "<img_0>",
                                                Map.of(),
                                                Map.of("img_0", "https://evil.invalid/a.png"))))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    @DisplayName(
            "trả về 200 và bản hiển thị có URL mà không đổi S3 key gốc khi đọc đáp án chứa ảnh")
    void test_display_005() {
        ContentDTO c =
                content("<img_0> <math_0>", Map.of("math_0", "x"), Map.of("img_0", "media/a.png"));
        when(storage.generatePresignedUrl("media/a.png"))
                .thenReturn("https://example.invalid/signed");
        Answer displayed = service.display(answer(c));
        assertThat(displayed.content().getVariables().getImage())
                .containsEntry("img_0", "https://example.invalid/signed");
        assertThat(c.getVariables().getImage()).containsEntry("img_0", "media/a.png");
        assertThat(displayed.content().getVariables().getMath()).containsEntry("math_0", "x");
    }

    @Test
    @DisplayName("trả về 200 và đáp án giữ ảnh cũ khi moderator sửa nội dung mà không tải ảnh mới")
    void test_prepareEdit_006() {
        Answer original =
                answer(content("<img_0>", Map.of(), Map.of("img_0", "media/original.png")));
        Answer input =
                answer(
                        content(
                                "Sửa <img_0>",
                                Map.of(),
                                Map.of("img_0", "https://ignored.invalid")));
        Answer saved =
                service.prepareEdit(
                        input, original, new LinkedMultiValueMap<>(), new ArrayList<>());
        assertThat(saved.content().getVariables().getImage())
                .containsEntry("img_0", "media/original.png");
        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName("trả về 200 và S3 key mới khi moderator tải ảnh khớp tham chiếu")
    void test_prepareEdit_007() throws Exception {
        MockMultipartFile file =
                new MockMultipartFile("content.img_0", "a.png", "image/png", new byte[] {1});
        MultiValueMap<String, org.springframework.web.multipart.MultipartFile> files =
                new LinkedMultiValueMap<>();
        files.add("content.img_0", file);
        when(storage.uploadImageFile(file, "media/answers", 5)).thenReturn("media/answers/new.png");
        List<String> created = new ArrayList<>();
        Answer saved =
                service.prepareEdit(
                        answer(content("<img_0>", Map.of(), Map.of())), null, files, created);
        assertThat(saved.content().getVariables().getImage())
                .containsEntry("img_0", "media/answers/new.png");
        assertThat(created).containsExactly("media/answers/new.png");
    }

    @Test
    @DisplayName("trả về 400 và BadRequestException trước tải ảnh khi file không có tham chiếu")
    void test_prepareEdit_008() {
        MultiValueMap<String, org.springframework.web.multipart.MultipartFile> files =
                new LinkedMultiValueMap<>();
        files.add("content.img_0", new MockMultipartFile("content.img_0", new byte[] {1}));
        assertThatThrownBy(
                        () ->
                                service.prepareEdit(
                                        answer(content("Text", Map.of(), Map.of())),
                                        null,
                                        files,
                                        new ArrayList<>()))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName("trả về 400 và BadRequestException khi ảnh mới thiếu file dù client gửi S3 key")
    void test_prepareEdit_009() {
        assertThatThrownBy(
                        () ->
                                service.prepareEdit(
                                        answer(
                                                content(
                                                        "<img_0>",
                                                        Map.of(),
                                                        Map.of("img_0", "media/foreign.png"))),
                                        null,
                                        new LinkedMultiValueMap<>(),
                                        new ArrayList<>()))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName("trả về 500 và InternalServerException khi storage không tải được ảnh")
    void test_prepareEdit_010() throws Exception {
        MockMultipartFile file = new MockMultipartFile("content.img_0", new byte[] {1});
        MultiValueMap<String, org.springframework.web.multipart.MultipartFile> files =
                new LinkedMultiValueMap<>();
        files.add("content.img_0", file);
        when(storage.uploadImageFile(file, "media/answers", 5))
                .thenThrow(new java.io.IOException("unavailable"));
        assertThatThrownBy(
                        () ->
                                service.prepareEdit(
                                        answer(content("<img_0>", Map.of(), Map.of())),
                                        null,
                                        files,
                                        new ArrayList<>()))
                .isInstanceOf(InternalServerException.class);
    }

    @Test
    @DisplayName("trả về 200 và không có ngoại lệ và tiếp tục dọn ảnh khi một lần xóa ảnh thất bại")
    void test_cleanup_011() {
        doThrow(new IllegalStateException()).when(storage).deleteFile("media/one.png");
        assertThatCode(() -> service.cleanup(List.of("media/one.png", "media/two.png")))
                .doesNotThrowAnyException();
        verify(storage).deleteFile("media/two.png");
    }

    @Test
    @DisplayName("trả về 400 và BadRequestException khi công thức rỗng hoặc nội dung vượt giới hạn")
    void test_validate_012() {
        assertThatThrownBy(
                        () ->
                                AnswerContentService.validate(
                                        content("<math_0>", Map.of("math_0", ""), Map.of())))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(
                        () ->
                                AnswerContentService.validate(
                                        content("x".repeat(50001), Map.of(), Map.of())))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    @DisplayName("trả về 400 và BadRequestException khi một tham chiếu nhận file trùng hoặc rỗng")
    void test_prepareEdit_013() {
        MultiValueMap<String, org.springframework.web.multipart.MultipartFile> files =
                new LinkedMultiValueMap<>();
        files.add("content.img_0", new MockMultipartFile("content.img_0", new byte[] {}));
        assertThatThrownBy(
                        () ->
                                service.prepareEdit(
                                        answer(content("<img_0>", Map.of(), Map.of())),
                                        null,
                                        files,
                                        new ArrayList<>()))
                .isInstanceOf(BadRequestException.class);
        files.clear();
        files.add("content.img_0", new MockMultipartFile("content.img_0", new byte[] {1}));
        files.add("content.img_0", new MockMultipartFile("content.img_0", new byte[] {2}));
        assertThatThrownBy(
                        () ->
                                service.prepareEdit(
                                        answer(content("<img_0>", Map.of(), Map.of())),
                                        null,
                                        files,
                                        new ArrayList<>()))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName("trả về 400 và BadRequestException khi số ảnh tải vượt mười")
    void test_prepareEdit_014() {
        MultiValueMap<String, org.springframework.web.multipart.MultipartFile> files =
                new LinkedMultiValueMap<>();
        for (int i = 0; i < 11; i++)
            files.add("content.img_" + i, new MockMultipartFile("file", new byte[] {1}));
        assertThatThrownBy(
                        () ->
                                service.prepareEdit(
                                        answer(content("Text", Map.of(), Map.of())),
                                        null,
                                        files,
                                        new ArrayList<>()))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName("trả về 400 và BadRequestException khi kích thước ảnh vượt năm MiB")
    void test_prepareEdit_015() {
        org.springframework.web.multipart.MultipartFile file =
                mock(org.springframework.web.multipart.MultipartFile.class);
        when(file.getSize()).thenReturn(5L * 1024 * 1024 + 1);
        MultiValueMap<String, org.springframework.web.multipart.MultipartFile> files =
                new LinkedMultiValueMap<>();
        files.add("content.img_0", file);
        assertThatThrownBy(
                        () ->
                                service.prepareEdit(
                                        answer(content("<img_0>", Map.of(), Map.of())),
                                        null,
                                        files,
                                        new ArrayList<>()))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(storage);
    }
}
