package com.ourcut.character.controller;

import com.ourcut.character.dto.FrameResponse;
import com.ourcut.character.service.FrameQueryService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;

@RestController
@RequestMapping("/api/v1/frames")
public class FrameController {
    private final FrameQueryService frames;

    public FrameController(FrameQueryService frames) {
        this.frames = frames;
    }

    @GetMapping
    public List<FrameResponse> list(
        @RequestParam(required = false) UUID characterId
    ) {
        return frames.list(com.ourcut.character.domain.FrameSourceType.CHARACTER, characterId);
    }

    @GetMapping("/{id}")
    public ResponseEntity<FrameResponse> get(@AuthenticationPrincipal UUID userId, @PathVariable UUID id) {
        return frames.find(id, userId).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }
}
