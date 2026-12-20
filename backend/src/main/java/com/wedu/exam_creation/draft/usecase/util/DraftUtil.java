package com.wedu.exam_creation.draft.usecase.util;

import com.wedu.exam_creation.common.dto.chapter.response.BankStatResponseDTO;
import com.wedu.exam_creation.common.dto.chapter.response.ChapterResponseDTO;
import com.wedu.exam_creation.common.dto.chapter.response.LessonDataResponseDTO;
import com.wedu.exam_creation.common.dto.draft.response.ChapterDraftDTO;
import com.wedu.exam_creation.common.dto.draft.response.DraftDTO;
import com.wedu.exam_creation.common.dto.draft.response.LessonDraftDTO;
import com.wedu.exam_creation.common.dto.draft.response.MatrixDetailItemDTO;
import com.wedu.exam_creation.common.dto.draft.response.MatrixItemDTO;
import com.wedu.exam_creation.common.util.MatrixAllocation;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class DraftUtil {
    public void validateMatrix(DraftDTO draft, boolean requireDetails) {
        MatrixAllocation.validateMatrix(
                draft.getChapters(),
                draft.getQuestionTypes(),
                draft.getQuestionsCount(),
                requireDetails);
    }

    public boolean hasMatrix(List<ChapterDraftDTO> chapterData, Integer questionsCount) {
        long currentTotalCommands = 0;

        for (ChapterDraftDTO chapter : chapterData) {
            for (LessonDraftDTO lesson : chapter.getLessons()) {
                if (lesson.getMatrix() != null && !lesson.getMatrix().isEmpty()) {
                    for (MatrixItemDTO matrixItem : lesson.getMatrix()) {
                        currentTotalCommands +=
                                matrixItem.getSelectedCount() != null
                                        ? (long) matrixItem.getSelectedCount()
                                                * MatrixAllocation.weight(
                                                        matrixItem.getQuestionType())
                                        : 0;
                    }
                }
            }
        }

        return currentTotalCommands >= questionsCount;
    }

    public boolean hasMatrixDetail(List<ChapterDraftDTO> chapterData, Integer questionsCount) {
        long currentTotalCommands = 0;

        for (ChapterDraftDTO chapter : chapterData) {
            for (LessonDraftDTO lesson : chapter.getLessons()) {
                if (lesson.getMatrixDetails() != null && !lesson.getMatrixDetails().isEmpty()) {
                    for (MatrixDetailItemDTO detailItem : lesson.getMatrixDetails()) {
                        currentTotalCommands +=
                                detailItem.getSelectedCount() != null
                                        ? (long) detailItem.getSelectedCount()
                                                * MatrixAllocation.weight(
                                                        detailItem.getQuestionType())
                                        : 0;
                    }
                }
            }
        }

        return currentTotalCommands >= questionsCount;
    }

    public void generateMatrix(
            List<ChapterDraftDTO> newDraftChapters,
            List<String> questionTypes,
            Integer questionsCount) {
        List<String> levels = MatrixAllocation.LEVELS;

        List<LessonDraftDTO> allLessons = new ArrayList<>();

        for (ChapterDraftDTO chapter : newDraftChapters) {
            for (LessonDraftDTO lesson : chapter.getLessons()) {
                allLessons.add(lesson);
                lesson.setMatrix(new ArrayList<>());

                // Khởi tạo các item ma trận dựa trực tiếp trên questionTypes truyền vào
                for (String type : questionTypes) {
                    if (!type.equals("Tự luận")) {
                        for (String level : levels) {
                            lesson.getMatrix().add(new MatrixItemDTO(type, level, 0));
                        }
                    }
                }
            }
        }

        if (allLessons.isEmpty() || questionsCount == null || questionsCount <= 0) {
            return;
        }

        MatrixAllocation.Allocation allocation =
                MatrixAllocation.allocate(questionsCount, questionTypes);
        int[] remainingLevels = allocation.levelCommands().clone();
        int lessonIndex = 0;
        String trueFalse = MatrixAllocation.TYPES.get(1);
        int weight = MatrixAllocation.weight(trueFalse);
        int trueFalseQuestions = allocation.typeCommands()[1] / weight;
        int levelIndex = 0;
        for (int i = 0; i < trueFalseQuestions; i++) {
            while (remainingLevels[levelIndex] < weight) {
                levelIndex = (levelIndex + 1) % levels.size();
            }
            addQuestion(
                    allLessons.get(lessonIndex % allLessons.size()),
                    trueFalse,
                    levels.get(levelIndex));
            remainingLevels[levelIndex] -= weight;
            levelIndex = (levelIndex + 1) % levels.size();
            lessonIndex++;
        }

        levelIndex = 0;
        for (int typeIndex : List.of(0, 2)) {
            String type = MatrixAllocation.TYPES.get(typeIndex);
            for (int i = 0; i < allocation.typeCommands()[typeIndex]; i++) {
                while (remainingLevels[levelIndex] == 0) {
                    levelIndex++;
                }
                addQuestion(
                        allLessons.get(lessonIndex % allLessons.size()),
                        type,
                        levels.get(levelIndex));
                remainingLevels[levelIndex]--;
                lessonIndex++;
            }
        }
    }

    private void addQuestion(LessonDraftDTO lesson, String type, String level) {
        MatrixItemDTO item =
                lesson.getMatrix().stream()
                        .filter(
                                row ->
                                        row.getQuestionType().equals(type)
                                                && row.getDifficultyLevel().equals(level))
                        .findFirst()
                        .orElseThrow();
        item.setSelectedCount(item.getSelectedCount() + 1);
    }

    public void generateMatrixDetails(
            List<ChapterResponseDTO> categories, List<LessonDraftDTO> allDraftLessons) {
        Map<String, LessonDataResponseDTO> cateMap = new HashMap<>();
        if (categories != null) {
            for (ChapterResponseDTO cate : categories) {
                if (cate.getLessons() != null) {
                    for (LessonDataResponseDTO lesson : cate.getLessons()) {
                        cateMap.put(lesson.getId(), lesson);
                    }
                }
            }
        }

        // Phân bổ ma trận đặc tả
        for (LessonDraftDTO lessonDraft : allDraftLessons) {
            if (lessonDraft.getMatrix() == null || lessonDraft.getMatrix().isEmpty()) {
                continue;
            }

            LessonDataResponseDTO lessonData = cateMap.get(lessonDraft.getId());
            List<MatrixDetailItemDTO> matrixDetailItems = new ArrayList<>();

            Set<String> allOutcomes = new LinkedHashSet<>();
            Set<String> allExTypes = new LinkedHashSet<>();

            if (lessonData != null && lessonData.getBankStats() != null) {
                for (BankStatResponseDTO stat : lessonData.getBankStats()) {
                    if (stat.getLearningOutcomes() != null) {
                        allOutcomes.addAll(stat.getLearningOutcomes());
                    }
                    if (stat.getExerciseType() != null) {
                        allExTypes.add(stat.getExerciseType());
                    }
                }
            }

            if (allOutcomes.isEmpty()) allOutcomes.add("Kiến thức tổng hợp");
            if (allExTypes.isEmpty()) allExTypes.add("Chưa phân loại");

            // Xử lý từng ô trong ma trận tổng
            for (MatrixItemDTO matrixItem : lessonDraft.getMatrix()) {
                int neededCount =
                        matrixItem.getSelectedCount() != null ? matrixItem.getSelectedCount() : 0;
                String targetType = matrixItem.getQuestionType();
                String targetLevel = matrixItem.getDifficultyLevel();

                List<MatrixDetailItemDTO> targetDetails = new ArrayList<>();

                for (String outcome : allOutcomes) {
                    for (String exType : allExTypes) {
                        MatrixDetailItemDTO dto = new MatrixDetailItemDTO();
                        dto.setQuestionType(targetType);
                        dto.setDifficultyLevel(targetLevel);
                        dto.setExerciseType(exType);
                        dto.setLearningOutcome(outcome);
                        dto.setSelectedCount(0); // Khởi tạo bằng 0

                        targetDetails.add(dto);
                    }
                }

                if (neededCount > 0) {
                    for (int i = 0; i < neededCount; i++) {
                        MatrixDetailItemDTO target = targetDetails.get(i % targetDetails.size());
                        target.setSelectedCount(target.getSelectedCount() + 1);
                    }
                }

                // Đẩy vào danh sách detail chung của bài học
                matrixDetailItems.addAll(targetDetails);
            }
            lessonDraft.setMatrixDetails(matrixDetailItems);
        }
    }
}
