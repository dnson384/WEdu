package com.wedu.exam_creation.user.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wedu.exam_creation.user.infrastructure.document.UserDocument;
import org.bson.Document;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexDefinition;
import org.springframework.data.mongodb.core.index.IndexOperations;

class UserIndexConfigTest {
    @Test
    @DisplayName(
            "trả về 200 và không có ngoại lệ khi tạo index phục vụ cập nhật tài khoản PLUS hết hạn")
    void test_indexes_001() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        IndexOperations operations = mock(IndexOperations.class);
        when(mongo.indexOps(UserDocument.class)).thenReturn(operations);

        new UserIndexConfig(mongo).indexes();

        ArgumentCaptor<IndexDefinition> index = ArgumentCaptor.forClass(IndexDefinition.class);
        verify(operations).ensureIndex(index.capture());
        assertThat(index.getValue().getIndexKeys())
                .isEqualTo(new Document("accountType", 1).append("plusExpiresAt", 1));
    }
}
