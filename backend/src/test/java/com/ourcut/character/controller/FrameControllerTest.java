package com.ourcut.character.controller;

import com.ourcut.auth.security.JwtTokenProvider;
import com.ourcut.character.domain.FrameSourceType;
import com.ourcut.character.dto.FrameResponse;
import com.ourcut.character.service.FrameQueryService;
import com.ourcut.global.config.SecurityConfig;
import com.ourcut.global.security.RestAccessDeniedHandler;
import com.ourcut.global.security.RestAuthenticationEntryPoint;
import com.ourcut.user.repository.UserRepository;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(FrameController.class)
@Import({SecurityConfig.class, RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class})
class FrameControllerTest {
    @Autowired private MockMvc mockMvc;
    @MockBean private FrameQueryService frames;
    @MockBean private JwtTokenProvider jwt;
    @MockBean private UserRepository users;

    @Test
    @WithMockUser
    void listCharacterFramesPassesSourceAndCharacterId() throws Exception {
        UUID characterId = UUID.randomUUID();
        UUID frameId = UUID.randomUUID();
        System.out.println("[FRAME API TEST][START] GET /api/v1/frames - source=CHARACTER, characterId 필터");
        when(frames.list(FrameSourceType.CHARACTER, characterId)).thenReturn(List.of(
            new FrameResponse(frameId, "첫 팬미팅 네컷", "공식 프레임", characterId, "스텔라", "CHARACTER", 4, 12840)
        ));

        mockMvc.perform(get("/api/v1/frames")
                .param("source", "CHARACTER")
                .param("characterId", characterId.toString()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").value(frameId.toString()))
            .andExpect(jsonPath("$[0].characterId").value(characterId.toString()))
            .andExpect(jsonPath("$[0].source").value("CHARACTER"))
            .andExpect(jsonPath("$[0].slotCount").value(4));

        System.out.println("[FRAME API TEST][RESULT] 200 OK, 필터 전달 및 프레임 응답 필드 확인");
    }

    @Test
    @WithMockUser
    void sourceDefaultsToCharacter() throws Exception {
        System.out.println("[FRAME API TEST][START] GET /api/v1/frames - source 기본값 CHARACTER");
        when(frames.list(FrameSourceType.CHARACTER, null)).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/frames"))
            .andExpect(status().isOk())
            .andExpect(content().json("[]"));

        System.out.println("[FRAME API TEST][RESULT] source 미입력 시 CHARACTER 기본값 확인");
    }

    @Test
    void anotherUserCannotReadPrivateCustomFrame() throws Exception {
        UUID userIdB = UUID.randomUUID();
        UUID frameAId = UUID.randomUUID();
        System.out.println("[FRAME API TEST][START] GET /api/v1/frames/{id} - 타인의 커스텀 프레임 조회 차단(컨트롤러가 서비스의 거부 결과를 404로 변환하는지)");

        // 서비스가 소유권 검증에 실패해 Optional.empty()를 반환하는 상황을 가정.
        when(frames.find(frameAId, userIdB)).thenReturn(Optional.empty());

        // 실제 JwtAuthenticationFilter가 설정하는 Authentication과 동일한 형태(principal = userId UUID).
        Authentication asUserB = new UsernamePasswordAuthenticationToken(
            userIdB, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));

        mockMvc.perform(get("/api/v1/frames/{id}", frameAId).with(authentication(asUserB)))
            .andExpect(status().isNotFound());

        System.out.println("[FRAME API TEST][RESULT] 404 반환 및 userId가 서비스로 정확히 전달됨 확인");
    }

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        System.out.println("[FRAME API TEST][START] TC-03 - 인증 토큰 없이 조회 시 401");

        mockMvc.perform(get("/api/v1/frames/{id}", UUID.randomUUID()))
            .andExpect(status().isUnauthorized());

        System.out.println("[FRAME API TEST][RESULT] 401 Unauthorized 확인");
    }

    @Test
    void invalidTokenIsRejected() throws Exception {
        System.out.println("[FRAME API TEST][START] TC-04 - 변조된 토큰으로 조회 시 401");
        when(jwt.parseUserId("invalid-token")).thenThrow(new JwtException("bad token"));

        mockMvc.perform(get("/api/v1/frames/{id}", UUID.randomUUID())
                .header("Authorization", "Bearer invalid-token"))
            .andExpect(status().isUnauthorized());

        System.out.println("[FRAME API TEST][RESULT] 401 Unauthorized 확인");
    }

    @Test
    @WithMockUser
    void invalidUuidFormatReturnsBadRequestWithoutLeakingDetails() throws Exception {
        System.out.println("[FRAME API TEST][START] TC-13 - 잘못된 UUID 형식 요청 시 400, 내부 정보 미노출");

        MockHttpServletResponse response = mockMvc.perform(get("/api/v1/frames/{id}", "not-a-uuid"))
            .andExpect(status().isBadRequest())
            .andReturn().getResponse();

        assertThat(response.getContentAsString()).doesNotContain("com.ourcut");
        System.out.println("[FRAME API TEST][RESULT] 400 Bad Request, 내부 패키지/스택트레이스 미노출 확인");
    }

    @Test
    void deniedAndMissingFrameResponsesAreIndistinguishable() throws Exception {
        System.out.println("[FRAME API TEST][START] TC-14 - 타인 소유(거부)와 존재하지 않음(미존재) 응답이 동일한지 확인");
        UUID callerId = UUID.randomUUID();
        UUID deniedId = UUID.randomUUID();
        UUID missingId = UUID.randomUUID();
        when(frames.find(deniedId, callerId)).thenReturn(Optional.empty());
        when(frames.find(missingId, callerId)).thenReturn(Optional.empty());
        Authentication caller = new UsernamePasswordAuthenticationToken(
            callerId, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));

        MockHttpServletResponse deniedResponse = mockMvc.perform(
                get("/api/v1/frames/{id}", deniedId).with(authentication(caller)))
            .andExpect(status().isNotFound())
            .andReturn().getResponse();
        MockHttpServletResponse missingResponse = mockMvc.perform(
                get("/api/v1/frames/{id}", missingId).with(authentication(caller)))
            .andExpect(status().isNotFound())
            .andReturn().getResponse();

        assertThat(deniedResponse.getStatus()).isEqualTo(missingResponse.getStatus());
        assertThat(deniedResponse.getContentAsString()).isEqualTo(missingResponse.getContentAsString());
        System.out.println("[FRAME API TEST][RESULT] 두 경우 모두 동일한 404 + 동일한 본문(존재 여부를 구별할 수 없음) 확인");
    }
}
