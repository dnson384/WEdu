package com.wedu.exam_creation.ai.infrastructure;

import com.wedu.exam_creation.common.exception.BadRequestException;
import com.wedu.exam_creation.moderator.usecase.QuestionImageReference;
import java.io.IOException;
import java.util.Base64;
import org.apache.tika.Tika;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

@Service
public class AIImageService {
    private final S3Client s3;
    private final String bucket;

    public AIImageService(S3Client s3, @Value("${aws.bucketName}") String bucket) {
        this.s3 = s3;
        this.bucket = bucket;
    }

    public String dataUrl(String key) {
        if (!QuestionImageReference.isStoredKey(key))
            throw new BadRequestException(
                    "Ảnh chưa phải dữ liệu S3 hợp lệ; cần moderator kiểm tra");
        try (ResponseInputStream<GetObjectResponse> stream =
                s3.getObject(GetObjectRequest.builder().bucket(bucket).key(key).build())) {
            byte[] data = stream.readNBytes(5 * 1024 * 1024 + 1);
            if (data.length == 0 || data.length > 5 * 1024 * 1024)
                throw new BadRequestException("Ảnh phải có dung lượng không quá 5 MiB");
            String mime = new Tika().detect(data);
            if (!java.util.Set.of("image/jpeg", "image/png", "image/webp", "image/gif")
                    .contains(mime))
                throw new BadRequestException("Ảnh không có định dạng AI hỗ trợ");
            return "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(data);
        } catch (IOException failure) {
            throw new BadRequestException("Không thể đọc dữ liệu ảnh");
        }
    }
}
