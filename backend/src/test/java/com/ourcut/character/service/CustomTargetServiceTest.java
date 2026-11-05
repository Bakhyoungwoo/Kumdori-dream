package com.ourcut.character.service;

import com.ourcut.character.domain.Frame;
import com.ourcut.character.repository.FrameRepository;
import com.ourcut.global.storage.ObjectUrlResolver;
import com.ourcut.user.domain.User;
import com.ourcut.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * TC-11(REST_API_접근통제_테스트_시나리오_v2.md) 보조 검증.
 * 서비스가 요청 파라미터가 아닌, 인증된 호출자 자신의 userId로만 목록을 조회하는지 확인한다.
 * 주의: 리포지토리의 실제 쿼리가 다른 사용자 데이터를 섞지 않는지는 테스트 DB 인프라가 없어
 * 이 테스트로 증명하지 못한다(코드 리딩 + 이 단위 테스트가 현재 확인 가능한 전부).
 */
@ExtendWith(MockitoExtension.class)
class CustomTargetServiceTest {
    @Mock private FrameRepository frames;
    @Mock private UserRepository users;
    private final ObjectUrlResolver urls = key -> "https://cdn.example.com/" + key;

    @Test
    void listOnlyQueriesTheCallingUsersOwnFrames() {
        System.out.println("[CUSTOM TARGET SERVICE TEST][START] TC-11 - 커스텀 타겟 목록 조회가 호출자 자신의 userId로만 조회되는지 확인");
        CustomTargetService service = new CustomTargetService(frames, users, urls);
        UUID callerId = UUID.randomUUID();
        User owner = new User("a@example.com", "A");
        Frame frame = Frame.userUploadedFrame(owner, "제목", null, "users/a/template.png", 1);
        when(frames.findByOwner_IdOrderByCreatedAtDesc(callerId)).thenReturn(List.of(frame));

        var result = service.list(callerId);

        assertThat(result).hasSize(1);
        verify(frames).findByOwner_IdOrderByCreatedAtDesc(callerId);
        System.out.println("[CUSTOM TARGET SERVICE TEST][RESULT] 호출자 자신의 userId로만 리포지토리 조회됨 확인(DB 수준 격리는 범위 밖)");
    }
}
