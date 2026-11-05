package com.ourcut.character.service;

import com.ourcut.character.domain.Frame;
import com.ourcut.character.repository.FrameRepository;
import com.ourcut.global.storage.ObjectUrlResolver;
import com.ourcut.user.domain.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FrameQueryServiceTest {
    @Mock private FrameRepository frames;
    private final ObjectUrlResolver urls = key -> "https://cdn.example.com/" + key;

    private FrameQueryService service;

    @Test
    void ownerCanReadOwnCustomFrame() {
        service = new FrameQueryService(frames, urls);
        User owner = new User("a@example.com", "A");
        Frame frame = Frame.userUploadedFrame(owner, "A의 테스트 프레임", "비공개 설명", "users/a/template.png", 1);
        when(frames.findById(frame.getId())).thenReturn(Optional.of(frame));

        Optional<?> result = service.find(frame.getId(), owner.getId());

        assertThat(result).isPresent();
    }

    @Test
    void anotherUserCannotReadSomeoneElsesCustomFrame() {
        service = new FrameQueryService(frames, urls);
        User owner = new User("a@example.com", "A");
        UUID otherUserId = UUID.randomUUID();
        Frame frame = Frame.userUploadedFrame(owner, "A의 테스트 프레임", "비공개 설명", "users/a/template.png", 1);
        when(frames.findById(frame.getId())).thenReturn(Optional.of(frame));

        Optional<?> result = service.find(frame.getId(), otherUserId);

        assertThat(result).isEmpty();
    }

    @Test
    void characterFrameWithNoOwnerIsPublic() {
        service = new FrameQueryService(frames, urls);
        Frame officialFrame = Frame.characterFrame(null, "공식 프레임", "공개 설명", "characters/frame.png", 4);
        when(frames.findById(officialFrame.getId())).thenReturn(Optional.of(officialFrame));

        Optional<?> result = service.find(officialFrame.getId(), UUID.randomUUID());

        assertThat(result).isPresent();
    }

    @Test
    void ownershipCheckBlocksBothDirectionsBetweenTwoOwners() {
        System.out.println("[FRAME SERVICE TEST][START] TC-07 - 양방향 교차검증(A→B, B→A 모두 차단)");
        service = new FrameQueryService(frames, urls);
        User userA = new User("a@example.com", "A");
        User userB = new User("b@example.com", "B");
        Frame frameOfA = Frame.userUploadedFrame(userA, "A의 프레임", null, "users/a/template.png", 1);
        Frame frameOfB = Frame.userUploadedFrame(userB, "B의 프레임", null, "users/b/template.png", 1);
        when(frames.findById(frameOfA.getId())).thenReturn(Optional.of(frameOfA));
        when(frames.findById(frameOfB.getId())).thenReturn(Optional.of(frameOfB));

        assertThat(service.find(frameOfA.getId(), userB.getId())).isEmpty();
        assertThat(service.find(frameOfB.getId(), userA.getId())).isEmpty();
        System.out.println("[FRAME SERVICE TEST][RESULT] B→A, A→B 양방향 모두 차단 확인");
    }

    @Test
    void missingFrameReturnsEmpty() {
        service = new FrameQueryService(frames, urls);
        UUID missingId = UUID.randomUUID();
        when(frames.findById(missingId)).thenReturn(Optional.empty());

        Optional<?> result = service.find(missingId, UUID.randomUUID());

        assertThat(result).isEmpty();
    }
}
