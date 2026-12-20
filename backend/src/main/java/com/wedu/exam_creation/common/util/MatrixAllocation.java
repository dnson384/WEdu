package com.wedu.exam_creation.common.util;

import com.wedu.exam_creation.common.dto.draft.response.ChapterDraftDTO;
import com.wedu.exam_creation.common.dto.draft.response.LessonDraftDTO;
import com.wedu.exam_creation.common.dto.draft.response.MatrixDetailItemDTO;
import com.wedu.exam_creation.common.dto.draft.response.MatrixItemDTO;
import com.wedu.exam_creation.common.exception.BadRequestException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class MatrixAllocation {
    public static final List<String> TYPES = List.of("Nhiều lựa chọn", "Đúng sai", "Trả lời ngắn");
    public static final List<String> LEVELS =
            List.of("Nhận biết", "Thông hiểu", "Vận dụng", "Vận dụng cao");
    private static final int[] TYPE_RATIOS = {450, 400, 150};
    private static final int[] LEVEL_RATIOS = {400, 300, 225, 75};
    private static final int SCALE = 1000;
    private static final int TRUE_FALSE_WEIGHT = 4;

    private MatrixAllocation() {}

    public static int weight(String type) {
        return TYPES.get(1).equals(type) ? TRUE_FALSE_WEIGHT : 1;
    }

    public static BigDecimal pointsForType(String type) {
        int index = type == null ? -1 : TYPES.indexOf(type);
        if (index < 0) throw new BadRequestException("Loại câu hỏi không hợp lệ");
        return BigDecimal.valueOf(TYPE_RATIOS[index])
                .multiply(BigDecimal.TEN)
                .divide(BigDecimal.valueOf(SCALE));
    }

    public record Allocation(int[] typeCommands, int[] levelCommands) {}

    public static Allocation allocate(int total, List<String> types) {
        int[] typeCommands = allocateTypes(total, types);
        return new Allocation(
                typeCommands, allocateLevels(total, typeCommands[1] / TRUE_FALSE_WEIGHT));
    }

    private static int[] allocateTypes(int total, List<String> types) {
        int[] best = null;
        BigInteger bestError = null;
        int maxTrueFalse = types.contains(TYPES.get(1)) ? total / TRUE_FALSE_WEIGHT : 0;
        for (int blocks = 0; blocks <= maxTrueFalse; blocks++) {
            int trueFalse = blocks * TRUE_FALSE_WEIGHT;
            int remaining = total - trueFalse;
            // For fixed true/false count, the quadratic optimum in multiple choice is
            // (remaining + idealMultipleChoice - idealShortAnswer) / 2.
            int floor =
                    (int)
                            ((SCALE * (long) remaining
                                            + (TYPE_RATIOS[0] - TYPE_RATIOS[2]) * (long) total)
                                    / (2 * SCALE));
            int minimum = types.contains(TYPES.get(2)) ? 0 : remaining;
            int maximum = types.contains(TYPES.get(0)) ? remaining : 0;
            if (minimum > maximum) continue;
            for (int candidate : new int[] {floor, floor + 1}) {
                int multiple = Math.max(minimum, Math.min(maximum, candidate));
                int[] counts = {multiple, trueFalse, remaining - multiple};
                BigInteger error = error(counts, TYPE_RATIOS, total);
                if (better(counts, error, best, bestError)) {
                    best = counts;
                    bestError = error;
                }
            }
        }
        if (best == null)
            throw new BadRequestException("Không thể phân bổ các loại câu hỏi của nháp");
        return best;
    }

    private static int[] allocateLevels(int total, int trueFalseQuestions) {
        int[] counts = new int[LEVELS.size()];
        int remaining = total;
        for (int i = 0; i < counts.length; i++) {
            counts[i] = (int) ((long) total * LEVEL_RATIOS[i] / SCALE);
            remaining -= counts[i];
        }
        List<Integer> order =
                List.of(0, 1, 2, 3).stream()
                        .sorted(
                                Comparator.comparingLong(
                                                (Integer i) ->
                                                        (long) total * LEVEL_RATIOS[i] % SCALE)
                                        .reversed())
                        .toList();
        for (int i = 0; i < remaining; i++) counts[order.get(i)]++;
        if (Arrays.stream(counts).map(count -> count / TRUE_FALSE_WEIGHT).sum()
                >= trueFalseQuestions) return counts;

        // Enumerate the four level residues. For each feasible residue vector, distribute
        // whole blocks by minimum marginal squared error (a separable convex objective).
        int[] best = null;
        BigInteger bestError = null;
        for (int code = 0; code < 256; code++) {
            int[] candidate = new int[LEVELS.size()];
            int residueTotal = 0;
            int value = code;
            for (int i = 0; i < candidate.length; i++) {
                candidate[i] = value % TRUE_FALSE_WEIGHT;
                residueTotal += candidate[i];
                value /= TRUE_FALSE_WEIGHT;
            }
            int available = total - residueTotal;
            if (available < 0
                    || available % TRUE_FALSE_WEIGHT != 0
                    || available / TRUE_FALSE_WEIGHT < trueFalseQuestions) continue;
            for (int block = 0; block < available / TRUE_FALSE_WEIGHT; block++) {
                int level = 0;
                for (int i = 1; i < candidate.length; i++) {
                    if (deviation(candidate[i], LEVEL_RATIOS[i], total)
                            < deviation(candidate[level], LEVEL_RATIOS[level], total)) level = i;
                }
                candidate[level] += TRUE_FALSE_WEIGHT;
            }
            BigInteger error = error(candidate, LEVEL_RATIOS, total);
            if (better(candidate, error, best, bestError)) {
                best = candidate;
                bestError = error;
            }
        }
        return best;
    }

    private static long deviation(int count, int ratio, int total) {
        return SCALE * (long) count - ratio * (long) total;
    }

    private static BigInteger error(int[] counts, int[] ratios, int total) {
        BigInteger sum = BigInteger.ZERO;
        for (int i = 0; i < counts.length; i++) {
            BigInteger difference = BigInteger.valueOf(deviation(counts[i], ratios[i], total));
            sum = sum.add(difference.multiply(difference));
        }
        return sum;
    }

    private static boolean better(
            int[] counts, BigInteger error, int[] best, BigInteger bestError) {
        return best == null
                || error.compareTo(bestError) < 0
                || (error.equals(bestError) && Arrays.compare(counts, best) > 0);
    }

    private record Cell(String type, String level) {}

    public static void validateMatrix(
            List<ChapterDraftDTO> chapters, List<String> types, int total, boolean requireDetails) {
        Allocation expected = allocate(total, types);
        long[] typeCounts = new long[TYPES.size()];
        long[] levelCounts = new long[LEVELS.size()];
        for (ChapterDraftDTO chapter : chapters) {
            for (LessonDraftDTO lesson : chapter.getLessons()) {
                Map<Cell, Long> matrix = new HashMap<>();
                Map<Cell, Long> details = new HashMap<>();
                if (lesson.getMatrix() == null || lesson.getMatrix().isEmpty())
                    throw invalidMatrix();
                for (MatrixItemDTO row : lesson.getMatrix()) {
                    int type = TYPES.indexOf(row.getQuestionType());
                    int level = LEVELS.indexOf(row.getDifficultyLevel());
                    Integer count = row.getSelectedCount();
                    if (type < 0 || level < 0 || count == null || count < 0) throw invalidMatrix();
                    long commands = (long) count * weight(row.getQuestionType());
                    typeCounts[type] += commands;
                    levelCounts[level] += commands;
                    if (count > 0)
                        matrix.merge(
                                new Cell(row.getQuestionType(), row.getDifficultyLevel()),
                                (long) count,
                                Long::sum);
                }
                if (requireDetails) {
                    if (lesson.getMatrixDetails() == null || lesson.getMatrixDetails().isEmpty())
                        throw invalidMatrix();
                    for (MatrixDetailItemDTO row : lesson.getMatrixDetails()) {
                        Integer count = row.getSelectedCount();
                        if (count == null
                                || count < 0
                                || !TYPES.contains(row.getQuestionType())
                                || !LEVELS.contains(row.getDifficultyLevel()))
                            throw invalidMatrix();
                        if (count > 0)
                            details.merge(
                                    new Cell(row.getQuestionType(), row.getDifficultyLevel()),
                                    (long) count,
                                    Long::sum);
                    }
                    if (!matrix.equals(details)) throw invalidMatrix();
                }
            }
        }
        if (!Arrays.equals(
                        typeCounts, Arrays.stream(expected.typeCommands()).asLongStream().toArray())
                || !Arrays.equals(
                        levelCounts,
                        Arrays.stream(expected.levelCommands()).asLongStream().toArray()))
            throw invalidMatrix();
    }

    private static BadRequestException invalidMatrix() {
        return new BadRequestException(
                "Ma trận chưa phù hợp với phân bổ lệnh hỏi. Vui lòng quay lại bước chọn bài và sinh lại ma trận, bản đặc tả.");
    }
}
