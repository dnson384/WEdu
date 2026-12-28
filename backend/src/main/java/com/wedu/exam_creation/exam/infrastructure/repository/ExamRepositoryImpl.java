package com.wedu.exam_creation.exam.infrastructure.repository;

import com.mongodb.client.result.DeleteResult;
import com.wedu.exam_creation.common.exception.InternalServerException;
import com.wedu.exam_creation.common.exception.NotFoundException;
import com.wedu.exam_creation.exam.domain.entity.ExamEntity;
import com.wedu.exam_creation.exam.domain.repository.IExamRepository;
import com.wedu.exam_creation.exam.infrastructure.document.ExamDocument;
import com.wedu.exam_creation.exam.infrastructure.mapper.ExamMapper;
import java.util.List;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ExamRepositoryImpl implements IExamRepository {
    private final MongoTemplate mongoTemplate;
    private final ExamMapper mapper;

    public ExamRepositoryImpl(MongoTemplate mongoTemplate, ExamMapper mapper) {
        this.mongoTemplate = mongoTemplate;
        this.mapper = mapper;
    }

    @Override
    public String saveExam(ExamEntity entity) {
        ExamDocument doc = mapper.entityToDocument(entity);
        ExamDocument result = mongoTemplate.insert(doc);
        return result.getId();
    }

    @Override
    public ExamEntity getExamById(String userId, String examId) {
        Criteria criteria =
                new Criteria()
                        .andOperator(
                                Criteria.where("_id").is(examId),
                                Criteria.where("userId").is(userId));

        Query query = new Query(criteria);

        ExamDocument exam = mongoTemplate.findOne(query, ExamDocument.class);

        if (exam == null) {
            throw new NotFoundException("Không tồn tại bài kiểm tra");
        }

        return mapper.docToEntity(exam);
    }

    @Override
    public List<ExamEntity> getAllUserExams(String userId) {
        Query query = new Query(Criteria.where("userId").is(userId));
        List<ExamDocument> exams = mongoTemplate.find(query, ExamDocument.class);

        if (exams.isEmpty()) {
            throw new NotFoundException("Danh sách bài kiểm tra trống");
        }

        return exams.stream().map(mapper::docToEntity).toList();
    }

    @Override
    public List<ExamEntity> getRecentExams(String userId) {
        Query query =
                new Query(Criteria.where("userId").is(userId))
                        .with(Sort.by(Sort.Direction.DESC, "updatedAt"))
                        .limit(5);

        List<ExamDocument> examDocuments = mongoTemplate.find(query, ExamDocument.class);

        return examDocuments.stream().map(mapper::docToEntity).toList();
    }

    @Override
    @Transactional
    public boolean deleteExam(String userId, String examId) {
        Criteria criteria =
                new Criteria()
                        .andOperator(
                                Criteria.where("userId").is(userId),
                                Criteria.where("_id").is(examId));

        Query query = new Query(criteria);
        DeleteResult result = mongoTemplate.remove(query, ExamDocument.class);

        if (result.getDeletedCount() > 1) {
            throw new InternalServerException("Xóa quá giới hạn. Yêu cầu Rollback!");
        }

        return result.getDeletedCount() == 1;
    }
}
