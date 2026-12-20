package com.wedu.exam_creation.practice.controller;

import com.wedu.exam_creation.practice.dto.PracticeDTOs.AnswerDetail;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.Edit;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.Page;
import com.wedu.exam_creation.practice.dto.PracticeDTOs.Review;
import com.wedu.exam_creation.practice.usecase.AnswerReviewUsecase;
import com.wedu.exam_creation.security.infrastructure.principal.CustomUserDetails;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartHttpServletRequest;

@RestController
@RequestMapping("/moderator/question-answers")
@PreAuthorize("hasRole('MODERATOR')")
public class AnswerReviewController {
    private final AnswerReviewUsecase review;

    public AnswerReviewController(AnswerReviewUsecase review) {
        this.review = review;
    }

    @GetMapping
    public ResponseEntity<Page<AnswerDetail>> list(@RequestParam(defaultValue = "0") int page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(review.list(page));
    }

    @GetMapping("/{answerId}")
    public ResponseEntity<AnswerDetail> detail(@PathVariable String answerId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(review.detail(answerId));
    }

    @PatchMapping(value = "/{answerId}", consumes = "application/json")
    public ResponseEntity<Void> edit(
            @PathVariable String answerId,
            @RequestBody Edit input,
            @AuthenticationPrincipal CustomUserDetails principal) {
        review.edit(answerId, input.updatedAt(), input.answer(), principal.getUser().getId());
        return ResponseEntity.noContent().build();
    }

    @PatchMapping(value = "/{answerId}", consumes = "multipart/form-data")
    public ResponseEntity<Void> editWithImages(
            @PathVariable String answerId,
            @RequestPart("payload") Edit input,
            MultipartHttpServletRequest request,
            @AuthenticationPrincipal CustomUserDetails principal) {
        review.edit(
                answerId,
                input.updatedAt(),
                input.answer(),
                principal.getUser().getId(),
                request.getMultiFileMap());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{answerId}/approve")
    public ResponseEntity<Void> approve(
            @PathVariable String answerId,
            @RequestBody Review input,
            @AuthenticationPrincipal CustomUserDetails principal) {
        review.approve(answerId, input.updatedAt(), principal.getUser().getId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{answerId}/needs-attention")
    public ResponseEntity<Void> attention(
            @PathVariable String answerId,
            @RequestBody Review input,
            @AuthenticationPrincipal CustomUserDetails principal) {
        review.needsAttention(answerId, input.updatedAt(), principal.getUser().getId());
        return ResponseEntity.noContent().build();
    }
}
