package com.wedu.exam_creation.user.infrastructure;

import com.wedu.exam_creation.user.infrastructure.document.UserDocument;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;

@Configuration
public class UserIndexConfig {
    private final MongoTemplate mongo;

    public UserIndexConfig(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void indexes() {
        mongo.indexOps(UserDocument.class)
                .ensureIndex(
                        new Index()
                                .on("accountType", Sort.Direction.ASC)
                                .on("plusExpiresAt", Sort.Direction.ASC));
    }
}
