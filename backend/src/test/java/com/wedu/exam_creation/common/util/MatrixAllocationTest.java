package com.wedu.exam_creation.common.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wedu.exam_creation.common.dto.draft.response.ChapterDraftDTO;
import com.wedu.exam_creation.common.dto.draft.response.LessonDraftDTO;
import com.wedu.exam_creation.common.dto.draft.response.MatrixDetailItemDTO;
import com.wedu.exam_creation.common.exception.BadRequestException;
import com.wedu.exam_creation.draft.usecase.util.DraftUtil;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MatrixAllocationTest {
    @Test
    @DisplayName("trả về 200 và phân bổ chính xác hai nhóm tỷ lệ khi tổng lệnh hỏi bằng 40 hoặc 80")
    void test_allocate_001() {
        for (int multiplier : List.of(1, 2)) {
            MatrixAllocation.Allocation allocation =
                    MatrixAllocation.allocate(40 * multiplier, MatrixAllocation.TYPES);
            assertThat(allocation.typeCommands())
                    .containsExactly(18 * multiplier, 16 * multiplier, 6 * multiplier);
            assertThat(allocation.levelCommands())
                    .containsExactly(
                            16 * multiplier, 12 * multiplier, 9 * multiplier, 3 * multiplier);
        }
    }

    @Test
    @DisplayName("trả về 200 và phân bổ khả thi có sai lệch nhỏ nhất khi tổng lệnh hỏi thay đổi")
    void test_allocate_002() {
        for (int total = 3; total <= 80; total++) {
            MatrixAllocation.Allocation allocation =
                    MatrixAllocation.allocate(total, MatrixAllocation.TYPES);
            int[] types = allocation.typeCommands();
            int[] levels = allocation.levelCommands();
            assertThat(Arrays.stream(types).sum()).isEqualTo(total);
            assertThat(Arrays.stream(levels).sum()).isEqualTo(total);
            assertThat(Arrays.stream(types).allMatch(count -> count >= 0)).isTrue();
            assertThat(Arrays.stream(levels).allMatch(count -> count >= 0)).isTrue();
            assertThat(types[1] % 4).isZero();
            assertThat(Arrays.stream(levels).map(count -> count / 4).sum())
                    .isGreaterThanOrEqualTo(types[1] / 4);

            long typeError = error(types, new int[] {450, 400, 150}, total);
            long minimumTypeError = Long.MAX_VALUE;
            for (int trueFalse = 0; trueFalse <= total; trueFalse += 4) {
                for (int multiple = 0; multiple <= total - trueFalse; multiple++) {
                    int[] candidate = {multiple, trueFalse, total - trueFalse - multiple};
                    minimumTypeError =
                            Math.min(
                                    minimumTypeError,
                                    error(candidate, new int[] {450, 400, 150}, total));
                }
            }
            assertThat(typeError).as("N=%s", total).isEqualTo(minimumTypeError);

            long levelError = error(levels, new int[] {400, 300, 225, 75}, total);
            long minimumLevelError = Long.MAX_VALUE;
            for (int known = 0; known <= total; known++) {
                for (int understood = 0; understood <= total - known; understood++) {
                    for (int applied = 0; applied <= total - known - understood; applied++) {
                        int advanced = total - known - understood - applied;
                        if (known / 4 + understood / 4 + applied / 4 + advanced / 4 < types[1] / 4)
                            continue;
                        int[] candidate = {known, understood, applied, advanced};
                        minimumLevelError =
                                Math.min(
                                        minimumLevelError,
                                        error(candidate, new int[] {400, 300, 225, 75}, total));
                    }
                }
            }
            assertThat(levelError).as("N=%s", total).isEqualTo(minimumLevelError);
        }
    }

    @Test
    @DisplayName("trả về 400 và BadRequestException khi đặc tả không khớp ô ma trận")
    void test_validateMatrix_003() {
        LessonDraftDTO lesson = new LessonDraftDTO("lesson", "Bài", List.of(), List.of());
        List<ChapterDraftDTO> chapters =
                List.of(new ChapterDraftDTO("chapter", "Chương", List.of(lesson)));
        DraftUtil util = new DraftUtil();
        util.generateMatrix(chapters, MatrixAllocation.TYPES, 40);
        util.generateMatrixDetails(List.of(), List.of(lesson));
        MatrixAllocation.validateMatrix(chapters, MatrixAllocation.TYPES, 40, true);
        MatrixDetailItemDTO row =
                lesson.getMatrixDetails().stream()
                        .filter(item -> item.getSelectedCount() > 0)
                        .findFirst()
                        .orElseThrow();
        row.setSelectedCount(row.getSelectedCount() + 1);
        assertThatThrownBy(
                        () ->
                                MatrixAllocation.validateMatrix(
                                        chapters, MatrixAllocation.TYPES, 40, true))
                .isInstanceOf(BadRequestException.class);
    }

    private long error(int[] counts, int[] ratios, int total) {
        long result = 0;
        for (int i = 0; i < counts.length; i++) {
            long delta = 1000L * counts[i] - (long) ratios[i] * total;
            result += delta * delta;
        }
        return result;
    }

    @Test
    @DisplayName("trả về 200 và điểm tối đa 4,5/4/1,5 khi lấy điểm theo tỷ lệ định dạng hiện tại")
    void test_pointsForType_004() {
        assertThat(MatrixAllocation.pointsForType("Nhiều lựa chọn")).isEqualByComparingTo("4.5");
        assertThat(MatrixAllocation.pointsForType("Đúng sai")).isEqualByComparingTo("4");
        assertThat(MatrixAllocation.pointsForType("Trả lời ngắn")).isEqualByComparingTo("1.5");
    }

    @Test
    @DisplayName("trả về 400 và BadRequestException khi loại câu hỏi không thuộc cấu hình điểm")
    void test_pointsForType_005() {
        assertThatThrownBy(() -> MatrixAllocation.pointsForType("Tự luận"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> MatrixAllocation.pointsForType(null))
                .isInstanceOf(BadRequestException.class);
    }
}
