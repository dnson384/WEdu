package com.wedu.exam_creation.practice.usecase;

import com.wedu.exam_creation.practice.domain.ExamAttemptEntity;
import com.wedu.exam_creation.practice.domain.IPracticeRepository;
import com.wedu.exam_creation.practice.domain.PracticeModels.Question;
import com.wedu.exam_creation.practice.domain.PracticeModels.Result;
import com.wedu.exam_creation.practice.domain.QuestionAnswerEntity;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
public class PracticeJobs {
    private static final Logger LOG = LoggerFactory.getLogger(PracticeJobs.class);
    private final IPracticeRepository repo;
    private final PracticeGradingService grading;

    public PracticeJobs(IPracticeRepository repo, PracticeGradingService grading) {
        this.repo = repo;
        this.grading = grading;
    }

    @Scheduled(fixedDelay = 2000, scheduler = "practiceScheduler")
    public void gradeAttempts() {
        repo.expireAnswerClaims(Instant.now());
        repo.expireAttemptClaims(Instant.now());
        for (int i = 0; i < 20 && repo.scheduleRegrade(); i++) {
            // Each committed answer change schedules its affected attempts.
        }
        for (int i = 0; i < 20; i++) {
            ExamAttemptEntity a = null;
            try {
                a = repo.claimAttempt(Instant.now());
                if (a == null) return;
                List<QuestionAnswerEntity> answers = new ArrayList<>();
                for (Question q : a.getQuestions()) {
                    answers.add(repo.findAnswer(q.id()));
                }
                Result result =
                        grading.grade(a, answers, Instant.now(), TimeUnit.MINUTES.toNanos(5));
                String message =
                        answers.stream()
                                .filter(value -> value != null && value.getMessage() != null)
                                .map(QuestionAnswerEntity::getMessage)
                                .findFirst()
                                .orElse("Bài đã lưu, đang chờ đủ đáp án.");
                repo.finishAttempt(
                        a.getId(),
                        a.getClaimToken(),
                        result,
                        result == null ? message : null,
                        Instant.now());
            } catch (RuntimeException failure) {
                LOG.warn("Practice grading unavailable: {}", failure.getClass().getSimpleName());
                if (a != null)
                    repo.finishAttempt(
                            a.getId(),
                            a.getClaimToken(),
                            null,
                            "Chưa thể chấm bài; hệ thống sẽ kiểm tra lại.",
                            Instant.now());
            }
        }
    }
}
