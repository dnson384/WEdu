package com.wedu.exam_creation.practice.domain;

import com.wedu.exam_creation.practice.domain.PracticeModels.Question;
import com.wedu.exam_creation.practice.domain.PracticeModels.Response;
import com.wedu.exam_creation.practice.domain.PracticeModels.Result;
import com.wedu.exam_creation.practice.domain.PracticeModels.ShortAnswerEvaluation;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

@Data
public class ExamAttemptEntity {
    private String id;
    private String userId;
    private String examId;
    private String examName;
    private String submissionKey;
    private String submissionHash;
    private List<Question> questions;
    private List<Response> responses;
    private Instant submittedAt;
    private String status;
    private Result result;
    private List<Result> history = new ArrayList<>();
    private List<ShortAnswerEvaluation> shortAnswerEvaluations = new ArrayList<>();
    private String message;
    private Instant nextProcessAt;
    private String claimToken;
}
