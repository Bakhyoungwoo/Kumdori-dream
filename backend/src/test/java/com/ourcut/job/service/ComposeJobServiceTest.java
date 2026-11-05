package com.ourcut.job.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ourcut.character.domain.Frame;
import com.ourcut.character.repository.FrameRepository;
import com.ourcut.global.storage.ObjectUrlResolver;
import com.ourcut.job.domain.ComposeJob;
import com.ourcut.job.domain.ComposeJobStatus;
import com.ourcut.job.domain.MediaType;
import com.ourcut.job.domain.PipelineType;
import com.ourcut.job.dto.JobDtos;
import com.ourcut.job.outbox.OutboxEventRepository;
import com.ourcut.job.repository.ComposeJobRepository;
import com.ourcut.user.domain.User;
import com.ourcut.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * TC-10/TC-15/TC-16 (REST_API_접근통제_테스트_시나리오_v2.md) 실행 검증.
 * v2 문서에서 "코드 검토로만 확인, 실행 테스트 없음"으로 남겨뒀던 항목들을 실제로 실행한다.
 */
@ExtendWith(MockitoExtension.class)
class ComposeJobServiceTest {
    @Mock private ComposeJobRepository jobs;
    @Mock private OutboxEventRepository outbox;
    @Mock private UserRepository users;
    @Mock private FrameRepository frames;
    @Mock private ObjectUrlResolver urls;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private GenerationQuotaService quota;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private ComposeJobService service;
    private User userA;
    private User userB;

    @BeforeEach
    void setUp() {
        service = new ComposeJobService(jobs, outbox, users, frames, objectMapper, urls, eventPublisher, quota);
        userA = new User("a@example.com", "A");
        userB = new User("b@example.com", "B");
    }

    @Test
    void creatingJobWithAnotherUsersCustomFrameIsRejected() {
        System.out.println("[JOB SERVICE TEST][START] TC-10 - B가 A 소유 커스텀 프레임으로 합성 작업 생성 시도(IDOR 차단)");
        Frame frameOfA = Frame.userUploadedFrame(userA, "A의 프레임", null, "users/a/template.png", 1);
        when(users.findById(userB.getId())).thenReturn(Optional.of(userB));
        when(frames.findById(frameOfA.getId())).thenReturn(Optional.of(frameOfA));
        when(jobs.findByUserIdAndIdempotencyKey(eq(userB.getId()), anyString())).thenReturn(Optional.empty());

        JobDtos.CreateJobRequest request = new JobDtos.CreateJobRequest(
            frameOfA.getId(), PipelineType.CV, null, null, 1,
            List.of(new JobDtos.Input(0, "users/" + userB.getId() + "/inputs/a.jpg")));

        assertThatThrownBy(() -> service.create(userB.getId(), "idem-key-b", request))
            .isInstanceOf(ResponseStatusException.class)
            .hasMessageContaining("404");

        verify(jobs, never()).save(any());
        verify(outbox, never()).save(any());
        System.out.println("[JOB SERVICE TEST][RESULT] 404 발생, 작업 저장/아웃박스 발행 0건 확인");
    }

    @Test
    void creatingJobWithOwnCustomFrameSucceeds() {
        System.out.println("[JOB SERVICE TEST][START] TC-15 - A가 본인 소유 커스텀 프레임으로 합성 작업 생성(정상 동작 회귀)");
        Frame frameOfA = Frame.userUploadedFrame(userA, "A의 프레임", null, "users/a/template.png", 1);
        when(users.findById(userA.getId())).thenReturn(Optional.of(userA));
        when(frames.findById(frameOfA.getId())).thenReturn(Optional.of(frameOfA));
        when(jobs.findByUserIdAndIdempotencyKey(eq(userA.getId()), anyString())).thenReturn(Optional.empty());
        when(jobs.save(any(ComposeJob.class))).thenAnswer(invocation -> invocation.getArgument(0));

        JobDtos.CreateJobRequest request = new JobDtos.CreateJobRequest(
            frameOfA.getId(), PipelineType.CV, null, null, 1,
            List.of(new JobDtos.Input(0, "users/" + userA.getId() + "/inputs/a.jpg")));

        JobDtos.JobResponse response = service.create(userA.getId(), "idem-key-a", request);

        assertThat(response).isNotNull();
        verify(jobs).save(any(ComposeJob.class));
        verify(outbox).save(any());
        System.out.println("[JOB SERVICE TEST][RESULT] 본인 프레임 합성 요청은 정상 접수됨 확인");
    }

    @Test
    void anotherUserCannotReadOrCancelSomeoneElsesJob() {
        System.out.println("[JOB SERVICE TEST][START] TC-16 - B가 A의 합성 작업을 조회/취소 시도(IDOR 차단)");
        ComposeJob jobOfA = new ComposeJob(userA, null, PipelineType.CV, MediaType.IMAGE, null, 1, "idem-a");
        when(jobs.findById(jobOfA.getId())).thenReturn(Optional.of(jobOfA));

        assertThatThrownBy(() -> service.get(userB.getId(), jobOfA.getId()))
            .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");
        assertThatThrownBy(() -> service.cancel(userB.getId(), jobOfA.getId()))
            .isInstanceOf(ResponseStatusException.class).hasMessageContaining("404");

        assertThat(jobOfA.getStatus()).isEqualTo(ComposeJobStatus.PENDING);
        verifyNoInteractions(eventPublisher);
        System.out.println("[JOB SERVICE TEST][RESULT] 조회/취소 모두 404, 작업 상태 변경 없음 확인");
    }

    @Test
    void galleryOnlyQueriesTheCallingUsersOwnJobs() {
        System.out.println("[JOB SERVICE TEST][START] TC-11 - 갤러리 조회가 호출자 자신의 userId로만 조회되는지 확인");
        UUID callerId = userA.getId();
        when(jobs.findByUserIdAndStatusOrderByFinishedAtDesc(callerId, ComposeJobStatus.DONE)).thenReturn(List.of());

        service.gallery(callerId);

        verify(jobs).findByUserIdAndStatusOrderByFinishedAtDesc(callerId, ComposeJobStatus.DONE);
        // 주의: 리포지토리가 실제로 다른 사용자 데이터를 섞지 않는지는 테스트 DB가 없어 이 테스트로 증명하지 못한다.
        // 여기서 확인하는 것은 "서비스가 요청 파라미터가 아닌 인증된 호출자의 userId만 사용한다"는 사실뿐이다.
        System.out.println("[JOB SERVICE TEST][RESULT] 호출자 자신의 userId로만 리포지토리 조회됨 확인(DB 수준 격리는 범위 밖)");
    }
}
