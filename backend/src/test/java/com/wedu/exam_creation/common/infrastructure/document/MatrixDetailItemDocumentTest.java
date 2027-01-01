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

class MatrixDetailItemDocumentTest {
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
                "draft.domain.entity.MatrixDetailItemEntity",
                "draft.infrastructure.document.MatrixDetailItemDocument",
                "exam.domain.entity.ExamMatrixDetailItemEntity",
                "exam.infrastructure.document.ExamMatrixDetailItemDocument"
            })
    @DisplayName(
            "trả về 200 và đặc tả common đầy đủ khi BSON thiếu metadata hoặc chứa kiểu draft/exam cũ")
    void test_getSelectedCount_001(String legacyType) throws Exception {
        Document bson =
                new Document("exerciseType", "Dạng bài")
                        .append("difficultyLevel", "Thông hiểu")
                        .append("learningOutcome", "Yêu cầu cần đạt")
                        .append("questionType", "Đúng sai")
                        .append("selectedCount", 0);
        if (!legacyType.isEmpty()) {
            bson.append("_class", "com.wedu.exam_creation." + legacyType);
        }

        MatrixDetailItemDocument result = converter().read(MatrixDetailItemDocument.class, bson);

        assertThat(result)
                .isEqualTo(
                        new MatrixDetailItemDocument(
                                "Dạng bài", "Thông hiểu", "Yêu cầu cần đạt", "Đúng sai", 0));
    }

    @Test
    @DisplayName(
            "trả về 200 và BSON giữ nguyên fields khi ghi rồi đọc đặc tả common có số lượng dương")
    void test_getSelectedCount_002() throws Exception {
        MappingMongoConverter converter = converter();
        MatrixDetailItemDocument source =
                new MatrixDetailItemDocument(
                        "Dạng bài", "Thông hiểu", "Yêu cầu cần đạt", "Đúng sai", 3);
        Document bson = new Document();

        converter.write(source, bson);

        assertThat(bson.keySet())
                .containsExactlyInAnyOrder(
                        "exerciseType",
                        "difficultyLevel",
                        "learningOutcome",
                        "questionType",
                        "selectedCount",
                        "_class");
        assertThat(converter.read(MatrixDetailItemDocument.class, bson)).isEqualTo(source);
    }
}
