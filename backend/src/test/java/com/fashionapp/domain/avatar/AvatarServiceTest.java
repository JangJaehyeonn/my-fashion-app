package com.fashionapp.domain.avatar;

import com.fashionapp.domain.event.EventRecorder;
import com.fashionapp.domain.event.EventType;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import com.fashionapp.infra.AiAvatarRequest;
import com.fashionapp.infra.AiAvatarResponse;
import com.fashionapp.infra.AiServerClient;
import com.fashionapp.infra.ImageStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AvatarServiceTest {

    private static final String PNG = Base64.getEncoder().encodeToString(new byte[]{(byte) 0x89, 'P', 'N', 'G'});

    @Mock private AvatarRepository avatarRepository;
    @Mock private AvatarWeeklyLimiter weeklyLimiter;
    @Mock private AiServerClient aiServerClient;
    @Mock private ImageStorage imageStorage;
    @Mock private EventRecorder eventRecorder;

    private final UUID userId = UUID.randomUUID();
    private AvatarService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-14T00:00:00Z"), ZoneOffset.UTC);
        service = new AvatarService(avatarRepository, weeklyLimiter, aiServerClient, imageStorage, eventRecorder, clock);
        given(avatarRepository.save(any())).willAnswer(inv -> inv.getArgument(0));
        given(imageStorage.storeBytes(any(), anyString(), eq("avatar"), eq(userId)))
                .willAnswer(inv -> "avatar/" + userId + "/" + UUID.randomUUID() + ".png");
        given(imageStorage.resolveUrl(anyString())).willAnswer(inv -> "https://img/" + inv.getArgument(0));
        given(weeklyLimiter.consume(userId)).willReturn(2);
    }

    private static AvatarCandidateRequest request(String shoulder) {
        return new AvatarCandidateRequest("MALE", "20S", 183, 80, shoulder, null, null, null, null);
    }

    @Test
    @DisplayName("규칙으로 정한 build를 AI 서버에 count=3과 함께 보내고 후보 3개와 남은 횟수를 돌려준다")
    void createsThreeCandidates() {
        given(aiServerClient.createAvatars(any())).willReturn(new AiAvatarResponse(List.of(PNG, PNG, PNG)));

        AvatarCandidatesResponse res = service.createCandidates(userId, request("BROAD"));

        ArgumentCaptor<AiAvatarRequest> sent = ArgumentCaptor.forClass(AiAvatarRequest.class);
        verify(aiServerClient).createAvatars(sent.capture());
        assertThat(sent.getValue().build()).isEqualTo("AVERAGE");
        assertThat(sent.getValue().count()).isEqualTo(3);
        assertThat(sent.getValue().shoulder()).isEqualTo("BROAD");
        assertThat(sent.getValue().hair()).isEqualTo("SHORT");
        assertThat(res.candidates()).hasSize(3).allSatisfy(c -> {
            assertThat(c.id()).isNotNull();
            assertThat(c.imageUrl()).startsWith("https://img/avatar/");
        });
        assertThat(res.build()).isEqualTo(AvatarBuild.AVERAGE);
        assertThat(res.bodyDescription()).isEqualTo("어깨 넓은 탄탄한 보통 체형");
        assertThat(res.remainingThisWeek()).isEqualTo(2);
        verify(weeklyLimiter).consume(userId);
    }

    @Test
    @DisplayName("이벤트에는 count만 넣고 키·몸무게·체형은 넣지 않는다")
    void eventHasOnlyCount() {
        given(aiServerClient.createAvatars(any())).willReturn(new AiAvatarResponse(List.of(PNG, PNG)));

        service.createCandidates(userId, request(null));

        verify(eventRecorder).record(userId, EventType.AVATAR_CANDIDATES_CREATED, Map.of("count", 2));
    }

    @Test
    @DisplayName("주간 한도를 넘으면 AI 서버를 부르지 않는다")
    void weeklyLimitBlocksBeforeAiCall() {
        willThrow(new CustomException(ErrorCode.AVATAR_WEEKLY_LIMIT)).given(weeklyLimiter).checkAvailable(userId);

        assertThatThrownBy(() -> service.createCandidates(userId, request(null)))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AVATAR_WEEKLY_LIMIT));
        verifyNoInteractions(aiServerClient);
    }

    @Test
    @DisplayName("잘못된 값이면 한도 확인·AI 호출 없이 AVATAR_INVALID")
    void invalidBeforeAnything() {
        assertThatThrownBy(() -> service.createCandidates(userId,
                new AvatarCandidateRequest("MALE", "20S", 250, 80, null, null, null, null, null)))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AVATAR_INVALID));
        verifyNoInteractions(aiServerClient, weeklyLimiter);
    }

    @Test
    @DisplayName("AI 서버 실패면 502 AVATAR_GENERATION_FAILED이고 횟수를 쓰지 않는다")
    void aiFailureDoesNotCount() {
        given(aiServerClient.createAvatars(any())).willThrow(new CustomException(ErrorCode.AI_SERVER_ERROR));

        assertThatThrownBy(() -> service.createCandidates(userId, request(null)))
                .isInstanceOfSatisfying(CustomException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AVATAR_GENERATION_FAILED);
                    assertThat(e.getErrorCode().getStatus().value()).isEqualTo(502);
                });
        verify(weeklyLimiter, never()).consume(any());
    }

    @Test
    @DisplayName("AI 서버가 이미지를 하나도 주지 않으면 502이고 횟수를 쓰지 않는다")
    void emptyResultIsFailure() {
        given(aiServerClient.createAvatars(any())).willReturn(new AiAvatarResponse(List.of()));

        assertThatThrownBy(() -> service.createCandidates(userId, request(null)))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AVATAR_GENERATION_FAILED));
        verify(weeklyLimiter, never()).consume(any());
    }

    @Test
    @DisplayName("남의 후보·없는 후보를 고르면 404")
    void selectOthersCandidateIs404() {
        UUID candidateId = UUID.randomUUID();
        given(avatarRepository.findByIdAndUserId(candidateId, userId)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.select(userId, new AvatarSelectRequest(candidateId)))
                .isInstanceOfSatisfying(CustomException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AVATAR_CANDIDATE_NOT_FOUND);
                    assertThat(e.getErrorCode().getStatus().value()).isEqualTo(404);
                });
        verify(avatarRepository, never()).unselectAll(any());
    }

    @Test
    @DisplayName("후보를 고르면 이전 선택을 해제하고 그 후보를 선택한다")
    void selectMarksChosen() {
        AvatarSpec spec = AvatarSpec.from(request("BROAD"));
        Avatar candidate = new Avatar(UUID.randomUUID(), userId, "avatar/k.png", spec, Instant.EPOCH);
        given(avatarRepository.findByIdAndUserId(candidate.getId(), userId)).willReturn(Optional.of(candidate));
        given(avatarRepository.findById(candidate.getId())).willReturn(Optional.of(candidate));

        AvatarResponse res = service.select(userId, new AvatarSelectRequest(candidate.getId()));

        verify(avatarRepository).unselectAll(userId);
        assertThat(candidate.isSelected()).isTrue();
        assertThat(res.heightCm()).isEqualTo(183);
        assertThat(res.bodyDescription()).isEqualTo("어깨 넓은 탄탄한 보통 체형");
        verify(eventRecorder).record(userId, EventType.AVATAR_SELECTED);
    }

    @Test
    @DisplayName("아바타가 없으면 AVATAR_NOT_FOUND")
    void getWithoutAvatar() {
        given(avatarRepository.findFirstByUserIdAndSelectedTrueOrderByCreatedAtDesc(userId)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(userId))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AVATAR_NOT_FOUND));
    }

    @Test
    @DisplayName("JPEG 결과는 image/jpeg로, 나머지는 image/png로 저장한다")
    void contentTypeSniff() {
        assertThat(AvatarService.contentTypeOf(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0})).isEqualTo("image/jpeg");
        assertThat(AvatarService.contentTypeOf(new byte[]{(byte) 0x89, 'P', 'N', 'G'})).isEqualTo("image/png");
    }
}
