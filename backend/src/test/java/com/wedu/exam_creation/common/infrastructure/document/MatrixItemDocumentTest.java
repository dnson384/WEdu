package com.wedu.exam_creation.common.infrastructure.document;

import static org.assertj.core.api.Assertions.assertThat;

import org.bson.Document;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;
import org.springframework.data.mongodb.core.convert.NoOpDbRefResolver;
import org.springframework.data.mongodb.core.mapping.MongoMappingContext;

class MatrixItemDocumentTest {
    private MappingMongoConverter converter() throws Exception {
        MongoMappingContext context = new MongoMappingContext();
        context.afterPropertiesSet();
        MappingMongoConverter converter =
                new MappingMongoConverter(NoOpDbRefResolver.INSTANCE, context);
        converter.afterPropertiesSet();
        return converter;
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "draft.domain.entity.MatrixItemEntity",
                "draft.infrastructure.document.MatrixItemDocument",
                "exam.domain.entity.ExamMatrixItemEntity",
                "exam.infrastructure.document.ExamMatrixItemDocument"
            })
    @DisplayName(
            "trả về 200 và ma trận common giữ số lượng 0 khi BSON thiếu metadata hoặc chứa kiểu draft/exam cũ")
    void test_getSelectedCount_001(String legacyType) throws Exception {
        Document bson =
                new Document("questionType", "Đúng sai")
                        .append("difficultyLevel", "Thông hiểu")
                        .append("selectedCount", 0);
        if (!legacyType.isEmpty()) {
            bson.append("_class", "com.wedu.exam_creation." + legacyType);
        }

        MatrixItemDocument result = converter().read(MatrixItemDocument.class, bson);

        assertThat(result).isEqualTo(new MatrixItemDocument("Đúng sai", "Thông hiểu", 0));
    }

    @Test
    @DisplayName(
            "trả về 200 và BSON giữ nguyên fields và giá trị null khi ghi rồi đọc ma trận common")
    void test_getSelectedCount_002() throws Exception {
        MappingMongoConverter converter = converter();
        MatrixItemDocument source = new MatrixItemDocument("Đúng sai", "Thông hiểu", null);
        Document bson = new Document();

        converter.write(source, bson);

        assertThat(bson)
                .containsEntry("questionType", "Đúng sai")
                .containsEntry("difficultyLevel", "Thông hiểu")
                .doesNotContainKey("selectedCount");
        assertThat(bson.keySet())
                .containsExactlyInAnyOrder("questionType", "difficultyLevel", "_class");
        assertThat(converter.read(MatrixItemDocument.class, bson)).isEqualTo(source);
    }
}
