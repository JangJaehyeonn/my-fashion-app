package com.fashionapp.domain.vton;

import com.fashionapp.domain.avatar.Avatar;
import com.fashionapp.domain.avatar.AvatarService;
import com.fashionapp.domain.clothes.Clothes;
import com.fashionapp.domain.clothes.ClothesRepository;
import com.fashionapp.domain.consent.ConsentType;
import com.fashionapp.domain.event.EventRecorder;
import com.fashionapp.domain.event.EventType;
import com.fashionapp.domain.user.User;
import com.fashionapp.domain.user.UserRepository;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import com.fashionapp.infra.AiServerClient;
import com.fashionapp.infra.AiVtonResponse;
import com.fashionapp.infra.ImageStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * FR-37 virtual fitting rules with a fixed clock and a mocked AI server: weekly limit (successes only),
 * result reuse per user, photos and engine/model. Redis is an in-memory map behind a mocked template.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class VtonServiceTest {

    // 2026-12-10 (Thu) 12:00 KST
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-10T03:00:00Z"), ZoneOffset.UTC);
    private static final byte[] PERSON = {1, 2, 3};
    private static final byte[] GARMENT = {4, 5, 6};

    @Mock UserRepository userRepository;
    @Mock AiServerClient aiServerClient;
    @Mock ImageStorage imageStorage;
    @Mock EventRecorder eventRecorder;
    @Mock RedisTemplate<String, String> redisTemplate;
    @Mock ValueOperations<String, String> ops;
    @Mock ClothesRepository clothesRepository;
    @Mock AvatarService avatarService;

    private final Map<String, String> redis = new HashMap<>();
    private final UUID userId = UUID.randomUUID();
    private final UUID otherUserId = UUID.randomUUID();
    private int stored;

    @BeforeEach
    void setUp() {
        given(redisTemplate.opsForValue()).willReturn(ops);
        given(ops.get(anyString())).willAnswer(inv -> redis.get(inv.<String>getArgument(0)));
        given(ops.increment(anyString())).willAnswer(inv -> {
            long next = Long.parseLong(redis.getOrDefault(inv.<String>getArgument(0), "0")) + 1;
            redis.put(inv.getArgument(0), String.valueOf(next));
            return next;
        });
        org.mockito.Mockito.doAnswer(inv -> redis.put(inv.getArgument(0), inv.getArgument(1)))
                .when(ops).set(anyString(), anyString(), any(Duration.class));

        given(userRepository.findById(userId)).willReturn(Optional.of(consentedUser(userId)));
        given(userRepository.findById(otherUserId)).willReturn(Optional.of(consentedUser(otherUserId)));
        given(imageStorage.storeBytes(any(), anyString(), eq("vton"), any())).willAnswer(inv -> "vton/result-" + (++stored) + ".png");
        given(imageStorage.resolveUrl(anyString())).willAnswer(inv -> "https://img/" + inv.getArgument(0));
        aiSucceeds();
    }

    private VtonService service(String engine, String model) {
        return service(engine, model, 3);
    }

    private VtonService service(String engine, String model, int weeklyLimit) {
        return service(new VtonResultCache(redisTemplate, Duration.ofDays(7), engine, model), weeklyLimit, 20);
    }

    private VtonService service(VtonResultCache cache, int weeklyLimit, int avatarWeeklyLimit) {
        return new VtonService(userRepository, aiServerClient, imageStorage, eventRecorder,
                new VtonWeeklyLimiter(redisTemplate, CLOCK, weeklyLimit), cache, clothesRepository,
                new VtonAvatarWeeklyLimiter(redisTemplate, CLOCK, avatarWeeklyLimit), avatarService);
    }

    private VtonService service() {
        return service("gemini", "gemini-2.5-flash-image");
    }

    private static User consentedUser(UUID id) {
        User user = User.builder().nickname("t").provider(User.AuthProvider.google).providerId("p-" + id).build();
        ReflectionTestUtils.setField(user, "id", id);
        user.grantVtonConsent(LocalDateTime.now(CLOCK), ConsentType.VTON.currentVersion());
        return user;
    }

    private void aiSucceeds() {
        AiVtonResponse response = new AiVtonResponse();
        ReflectionTestUtils.setField(response, "resultImageBase64", Base64.getEncoder().encodeToString(new byte[]{9}));
        given(aiServerClient.virtualTryOn(any(), any(), anyString())).willReturn(CompletableFuture.completedFuture(response));
        given(aiServerClient.virtualTryOn(any(), any(), anyString(), anyString()))
                .willReturn(CompletableFuture.completedFuture(response));
    }

    private VtonResponse tryOn(VtonService service, UUID user, byte[] person, byte[] garment) {
        return service.tryOn(user, new MockMultipartFile("personImage", "p.jpg", "image/jpeg", person),
                new MockMultipartFile("garmentImage", "g.jpg", "image/jpeg", garment), "");
    }

    @Test
    @DisplayName("성공 3회 뒤 4번째 요청은 외부 호출 없이 429 VTON_WEEKLY_LIMIT, 응답마다 남은 횟수를 담는다")
    void weeklyLimitBlocksWithoutExternalCall() {
        VtonService service = service();
        assertThat(service.quota(userId).remainingThisWeek()).isEqualTo(3);

        assertThat(tryOn(service, userId, new byte[]{1}, GARMENT).getRemainingThisWeek()).isEqualTo(2);
        assertThat(tryOn(service, userId, new byte[]{2}, GARMENT).getRemainingThisWeek()).isEqualTo(1);
        assertThat(tryOn(service, userId, new byte[]{3}, GARMENT).getRemainingThisWeek()).isEqualTo(0);

        assertThatThrownBy(() -> tryOn(service, userId, new byte[]{4}, GARMENT))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VTON_WEEKLY_LIMIT));
        verify(aiServerClient, times(3)).virtualTryOn(any(), any(), anyString());
        assertThat(service.quota(userId).remainingThisWeek()).isEqualTo(0);
    }

    @Test
    @DisplayName("외부 합성이 실패하면 한도를 쓰지 않고 결과도 저장하지 않는다")
    void failedSynthesisDoesNotCount() {
        given(aiServerClient.virtualTryOn(any(), any(), anyString()))
                .willReturn(CompletableFuture.failedFuture(new CustomException(ErrorCode.AI_SERVER_TIMEOUT)));
        VtonService service = service();

        assertThatThrownBy(() -> tryOn(service, userId, PERSON, GARMENT)).isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AI_SERVER_TIMEOUT));

        assertThat(service.quota(userId).remainingThisWeek()).isEqualTo(3);
        verify(imageStorage, never()).storeBytes(any(), anyString(), anyString(), any());
        verify(eventRecorder, never()).record(any(), eq(EventType.VTON_USED), any());
    }

    @Test
    @DisplayName("같은 사용자·같은 두 사진·같은 엔진/모델 재요청은 외부 호출 없이 이전 결과, 한도를 쓰지 않는다")
    void sameRequestReusesResult() {
        VtonService service = service();
        VtonResponse first = tryOn(service, userId, PERSON, GARMENT);
        VtonResponse again = tryOn(service, userId, PERSON.clone(), GARMENT.clone());

        assertThat(again.getResultImageUrl()).isEqualTo(first.getResultImageUrl());
        assertThat(again.getRemainingThisWeek()).isEqualTo(2);
        verify(aiServerClient, times(1)).virtualTryOn(any(), any(), anyString());
        verify(imageStorage, times(1)).storeBytes(any(), anyString(), anyString(), any());
    }

    @Test
    @DisplayName("한도를 다 써도 이미 만든 결과는 다시 받을 수 있다")
    void reuseWorksAtZeroRemaining() {
        VtonService service = service();
        tryOn(service, userId, PERSON, GARMENT);
        tryOn(service, userId, new byte[]{7}, GARMENT);
        tryOn(service, userId, new byte[]{8}, GARMENT);

        VtonResponse reused = tryOn(service, userId, PERSON, GARMENT);
        assertThat(reused.getRemainingThisWeek()).isEqualTo(0);
        verify(aiServerClient, times(3)).virtualTryOn(any(), any(), anyString());
    }

    @Test
    @DisplayName("다른 사용자는 같은 사진이라도 이전 결과를 받지 않는다")
    void otherUserDoesNotGetResult() {
        VtonService service = service();
        VtonResponse mine = tryOn(service, userId, PERSON, GARMENT);
        VtonResponse theirs = tryOn(service, otherUserId, PERSON, GARMENT);

        assertThat(theirs.getResultImageUrl()).isNotEqualTo(mine.getResultImageUrl());
        verify(aiServerClient, times(2)).virtualTryOn(any(), any(), anyString());
        assertThat(service.quota(otherUserId).remainingThisWeek()).isEqualTo(2);
    }

    @Test
    @DisplayName("사진 하나가 다르거나 엔진·모델이 다르면 다시 합성한다")
    void differentPhotoOrModelIsNotReused() {
        tryOn(service("gemini", "gemini-2.5-flash-image", 10), userId, PERSON, GARMENT);
        tryOn(service("gemini", "gemini-2.5-flash-image", 10), userId, PERSON, new byte[]{4, 5, 7});
        tryOn(service("gemini", "gemini-3-pro-image", 10), userId, PERSON, GARMENT);
        tryOn(service("idm", "gemini-2.5-flash-image", 10), userId, PERSON, GARMENT);

        verify(aiServerClient, times(4)).virtualTryOn(any(), any(), anyString());
    }

    @Test
    @DisplayName("재사용 키에는 사용자 id와 사진 해시만 있고 7일 뒤 지운다")
    void reuseKeyHasUserIdAndExpiresInSevenDays() {
        tryOn(service(), userId, PERSON, GARMENT);

        String expectedPrefix = "vton:result:" + userId + ":" + VtonResultCache.sha256(PERSON) + ":"
                + VtonResultCache.sha256(GARMENT) + ":";
        verify(ops).set(org.mockito.ArgumentMatchers.startsWith(expectedPrefix), eq("vton/result-1.png"),
                eq(Duration.ofDays(7)));
    }

    @Test
    @DisplayName("옛 버전(Hugging Face) 동의만 있으면 403이고 외부 호출이 없다")
    void outdatedConsentIsForbidden() {
        User user = User.builder().nickname("t").provider(User.AuthProvider.google).providerId("old")
                .vtonConsentAt(LocalDateTime.now(CLOCK)).build();
        given(userRepository.findById(userId)).willReturn(Optional.of(user));

        assertThatThrownBy(() -> tryOn(service(), userId, PERSON, GARMENT)).isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VTON_CONSENT_REQUIRED));
        verify(aiServerClient, never()).virtualTryOn(any(), any(), anyString());
    }

    @Test
    @DisplayName("엔진 태그: gemini는 모델까지, idm·빈 값은 엔진 이름만")
    void engineTag() {
        assertThat(VtonResultCache.engineTag("gemini", "gemini-3-pro-image")).isEqualTo("gemini/gemini-3-pro-image");
        assertThat(VtonResultCache.engineTag("Gemini", " ")).isEqualTo("gemini/gemini-2.5-flash-image");
        assertThat(VtonResultCache.engineTag("", "gemini-3-pro-image")).isEqualTo("idm");
    }

    // ---- FR-45 outfit fitting ----

    private static Clothes piece(String category, String name) {
        Clothes clothes = Clothes.builder().category(category).name(name).imageUrl("clothes/x.jpg").build();
        ReflectionTestUtils.setField(clothes, "id", UUID.randomUUID());
        return clothes;
    }

    private void owns(Clothes... pieces) {
        given(clothesRepository.findByUser_IdAndIdIn(eq(userId), any())).willAnswer(inv -> {
            java.util.Collection<UUID> ids = inv.getArgument(1);
            return java.util.Arrays.stream(pieces).filter(c -> ids.contains(c.getId())).toList();
        });
    }

    private VtonResponse outfit(VtonService service, byte[] person, List<UUID> ids) {
        return service.tryOn(userId, new MockMultipartFile("personImage", "p.jpg", "image/jpeg", person),
                new MockMultipartFile("garmentImage", "board.png", "image/png", GARMENT), "ignored", ids);
    }

    private static List<UUID> ids(Clothes... pieces) {
        return java.util.Arrays.stream(pieces).map(Clothes::getId).toList();
    }

    @Test
    @DisplayName("코디 3벌: mode=outfit, 서버가 만든 garmentDesc로 한 번 호출하고 주간 횟수를 1 쓴다")
    void outfitUsesOneWeeklyCount() {
        Clothes shoes = piece("SHOES", "흰색 스니커즈");
        Clothes top = piece("TOP", "흰색 셔츠");
        Clothes bottom = piece("BOTTOM", "검정 슬랙스");
        owns(shoes, top, bottom);
        VtonService service = service();

        VtonResponse res = outfit(service, PERSON, ids(shoes, top, bottom));

        assertThat(res.getRemainingThisWeek()).isEqualTo(2);
        verify(aiServerClient).virtualTryOn(any(), any(),
                eq("top: 흰색 셔츠; bottom: 검정 슬랙스; shoes: 흰색 스니커즈"), eq(AiServerClient.VTON_MODE_OUTFIT));
        verify(aiServerClient, never()).virtualTryOn(any(), any(), anyString());
    }

    @Test
    @DisplayName("남의 옷(내 옷장에 없는 id)이 섞이면 404이고 외부 호출이 없다")
    void outfitWithOthersClothesIsNotFound() {
        Clothes mine = piece("TOP", "셔츠");
        owns(mine);

        assertThatThrownBy(() -> outfit(service(), PERSON, List.of(mine.getId(), UUID.randomUUID())))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CLOTHES_NOT_FOUND));
        verify(aiServerClient, never()).virtualTryOn(any(), any(), anyString(), anyString());
    }

    @Test
    @DisplayName("같은 종류 2벌, 기타(가방)·미분류, 5벌 이상, 중복 id는 400 VTON_OUTFIT_INVALID")
    void invalidOutfits() {
        Clothes top = piece("TOP", "셔츠");
        Clothes top2 = piece("TOP", "티");
        Clothes bag = piece("ETC", "가방");
        Clothes unclassified = piece("UNCLASSIFIED", "?");
        Clothes outer = piece("OUTER", "코트");
        Clothes bottom = piece("BOTTOM", "바지");
        Clothes shoes = piece("SHOES", "신발");
        owns(top, top2, bag, unclassified, outer, bottom, shoes);
        VtonService service = service();

        for (List<UUID> request : List.of(ids(top, top2), ids(top, bag), ids(top, unclassified),
                ids(outer, top, bottom, shoes, top2), List.of(top.getId(), top.getId()))) {
            assertThatThrownBy(() -> outfit(service, PERSON, request))
                    .isInstanceOfSatisfying(CustomException.class,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VTON_OUTFIT_INVALID));
        }
        verify(aiServerClient, never()).virtualTryOn(any(), any(), anyString(), anyString());
        assertThat(service.quota(userId).remainingThisWeek()).isEqualTo(3);
    }

    @Test
    @DisplayName("4벌(아우터·상의·하의·신발)은 받는다")
    void fourDifferentPiecesAreAccepted() {
        Clothes outer = piece("OUTER", "코트");
        Clothes top = piece("TOP", "셔츠");
        Clothes bottom = piece("BOTTOM", "바지");
        Clothes shoes = piece("SHOES", "신발");
        owns(outer, top, bottom, shoes);

        outfit(service(), PERSON, ids(outer, top, bottom, shoes));

        verify(aiServerClient).virtualTryOn(any(), any(),
                eq("outer: 코트; top: 셔츠; bottom: 바지; shoes: 신발"), eq(AiServerClient.VTON_MODE_OUTFIT));
    }

    @Test
    @DisplayName("같은 사진+같은 옷 묶음(순서 무관)은 재사용, 옷 묶음이 다르면 같은 보드 그림이라도 다시 만든다")
    void outfitReuseKeyHasSortedClothesIds() {
        Clothes top = piece("TOP", "셔츠");
        Clothes bottom = piece("BOTTOM", "바지");
        Clothes shoes = piece("SHOES", "신발");
        owns(top, bottom, shoes);
        VtonService service = service();

        VtonResponse first = outfit(service, PERSON, ids(top, bottom));
        VtonResponse reordered = outfit(service, PERSON, ids(bottom, top));
        outfit(service, PERSON, ids(top, bottom, shoes));
        tryOn(service, userId, PERSON, GARMENT);

        assertThat(reordered.getResultImageUrl()).isEqualTo(first.getResultImageUrl());
        assertThat(reordered.getRemainingThisWeek()).isEqualTo(2);
        verify(aiServerClient, times(2)).virtualTryOn(any(), any(), anyString(), anyString());
        verify(aiServerClient, times(1)).virtualTryOn(any(), any(), anyString());
        String sorted = java.util.stream.Stream.of(top.getId(), bottom.getId()).map(UUID::toString).sorted()
                .collect(java.util.stream.Collectors.joining(","));
        verify(ops).set(org.mockito.ArgumentMatchers.endsWith(":outfit:" + sorted), anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("내 사진 코디 피팅의 재사용 키는 VTON_PHOTO_MODEL을 따른다")
    void photoOutfitReuseKeyFollowsPhotoModel() {
        Clothes top = piece("TOP", "셔츠");
        Clothes bottom = piece("BOTTOM", "바지");
        owns(top, bottom);

        outfit(service(new VtonResultCache(redisTemplate, Duration.ofDays(7), "gemini", "gemini-2.5-flash-image",
                "gemini-3-pro-image"), 10, 20), PERSON, ids(top, bottom));
        outfit(service(new VtonResultCache(redisTemplate, Duration.ofDays(7), "gemini", "gemini-2.5-flash-image",
                "gemini-3.1-flash-image"), 10, 20), PERSON, ids(top, bottom));

        verify(aiServerClient, times(2)).virtualTryOn(any(), any(), anyString(), anyString());
    }

    // ---- FR-47 avatar fitting ----

    private final UUID avatarId = UUID.randomUUID();
    private static final byte[] AVATAR_PNG = {(byte) 0x89, 'P', 'N', 'G'};

    private void hasAvatar() {
        Avatar avatar = org.mockito.Mockito.mock(Avatar.class);
        given(avatar.getId()).willReturn(avatarId);
        given(avatarService.selected(userId)).willReturn(avatar);
        given(avatarService.imageBytes(avatar)).willReturn(AVATAR_PNG);
        AiVtonResponse response = new AiVtonResponse();
        ReflectionTestUtils.setField(response, "resultImageBase64", Base64.getEncoder().encodeToString(new byte[]{8}));
        given(aiServerClient.virtualTryOnAvatar(any(), anyString(), any(), anyString()))
                .willReturn(CompletableFuture.completedFuture(response));
    }

    private VtonResponse avatarTryOn(VtonService service, List<UUID> ids) {
        return service.tryOnAvatar(userId, new MockMultipartFile("garmentImage", "board.png", "image/png", GARMENT), ids);
    }

    @Test
    @DisplayName("아바타 코디: 아바타 이미지로 한 번 부르고 아바타 횟수만 1 쓴다, 내 사진 횟수는 그대로")
    void avatarFittingUsesAvatarCountOnly() {
        hasAvatar();
        Clothes top = piece("TOP", "흰색 셔츠");
        Clothes bottom = piece("BOTTOM", "검정 슬랙스");
        Clothes shoes = piece("SHOES", "흰색 스니커즈");
        owns(top, bottom, shoes);
        VtonService service = service();

        VtonResponse res = avatarTryOn(service, ids(top, bottom, shoes));

        assertThat(res.getRemainingThisWeek()).isEqualTo(19);
        assertThat(service.quota(userId)).isEqualTo(new VtonQuotaResponse(3, 19));
        verify(aiServerClient).virtualTryOnAvatar(eq(AVATAR_PNG), eq("image/png"), any(),
                eq("top: 흰색 셔츠; bottom: 검정 슬랙스; shoes: 흰색 스니커즈"));
        verify(aiServerClient, never()).virtualTryOn(any(), any(), anyString(), anyString());
        verify(eventRecorder).record(userId, EventType.VTON_USED, Map.of("hasExtra", false));
    }

    @Test
    @DisplayName("같은 아바타·같은 옷 묶음(순서 무관)은 외부 호출 없이 재사용, 옷 사진이 바뀌면 다시 만든다")
    void avatarFittingIsReused() {
        hasAvatar();
        Clothes top = piece("TOP", "셔츠");
        Clothes bottom = piece("BOTTOM", "바지");
        owns(top, bottom);
        VtonService service = service();

        VtonResponse first = avatarTryOn(service, ids(top, bottom));
        VtonResponse again = avatarTryOn(service, ids(bottom, top));
        assertThat(again.getResultImageUrl()).isEqualTo(first.getResultImageUrl());
        assertThat(again.getRemainingThisWeek()).isEqualTo(19);
        verify(aiServerClient, times(1)).virtualTryOnAvatar(any(), anyString(), any(), anyString());

        ReflectionTestUtils.setField(top, "imageUrl", "clothes/new.jpg");
        avatarTryOn(service, ids(top, bottom));
        verify(aiServerClient, times(2)).virtualTryOnAvatar(any(), anyString(), any(), anyString());
        verify(ops, times(2)).set(org.mockito.ArgumentMatchers.startsWith(
                "vton:avatar-result:" + userId + ":" + avatarId + ":"), anyString(), eq(Duration.ofDays(7)));
    }

    @Test
    @DisplayName("아바타 한도를 다 쓰면 429 VTON_WEEKLY_LIMIT, 외부 호출 없음")
    void avatarWeeklyLimit() {
        hasAvatar();
        Clothes top = piece("TOP", "셔츠");
        Clothes bottom = piece("BOTTOM", "바지");
        Clothes shoes = piece("SHOES", "신발");
        owns(top, bottom, shoes);
        VtonService service = service(new VtonResultCache(redisTemplate, Duration.ofDays(7), "gemini", "m"), 3, 1);

        avatarTryOn(service, ids(top, bottom));
        assertThatThrownBy(() -> avatarTryOn(service, ids(top, bottom, shoes)))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VTON_WEEKLY_LIMIT));
        verify(aiServerClient, times(1)).virtualTryOnAvatar(any(), anyString(), any(), anyString());
        assertThat(service.quota(userId).remainingThisWeek()).isEqualTo(3);
    }

    @Test
    @DisplayName("아바타 모드에 clothesIds가 없으면 400 VTON_OUTFIT_INVALID, 아바타가 없으면 404 AVATAR_NOT_FOUND")
    void avatarFittingErrors() {
        hasAvatar();
        VtonService service = service();
        for (List<UUID> request : java.util.Arrays.asList(null, List.<UUID>of())) {
            assertThatThrownBy(() -> avatarTryOn(service, request))
                    .isInstanceOfSatisfying(CustomException.class,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VTON_OUTFIT_INVALID));
        }

        Clothes top = piece("TOP", "셔츠");
        owns(top);
        given(avatarService.selected(userId)).willThrow(new CustomException(ErrorCode.AVATAR_NOT_FOUND));
        assertThatThrownBy(() -> avatarTryOn(service, ids(top)))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AVATAR_NOT_FOUND));
        verify(aiServerClient, never()).virtualTryOnAvatar(any(), anyString(), any(), anyString());
    }

    @Test
    @DisplayName("아바타 모드도 가상 피팅 동의가 없으면 403")
    void avatarFittingNeedsConsent() {
        hasAvatar();
        User user = User.builder().nickname("t").provider(User.AuthProvider.google).providerId("none").build();
        given(userRepository.findById(userId)).willReturn(Optional.of(user));
        Clothes top = piece("TOP", "셔츠");
        owns(top);

        assertThatThrownBy(() -> avatarTryOn(service(), ids(top))).isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VTON_CONSENT_REQUIRED));
        verify(aiServerClient, never()).virtualTryOnAvatar(any(), anyString(), any(), anyString());
    }

    // ---- FR-49 candidate piece ----

    private static final byte[] CANDIDATE = {7, 7, 7};

    private static VtonExtra extra(byte[] photo, String category) {
        return VtonExtra.of(new MockMultipartFile("extraGarment", "c.jpg", "image/jpeg", photo), category);
    }

    private VtonResponse avatarTryOn(VtonService service, List<UUID> ids, VtonExtra extra) {
        return service.tryOnAvatar(userId, new MockMultipartFile("garmentImage", "board.png", "image/png", GARMENT),
                ids, extra);
    }

    @Test
    @DisplayName("후보 아우터 + 내 상의·하의: garmentDesc에 후보 종류를 넣어 한 번 부르고, 옷장을 저장하지 않는다")
    void candidateOuterWithMyTopAndBottom() {
        hasAvatar();
        Clothes top = piece("TOP", "회색 맨투맨");
        Clothes bottom = piece("BOTTOM", "검정 슬랙스");
        owns(top, bottom);

        avatarTryOn(service(), ids(top, bottom), extra(CANDIDATE, "OUTER"));

        verify(aiServerClient).virtualTryOnAvatar(any(), anyString(), any(),
                eq("outer: candidate piece; top: 회색 맨투맨; bottom: 검정 슬랙스"));
        verify(clothesRepository, never()).save(any());
        verify(eventRecorder).record(userId, EventType.VTON_USED, Map.of("hasExtra", true));
    }

    @Test
    @DisplayName("후보만 1벌(clothesIds 없이)도 받고 옷장을 읽지 않는다")
    void candidateAloneIsAllowed() {
        hasAvatar();
        avatarTryOn(service(), null, extra(CANDIDATE, "top"));

        verify(aiServerClient).virtualTryOnAvatar(any(), anyString(), any(), eq("top: candidate piece"));
        verify(clothesRepository, never()).findByUser_IdAndIdIn(any(), any());
    }

    @Test
    @DisplayName("후보 종류가 내 옷과 겹치거나, 합쳐 5벌 이상이면 400 VTON_OUTFIT_INVALID")
    void candidateOverlapOrTooManyIsInvalid() {
        hasAvatar();
        Clothes outer = piece("OUTER", "코트");
        Clothes top = piece("TOP", "셔츠");
        Clothes bottom = piece("BOTTOM", "바지");
        Clothes shoes = piece("SHOES", "신발");
        owns(outer, top, bottom, shoes);
        VtonService service = service();

        assertThatThrownBy(() -> avatarTryOn(service, ids(top, bottom), extra(CANDIDATE, "TOP")))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VTON_OUTFIT_INVALID));
        assertThatThrownBy(() -> avatarTryOn(service, ids(outer, top, bottom, shoes), extra(CANDIDATE, "SHOES")))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VTON_OUTFIT_INVALID));
        verify(aiServerClient, never()).virtualTryOnAvatar(any(), anyString(), any(), anyString());
    }

    @Test
    @DisplayName("extraGarment·extraCategory는 함께 와야 하고, 종류는 아우터·상의·하의·신발만")
    void extraNeedsBothFields() {
        MockMultipartFile photo = new MockMultipartFile("extraGarment", "c.jpg", "image/jpeg", CANDIDATE);
        assertThat(VtonExtra.of(null, null)).isNull();
        assertThat(VtonExtra.of(null, " ")).isNull();
        for (Runnable invalid : List.<Runnable>of(
                () -> VtonExtra.of(photo, null),
                () -> VtonExtra.of(null, "OUTER"),
                () -> VtonExtra.of(photo, "ETC"),
                () -> VtonExtra.of(photo, "UNCLASSIFIED"),
                () -> VtonExtra.of(photo, "HAT"),
                () -> VtonExtra.of(new MockMultipartFile("extraGarment", new byte[0]), "TOP"))) {
            assertThatThrownBy(invalid::run).isInstanceOfSatisfying(CustomException.class,
                    e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VTON_OUTFIT_INVALID));
        }
    }

    @Test
    @DisplayName("같은 후보 사진·같은 옷이면 재사용, 후보 사진이나 종류가 다르면 새로 만든다")
    void candidateReuseDependsOnPhotoAndKind() {
        hasAvatar();
        Clothes top = piece("TOP", "셔츠");
        Clothes bottom = piece("BOTTOM", "바지");
        owns(top, bottom);
        VtonService service = service();

        VtonResponse first = avatarTryOn(service, ids(top, bottom), extra(CANDIDATE, "OUTER"));
        VtonResponse again = avatarTryOn(service, ids(bottom, top), extra(CANDIDATE.clone(), "OUTER"));
        assertThat(again.getResultImageUrl()).isEqualTo(first.getResultImageUrl());
        verify(aiServerClient, times(1)).virtualTryOnAvatar(any(), anyString(), any(), anyString());

        avatarTryOn(service, ids(top, bottom), extra(new byte[]{6, 6}, "OUTER"));
        avatarTryOn(service, ids(top), extra(CANDIDATE, "SHOES"));
        avatarTryOn(service, ids(top, bottom), null);
        verify(aiServerClient, times(4)).virtualTryOnAvatar(any(), anyString(), any(), anyString());
    }

    @Test
    @DisplayName("내 사진 모드도 후보를 받는다: 후보만 있어도 코디 모드, 후보 사진이 다르면 새로 만든다")
    void photoModeTakesCandidate() {
        Clothes bottom = piece("BOTTOM", "바지");
        owns(bottom);
        VtonService service = service();
        MockMultipartFile person = new MockMultipartFile("personImage", "p.jpg", "image/jpeg", PERSON);
        MockMultipartFile board = new MockMultipartFile("garmentImage", "board.png", "image/png", GARMENT);

        service.tryOn(userId, person, board, "", List.of(), extra(CANDIDATE, "OUTER"));
        service.tryOn(userId, person, board, "", ids(bottom), extra(CANDIDATE, "OUTER"));
        service.tryOn(userId, person, board, "", ids(bottom), extra(CANDIDATE.clone(), "OUTER"));
        service.tryOn(userId, person, board, "", ids(bottom), extra(new byte[]{1}, "OUTER"));

        verify(aiServerClient).virtualTryOn(any(), any(), eq("outer: candidate piece"),
                eq(AiServerClient.VTON_MODE_OUTFIT));
        verify(aiServerClient, times(2)).virtualTryOn(any(), any(), eq("outer: candidate piece; bottom: 바지"),
                eq(AiServerClient.VTON_MODE_OUTFIT));
        verify(aiServerClient, never()).virtualTryOn(any(), any(), anyString());
    }

    // ---- FR-50 wearing options ----

    private void styledAiSucceeds() {
        AiVtonResponse response = new AiVtonResponse();
        ReflectionTestUtils.setField(response, "resultImageBase64", Base64.getEncoder().encodeToString(new byte[]{5}));
        given(aiServerClient.virtualTryOnAvatar(any(), anyString(), any(), anyString(), anyString()))
                .willReturn(CompletableFuture.completedFuture(response));
        given(aiServerClient.virtualTryOn(any(), any(), anyString(), anyString(), anyString()))
                .willReturn(CompletableFuture.completedFuture(response));
    }

    private VtonResponse avatarStyled(VtonService service, List<UUID> ids, String styleOptions) {
        return service.tryOnAvatar(userId, new MockMultipartFile("garmentImage", "board.png", "image/png", GARMENT),
                ids, null, VtonStyle.parse(styleOptions));
    }

    @Test
    @DisplayName("아바타 코디 + 옵션: 옵션 이름만 정렬해 AI 서버로 보내고, 같은 옵션은 재사용, 다른 옵션은 새로 만들어 1회 쓴다")
    void avatarStyleIsSentAndPartOfReuseKey() {
        hasAvatar();
        styledAiSucceeds();
        Clothes top = piece("TOP", "흰색 셔츠");
        Clothes bottom = piece("BOTTOM", "검정 슬랙스");
        owns(top, bottom);
        VtonService service = service();

        VtonResponse first = avatarStyled(service, ids(top, bottom), "SLEEVES_ROLLED,TOP_TUCKED_IN");
        VtonResponse again = avatarStyled(service, ids(bottom, top), "TOP_TUCKED_IN,SLEEVES_ROLLED");
        assertThat(again.getResultImageUrl()).isEqualTo(first.getResultImageUrl());
        assertThat(again.getRemainingThisWeek()).isEqualTo(19);
        verify(aiServerClient, times(1)).virtualTryOnAvatar(any(), anyString(), any(),
                eq("top: 흰색 셔츠; bottom: 검정 슬랙스"), eq("TOP_TUCKED_IN,SLEEVES_ROLLED"));

        VtonResponse untucked = avatarStyled(service, ids(top, bottom), "TOP_UNTUCKED");
        assertThat(untucked.getRemainingThisWeek()).isEqualTo(18);
        assertThat(untucked.getResultImageUrl()).isNotEqualTo(first.getResultImageUrl());
        verify(aiServerClient).virtualTryOnAvatar(any(), anyString(), any(), anyString(), eq("TOP_UNTUCKED"));

        // without options: the earlier key and call (no styleOptions field), so it is not the styled result
        avatarStyled(service, ids(top, bottom), null);
        verify(aiServerClient, times(1)).virtualTryOnAvatar(any(), anyString(), any(), anyString());
        verify(eventRecorder, times(1)).record(userId, EventType.VTON_USED, Map.of("hasExtra", false,
                "styleCount", 2));
        verify(eventRecorder, times(1)).record(userId, EventType.VTON_USED, Map.of("hasExtra", false,
                "styleCount", 1));
    }

    @Test
    @DisplayName("옷에 맞지 않는 옵션(하의 없는 PANTS_CUFFED, 하의 없는 TOP_*, 상의·아우터 없는 SLEEVES_*)은 400, 외부 호출 없음")
    void styleMustFitThePieces() {
        hasAvatar();
        styledAiSucceeds();
        Clothes top = piece("TOP", "셔츠");
        Clothes bottom = piece("BOTTOM", "바지");
        Clothes shoes = piece("SHOES", "신발");
        owns(top, bottom, shoes);
        VtonService service = service();

        for (Runnable invalid : List.<Runnable>of(
                () -> avatarStyled(service, ids(top, shoes), "PANTS_CUFFED"),
                () -> avatarStyled(service, ids(top, shoes), "TOP_TUCKED_IN"),
                () -> avatarStyled(service, ids(bottom, shoes), "SLEEVES_ROLLED"))) {
            assertThatThrownBy(invalid::run).isInstanceOfSatisfying(CustomException.class,
                    e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VTON_OUTFIT_INVALID));
        }
        verify(aiServerClient, never()).virtualTryOnAvatar(any(), anyString(), any(), anyString(), anyString());
        assertThat(service.quota(userId).avatarRemainingThisWeek()).isEqualTo(20);
    }

    @Test
    @DisplayName("후보 옷의 종류도 옵션 조건에 든다: 후보 하의 + 내 상의면 TOP_TUCKED_IN 가능")
    void candidateKindCountsForStyle() {
        hasAvatar();
        styledAiSucceeds();
        Clothes top = piece("TOP", "셔츠");
        owns(top);

        service().tryOnAvatar(userId, new MockMultipartFile("garmentImage", "board.png", "image/png", GARMENT),
                ids(top), extra(CANDIDATE, "BOTTOM"), VtonStyle.parse("TOP_TUCKED_IN,PANTS_CUFFED"));

        verify(aiServerClient).virtualTryOnAvatar(any(), anyString(), any(), anyString(),
                eq("TOP_TUCKED_IN,PANTS_CUFFED"));
    }

    @Test
    @DisplayName("한 벌 피팅(single)에 옵션이 오면 400, 내 사진 코디 피팅은 옵션을 보낸다")
    void photoModeStyle() {
        styledAiSucceeds();
        Clothes top = piece("TOP", "셔츠");
        Clothes bottom = piece("BOTTOM", "바지");
        owns(top, bottom);
        VtonService service = service();
        MockMultipartFile person = new MockMultipartFile("personImage", "p.jpg", "image/jpeg", PERSON);
        MockMultipartFile garment = new MockMultipartFile("garmentImage", "g.jpg", "image/jpeg", GARMENT);

        assertThatThrownBy(() -> service.tryOn(userId, person, garment, "", null, null,
                VtonStyle.parse("SLEEVES_ROLLED"))).isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VTON_OUTFIT_INVALID));
        verify(aiServerClient, never()).virtualTryOn(any(), any(), anyString());

        service.tryOn(userId, person, garment, "", ids(top, bottom), null, VtonStyle.parse("PANTS_LONG"));
        service.tryOn(userId, person, garment, "", ids(top, bottom), null, VtonStyle.parse("PANTS_LONG"));
        service.tryOn(userId, person, garment, "", ids(top, bottom), null, VtonStyle.parse("PANTS_CUFFED"));

        verify(aiServerClient, times(1)).virtualTryOn(any(), any(), eq("top: 셔츠; bottom: 바지"),
                eq(AiServerClient.VTON_MODE_OUTFIT), eq("PANTS_LONG"));
        verify(aiServerClient, times(1)).virtualTryOn(any(), any(), anyString(), anyString(), eq("PANTS_CUFFED"));
        assertThat(service.quota(userId).remainingThisWeek()).isEqualTo(1);
    }
}
