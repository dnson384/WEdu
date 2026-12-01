package com.wedu.exam_creation.practice.controller;

import com.wedu.exam_creation.practice.dto.PracticeDTOs.*;
import com.wedu.exam_creation.practice.usecase.PracticeUsecase;
import com.wedu.exam_creation.security.infrastructure.principal.CustomUserDetails;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@PreAuthorize("hasRole('TEACHER')")
public class PracticeController {
    private final PracticeUsecase practice;

    public PracticeController(PracticeUsecase practice) {
        this.practice = practice;
    }

    @GetMapping("/exam/{examId}/practice")
    public ResponseEntity<Prepared> prepare(
            @AuthenticationPrincipal CustomUserDetails principal, @PathVariable String examId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(practice.prepare(principal.getUser().getId(), examId));
    }

    @PostMapping("/exam/{examId}/attempts")
    public ResponseEntity<AttemptDetail> submit(
            @AuthenticationPrincipal CustomUserDetails principal,
            @PathVariable String examId,
            @RequestBody Submission input) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(practice.submit(principal.getUser().getId(), examId, input));
    }

    @GetMapping("/exam-attempts")
    public ResponseEntity<Page<AttemptSummary>> history(
            @AuthenticationPrincipal CustomUserDetails principal,
            @RequestParam(required = false) String examId,
            @RequestParam(defaultValue = "0") int page) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(practice.history(principal.getUser().getId(), examId, page));
    }

    @GetMapping("/exam-attempts/{attemptId}")
    public ResponseEntity<AttemptDetail> detail(
            @AuthenticationPrincipal CustomUserDetails principal, @PathVariable String attemptId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(practice.detail(principal.getUser().getId(), attemptId));
    }

    @PostMapping("/exam-attempts/{attemptId}/retry-answers")
    public ResponseEntity<AttemptDetail> retry(
            @AuthenticationPrincipal CustomUserDetails principal, @PathVariable String attemptId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(practice.retry(principal.getUser().getId(), attemptId));
    }
}
