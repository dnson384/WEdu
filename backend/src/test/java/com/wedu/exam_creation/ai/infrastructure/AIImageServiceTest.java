package com.wedu.exam_creation.ai.infrastructure;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.wedu.exam_creation.common.exception.BadRequestException;
import java.io.ByteArrayInputStream;
import java.util.Base64;
import org.junit.jupiter.api.*;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;

class AIImageServiceTest {
    private final S3Client s3 = mock(S3Client.class);
    private final AIImageService images = new AIImageService(s3, "test-bucket");

    @Test
    @DisplayName("trả về 200 và data URL PNG khi đọc ảnh hợp lệ từ S3")
    void test_dataUrl_001() {
        byte[] png =
                Base64.getDecoder()
                        .decode(
                                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aD1sAAAAASUVORK5CYII=");
        when(s3.getObject(any(GetObjectRequest.class)))
                .thenReturn(
                        new ResponseInputStream<>(
                                GetObjectResponse.builder().build(),
                                new ByteArrayInputStream(png)));
        assertThat(images.dataUrl("media/graph.png")).startsWith("data:image/png;base64,");
    }

    @Test
    @DisplayName("trả về 400 và BadRequestException khi key ảnh là URL bên ngoài hoặc vượt thư mục")
    void test_dataUrl_002() {
        for (String key :
                java.util.List.of(
                        "https://outside.invalid/a.png", "media/../private", "avatar/photo.png"))
            assertThatThrownBy(() -> images.dataUrl(key)).isInstanceOf(BadRequestException.class);
        verifyNoInteractions(s3);
    }

    @Test
    @DisplayName("trả về 400 và BadRequestException khi object không phải ảnh hoặc vượt dung lượng")
    void test_dataUrl_003() {
        when(s3.getObject(any(GetObjectRequest.class)))
                .thenReturn(
                        new ResponseInputStream<>(
                                GetObjectResponse.builder().build(),
                                new ByteArrayInputStream(new byte[] {1, 2, 3})),
                        new ResponseInputStream<>(
                                GetObjectResponse.builder().build(),
                                new ByteArrayInputStream(new byte[5 * 1024 * 1024 + 1])));
        assertThatThrownBy(() -> images.dataUrl("media/invalid.png"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> images.dataUrl("media/large.png"))
                .isInstanceOf(BadRequestException.class);
    }
}
