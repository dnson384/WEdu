package com.wedu.exam_creation.practice.usecase;

import com.wedu.exam_creation.common.dto.question.response.ContentDTO;
import com.wedu.exam_creation.common.dto.question.response.VariablesDTO;
import com.wedu.exam_creation.common.exception.BadRequestException;
import com.wedu.exam_creation.common.exception.InternalServerException;
import com.wedu.exam_creation.moderator.usecase.QuestionImageReference;
import com.wedu.exam_creation.practice.domain.PracticeModels.Answer;
import com.wedu.exam_creation.storage.service.S3Service;
import java.io.IOException;
import java.util.*;
import java.util.regex.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.MultiValueMap;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AnswerContentService {
    private static final Pattern REFERENCE = Pattern.compile("<(math|img)_[0-9]+>");
    private static final Logger LOG = LoggerFactory.getLogger(AnswerContentService.class);
    private final S3Service storage;

    public AnswerContentService(S3Service storage) {
        this.storage = storage;
    }

    public static ContentDTO content(Answer answer) {
        return answer.content() != null
                ? answer.content()
                : new ContentDTO(answer.explanation(), new VariablesDTO());
    }

    public static Answer withContent(Answer a, ContentDTO content) {
        return new Answer(
                a.choice(),
                a.statements(),
                a.accepted(),
                a.numericValue(),
                a.tolerance(),
                a.unit(),
                a.explanation(),
                content);
    }

    public static Set<String> references(String template, String kind) {
        Set<String> keys = new LinkedHashSet<>();
        Matcher matcher = REFERENCE.matcher(template);
        while (matcher.find())
            if (matcher.group(1).equals(kind))
                keys.add(matcher.group().substring(1, matcher.group().length() - 1));
        return keys;
    }

    public static void validate(ContentDTO content) {
        if (content == null
                || content.getTemplate() == null
                || content.getTemplate().isBlank()
                || content.getTemplate().length() > 50000)
            throw new BadRequestException("Nội dung đáp án không được rỗng hoặc vượt 50000 ký tự");
        if (REFERENCE
                .matcher(content.getTemplate())
                .replaceAll("")
                .matches("(?s).*<(?:math|img)_.*"))
            throw new BadRequestException("Tham chiếu phải có dạng <math_0> hoặc <img_0>");
        Map<String, String> math = math(content);
        Map<String, String> images = images(content);
        if (!math.keySet().equals(references(content.getTemplate(), "math"))
                || !images.keySet().equals(references(content.getTemplate(), "img")))
            throw new BadRequestException(
                    "Variables phải khớp các tham chiếu trong nội dung đáp án");
        for (String latex : math.values())
            if (latex == null || latex.isBlank() || latex.length() > 10000)
                throw new BadRequestException("Công thức không được rỗng hoặc vượt 10000 ký tự");
        for (String key : images.values())
            if (!QuestionImageReference.isStoredKey(key))
                throw new BadRequestException("Ảnh đáp án phải là S3 object key hợp lệ");
    }

    public static Map<String, String> images(ContentDTO c) {
        return c == null || c.getVariables() == null || c.getVariables().getImage() == null
                ? Map.of()
                : c.getVariables().getImage();
    }

    private static Map<String, String> math(ContentDTO c) {
        return c == null || c.getVariables() == null || c.getVariables().getMath() == null
                ? Map.of()
                : c.getVariables().getMath();
    }

    public Answer display(Answer a) {
        if (a == null) return null;
        ContentDTO c = content(a);
        Map<String, String> urls = new LinkedHashMap<>();
        images(c).forEach((key, value) -> urls.put(key, storage.generatePresignedUrl(value)));
        return withContent(a, new ContentDTO(c.getTemplate(), new VariablesDTO(math(c), urls)));
    }

    public Answer prepareEdit(
            Answer input,
            Answer original,
            MultiValueMap<String, MultipartFile> files,
            List<String> created) {
        if (input == null) throw new BadRequestException("Thiếu đáp án");
        Map<String, MultipartFile> uploads = new LinkedHashMap<>();
        files.forEach(
                (name, values) -> {
                    if ("payload".equals(name)) return;
                    if (!name.matches("content\\.img_[0-9]+")
                            || values.size() != 1
                            || values.get(0).isEmpty()
                            || values.get(0).getSize() > 5L * 1024 * 1024)
                        throw new BadRequestException(
                                "Mỗi tham chiếu nhận một ảnh JPEG/PNG tối đa 5 MiB");
                    uploads.put(name, values.get(0));
                });
        if (uploads.size() > 10) throw new BadRequestException("Chỉ tải tối đa 10 ảnh mỗi lần lưu");
        if (input.content() == null) {
            if (!uploads.isEmpty()) throw new BadRequestException("Ảnh không khớp nội dung");
            return input;
        }
        ContentDTO c = input.content();
        if (c.getTemplate() == null) throw new BadRequestException("Thiếu template đáp án");
        Map<String, String> images = new LinkedHashMap<>();
        Map<String, String> old = original == null ? Map.of() : images(original.content());
        Set<String> used = new HashSet<>();
        for (String ref : references(c.getTemplate(), "img")) {
            String part = "content." + ref;
            if (uploads.containsKey(part)) {
                used.add(part);
                images.put(ref, "media/pending-image");
            } else {
                String key = old.get(ref);
                if (!QuestionImageReference.isStoredKey(key))
                    throw new BadRequestException("Cần tải ảnh cho " + ref);
                images.put(ref, key);
            }
        }
        if (!used.equals(uploads.keySet()))
            throw new BadRequestException("Ảnh không khớp tham chiếu");
        ContentDTO prepared = new ContentDTO(c.getTemplate(), new VariablesDTO(math(c), images));
        validate(prepared);
        try {
            for (String part : used) {
                String key = storage.uploadImageFile(uploads.get(part), "media/answers", 5);
                created.add(key);
                images.put(part.substring("content.".length()), key);
            }
        } catch (IOException failure) {
            throw new InternalServerException("Không thể tải ảnh đáp án");
        }
        return withContent(input, prepared);
    }

    public void cleanup(List<String> keys) {
        for (String key : keys) {
            try {
                storage.deleteFile(key);
            } catch (RuntimeException failure) {
                LOG.warn("Cannot remove uncommitted answer image");
            }
        }
    }
}
