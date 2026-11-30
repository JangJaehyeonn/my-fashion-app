package com.fashionapp.domain.purchase;

import com.fashionapp.domain.clothes.Clothes;
import com.fashionapp.domain.clothes.ClothesCategory;
import com.fashionapp.domain.clothes.ClothesClassification;
import com.fashionapp.domain.clothes.ClothesRepository;
import com.fashionapp.domain.clothes.ClothesResponse;
import com.fashionapp.domain.clothes.ClothesSeason;
import com.fashionapp.domain.clothes.ClothesService;
import com.fashionapp.domain.wear.WearService;
import com.fashionapp.domain.wear.WearStat;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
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
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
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

/** FR-12 purchase check records and decisions; storage, Redis draft and DB are mocked. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PurchaseRecordServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-22T03:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10};
    private static final PurchaseCheckResponse.Item ITEM = new PurchaseCheckResponse.Item(ClothesCategory.TOP,
            "블랙", "블랙 hoodie", "오버핏", "면", "무지", "WINTER");

    @Mock private PurchaseCheckRepository repository;
    @Mock private PurchaseDraftStore draftStore;
    @Mock private ImageStorage imageStorage;
    @Mock private ClothesService clothesService;
    @Mock private ClothesRepository clothesRepository;
    @Mock private com.fashionapp.domain.event.EventRecorder eventRecorder;
    @Mock private WearService wearService;

    private final UUID userId = UUID.randomUUID();
    private PurchaseRecordService service;

    @BeforeEach
    void setUp() {
        service = new PurchaseRecordService(repository, draftStore, imageStorage, clothesService, clothesRepository,
                CLOCK, eventRecorder, wearService);
        given(imageStorage.storeBytesAt(anyString(), any(), anyString())).willAnswer(inv -> inv.getArgument(0));
        given(imageStorage.resolveUrl(anyString())).willAnswer(inv -> "http://img/" + inv.getArgument(0));
        given(repository.claimUndecided(any(), anyString())).willReturn(1);
        given(repository.save(any())).willAnswer(inv -> inv.getArgument(0));
    }

    private PurchaseCheck stored(Instant createdAt) {
        UUID id = UUID.randomUUID();
        PurchaseCheck check = new PurchaseCheck(id, userId, ITEM, PurchaseVerdict.THINK, 4, 39000L, 1950L,
                "tmp/" + userId + "/" + id + ".jpg", createdAt);
        given(repository.findByIdAndUserId(id, userId)).willReturn(Optional.of(check));
        given(imageStorage.readBytes(check.getTempPhotoKey())).willReturn(Optional.of(JPEG));
        return check;
    }

    @Test
    @DisplayName("판정하면 사진을 tmp/{userId}/{checkId}.jpg에 두고 UNDECIDED 기록과 속성·임베딩 초안을 남긴다")
    void openStoresTempPhotoAndRecord() {
        float[] vector = {1f, 2f};
        UUID checkId = service.open(userId, JPEG, "image/jpeg", ITEM, PurchaseVerdict.BUY, 5, null, null, vector);

        ArgumentCaptor<PurchaseCheck> saved = ArgumentCaptor.forClass(PurchaseCheck.class);
        verify(repository).save(saved.capture());
        PurchaseCheck check = saved.getValue();
        assertThat(check.getId()).isEqualTo(checkId);
        assertThat(check.getTempPhotoKey()).isEqualTo("tmp/" + userId + "/" + checkId + ".jpg");
        assertThat(check.decisionValue()).isEqualTo(PurchaseDecision.UNDECIDED);
        assertThat(check.getCategory()).isEqualTo("TOP");
        assertThat(check.getPlus()).isEqualTo(5);
        assertThat(check.getPrice()).isNull();
        assertThat(check.getCreatedAt()).isEqualTo(NOW);
        verify(imageStorage).storeBytesAt(check.getTempPhotoKey(), JPEG, "image/jpeg");
        verify(draftStore).save(checkId, new PurchaseDraftStore.Draft("오버핏", "면", "무지", "WINTER", vector));
    }

    @Test
    @DisplayName("기록 저장이 실패하면 임시 사진을 지운다")
    void openDeletesPhotoWhenRecordFails() {
        given(repository.save(any())).willThrow(new IllegalStateException("db down"));
        assertThatThrownBy(() -> service.open(userId, JPEG, "image/jpeg", ITEM, PurchaseVerdict.BUY, 5, null, null, null))
                .isInstanceOf(IllegalStateException.class);
        verify(imageStorage).delete(org.mockito.ArgumentMatchers.startsWith("tmp/" + userId + "/"));
    }

    @Test
    @DisplayName("BUY: 임시 사진을 옷 사진으로 옮기고 분석한 속성·임베딩 그대로 옷을 만든 뒤 임시 사진을 지운다 (재분류 없음)")
    void buyCreatesClothesFromDraft() {
        PurchaseCheck check = stored(NOW.minus(Duration.ofMinutes(10)));
        float[] vector = {0.5f};
        given(draftStore.find(check.getId()))
                .willReturn(Optional.of(new PurchaseDraftStore.Draft("오버핏", "면", "무지", "WINTER", vector)));
        given(imageStorage.storeBytes(JPEG, "image/jpeg", "clothes", userId)).willReturn("clothes/new.jpg");
        UUID clothesId = UUID.randomUUID();
        given(clothesService.registerPurchased(eq(userId), eq("clothes/new.jpg"), any(), eq(vector)))
                .willReturn(ClothesResponse.builder().id(clothesId).category(ClothesCategory.TOP).build());
        Clothes created = Clothes.builder().id(clothesId).imageUrl("clothes/new.jpg").category("TOP").build();
        given(clothesRepository.findByUser_IdAndIdIn(eq(userId), any())).willReturn(List.of(created));
        String tempKey = check.getTempPhotoKey();

        PurchaseDecisionResponse response = service.decide(userId, check.getId(), PurchaseDecisionRequest.Choice.BUY);

        ArgumentCaptor<ClothesClassification> classification = ArgumentCaptor.forClass(ClothesClassification.class);
        verify(clothesService).registerPurchased(eq(userId), eq("clothes/new.jpg"), classification.capture(), eq(vector));
        assertThat(classification.getValue()).isEqualTo(new ClothesClassification(ClothesCategory.TOP, "블랙",
                "블랙 hoodie", "오버핏", "면", "무지", ClothesSeason.WINTER));
        verify(imageStorage).delete(tempKey);
        verify(draftStore).delete(List.of(check.getId()));
        assertThat(response.clothes().getId()).isEqualTo(clothesId);
        assertThat(response.check().decision()).isEqualTo(PurchaseDecision.BOUGHT);
        assertThat(response.check().clothesId()).isEqualTo(clothesId);
        assertThat(response.check().imageUrl()).isEqualTo("http://img/clothes/new.jpg");
        assertThat(check.getTempPhotoKey()).isNull();
    }

    @Test
    @DisplayName("BUY: Redis 초안이 없으면 기록의 이름·카테고리·색으로 만들고 임베딩은 새로 계산하게 null을 넘긴다")
    void buyWithoutDraftUsesRecord() {
        PurchaseCheck check = stored(NOW.minus(Duration.ofMinutes(1)));
        given(draftStore.find(check.getId())).willReturn(Optional.empty());
        given(imageStorage.storeBytes(any(), anyString(), anyString(), any())).willReturn("clothes/new.jpg");
        given(clothesService.registerPurchased(any(), anyString(), any(), any()))
                .willReturn(ClothesResponse.builder().id(UUID.randomUUID()).build());

        service.decide(userId, check.getId(), PurchaseDecisionRequest.Choice.BUY);

        verify(clothesService).registerPurchased(userId, "clothes/new.jpg",
                new ClothesClassification(ClothesCategory.TOP, "블랙", "블랙 hoodie"), null);
    }

    @Test
    @DisplayName("BUY 중 옷 만들기가 실패하면 결정을 UNDECIDED로 되돌리고 임시 사진은 남긴다")
    void buyFailureReleasesClaim() {
        PurchaseCheck check = stored(NOW.minus(Duration.ofMinutes(1)));
        given(imageStorage.storeBytes(any(), anyString(), anyString(), any()))
                .willThrow(new CustomException(ErrorCode.IMAGE_UPLOAD_FAILED));

        assertThatThrownBy(() -> service.decide(userId, check.getId(), PurchaseDecisionRequest.Choice.BUY))
                .isInstanceOf(CustomException.class);
        verify(repository).releaseClaim(check.getId(), "BOUGHT");
        verify(imageStorage, never()).delete(anyString());
    }

    @Test
    @DisplayName("SKIP: 임시 사진을 바로 지우고 SKIPPED로 기록하며 옷은 만들지 않는다")
    void skipDeletesPhoto() {
        PurchaseCheck check = stored(NOW.minus(Duration.ofMinutes(29)));
        String tempKey = check.getTempPhotoKey();

        PurchaseDecisionResponse response = service.decide(userId, check.getId(), PurchaseDecisionRequest.Choice.SKIP);

        verify(imageStorage).delete(tempKey);
        assertThat(response.clothes()).isNull();
        assertThat(response.check().decision()).isEqualTo(PurchaseDecision.SKIPPED);
        assertThat(response.check().imageUrl()).isNull();
        assertThat(check.getTempPhotoKey()).isNull();
        verify(clothesService, never()).registerPurchased(any(), any(), any(), any());
        verify(eventRecorder).record(userId, com.fashionapp.domain.event.EventType.PURCHASE_DECIDED,
                Map.of("decision", "SKIP", "verdict", check.getVerdict(), "sample", false));
    }

    @Test
    @DisplayName("FR-14: 결정이 실패하면 PURCHASE_DECIDED를 남기지 않는다")
    void failedDecisionRecordsNoEvent() {
        PurchaseCheck check = stored(NOW.minus(Duration.ofMinutes(1)));
        given(imageStorage.storeBytes(any(), anyString(), anyString(), any()))
                .willThrow(new CustomException(ErrorCode.IMAGE_UPLOAD_FAILED));

        assertThatThrownBy(() -> service.decide(userId, check.getId(), PurchaseDecisionRequest.Choice.BUY))
                .isInstanceOf(CustomException.class);
        verify(eventRecorder, never()).record(any(), any(), any());
    }

    @Test
    @DisplayName("SKIP 때 사진 삭제가 실패하면 키를 남겨 스케줄러가 다시 지우게 한다")
    void skipKeepsKeyWhenDeleteFails() {
        PurchaseCheck check = stored(NOW.minus(Duration.ofMinutes(1)));
        willThrow(new IllegalStateException("io")).given(imageStorage).delete(anyString());

        service.decide(userId, check.getId(), PurchaseDecisionRequest.Choice.SKIP);

        assertThat(check.decisionValue()).isEqualTo(PurchaseDecision.SKIPPED);
        assertThat(check.getTempPhotoKey()).isNotNull();
    }

    @Test
    @DisplayName("판정 후 30분이 지나면 BUY·SKIP 모두 410이고 아무것도 바꾸지 않는다")
    void expiredIsGone() {
        PurchaseCheck check = stored(NOW.minus(PurchaseCheck.PHOTO_TTL));
        for (PurchaseDecisionRequest.Choice choice : PurchaseDecisionRequest.Choice.values()) {
            assertError(() -> service.decide(userId, check.getId(), choice), ErrorCode.PURCHASE_CHECK_EXPIRED);
        }
        verify(repository, never()).claimUndecided(any(), anyString());
    }

    @Test
    @DisplayName("스케줄러가 사진을 지운 기록(키 없음)이나 사진 파일이 없는 BUY도 410")
    void photoGoneIsGone() {
        PurchaseCheck cleaned = stored(NOW.minus(Duration.ofMinutes(5)));
        cleaned.photoRemoved();
        assertError(() -> service.decide(userId, cleaned.getId(), PurchaseDecisionRequest.Choice.SKIP),
                ErrorCode.PURCHASE_CHECK_EXPIRED);

        PurchaseCheck missingFile = stored(NOW.minus(Duration.ofMinutes(5)));
        given(imageStorage.readBytes(missingFile.getTempPhotoKey())).willReturn(Optional.empty());
        assertError(() -> service.decide(userId, missingFile.getId(), PurchaseDecisionRequest.Choice.BUY),
                ErrorCode.PURCHASE_CHECK_EXPIRED);
        verify(clothesService, never()).registerPurchased(any(), any(), any(), any());
    }

    @Test
    @DisplayName("다른 사용자의 checkId는 조회·결정 모두 404")
    void otherUsersCheckIsNotFound() {
        PurchaseCheck check = stored(NOW);
        UUID other = UUID.randomUUID();
        given(repository.findByIdAndUserId(check.getId(), other)).willReturn(Optional.empty());

        assertError(() -> service.get(other, check.getId()), ErrorCode.PURCHASE_CHECK_NOT_FOUND);
        assertError(() -> service.decide(other, check.getId(), PurchaseDecisionRequest.Choice.BUY),
                ErrorCode.PURCHASE_CHECK_NOT_FOUND);
        verify(imageStorage, never()).delete(anyString());
    }

    @Test
    @DisplayName("이미 결정했거나 동시에 다른 결정이 먼저 이기면 409")
    void alreadyDecidedIsConflict() {
        PurchaseCheck check = stored(NOW);
        given(repository.claimUndecided(check.getId(), "SKIPPED")).willReturn(0);
        assertError(() -> service.decide(userId, check.getId(), PurchaseDecisionRequest.Choice.SKIP),
                ErrorCode.PURCHASE_ALREADY_DECIDED);

        check.markSkipped();
        assertError(() -> service.decide(userId, check.getId(), PurchaseDecisionRequest.Choice.BUY),
                ErrorCode.PURCHASE_ALREADY_DECIDED);
    }

    @Test
    @DisplayName("목록: 최신 20건을 요청하고 BUY 건만 옷 사진 URL이 있다 (나중에 옷을 지웠으면 없음)")
    void historyHasPhotoOnlyForBought() {
        PurchaseCheck bought = stored(NOW);
        UUID clothesId = UUID.randomUUID();
        bought.markBought(clothesId);
        PurchaseCheck deletedClothes = stored(NOW.minusSeconds(1));
        deletedClothes.markBought(UUID.randomUUID());
        PurchaseCheck undecided = stored(NOW.minusSeconds(2));
        given(repository.findByUserIdOrderByCreatedAtDescIdDesc(eq(userId), any()))
                .willReturn(List.of(bought, deletedClothes, undecided));
        given(clothesRepository.findByUser_IdAndIdIn(eq(userId), any())).willReturn(List.of(
                Clothes.builder().id(clothesId).imageUrl("clothes/a.jpg").category("TOP").build()));

        List<PurchaseRecordResponse> history = service.history(userId);

        verify(repository).findByUserIdOrderByCreatedAtDescIdDesc(userId,
                org.springframework.data.domain.PageRequest.of(0, 20));
        assertThat(history).extracting(PurchaseRecordResponse::id)
                .containsExactly(bought.getId(), deletedClothes.getId(), undecided.getId());
        assertThat(history).extracting(PurchaseRecordResponse::imageUrl)
                .containsExactly("http://img/clothes/a.jpg", null, null);
        assertThat(history.get(2).decision()).isEqualTo(PurchaseDecision.UNDECIDED);
        assertThat(history.get(0).plus()).isEqualTo(4);
        assertThat(history.get(0).verdict()).isEqualTo(PurchaseVerdict.THINK);
        assertThat(history.get(0).price()).isEqualTo(39000L);
    }

    @Test
    @DisplayName("FR-20: 산 옷은 판정 때 예상 1회 가격과 지금까지 착용 횟수·지금 1회 가격을 준다")
    void historyHasCostPerWearOfBoughtPieces() {
        PurchaseCheck worn = stored(NOW);
        UUID wornId = UUID.randomUUID();
        worn.markBought(wornId);
        PurchaseCheck unworn = stored(NOW.minusSeconds(1));
        UUID unwornId = UUID.randomUUID();
        unworn.markBought(unwornId);
        PurchaseCheck undecided = stored(NOW.minusSeconds(2));
        given(repository.findByUserIdOrderByCreatedAtDescIdDesc(eq(userId), any()))
                .willReturn(List.of(worn, unworn, undecided));
        given(clothesRepository.findByUser_IdAndIdIn(eq(userId), any())).willReturn(List.of(
                Clothes.builder().id(wornId).imageUrl("clothes/a.jpg").category("TOP").build(),
                Clothes.builder().id(unwornId).imageUrl("clothes/b.jpg").category("TOP").build()));
        given(wearService.statsFor(userId)).willReturn(Map.of(wornId,
                new WearStat(wornId, 7, java.time.LocalDate.of(2026, 11, 21))));

        List<PurchaseRecordResponse> history = service.history(userId);

        assertThat(history).extracting(PurchaseRecordResponse::expectedCostPerWear)
                .containsExactly(1950L, 1950L, 1950L);
        assertThat(history).extracting(PurchaseRecordResponse::wearCount).containsExactly(7L, 0L, null);
        // 39000 / 7 = 5571.4 -> 5571; never worn or not bought -> null
        assertThat(history).extracting(PurchaseRecordResponse::currentCostPerWear)
                .containsExactly(5571L, null, null);
    }

    @Test
    @DisplayName("FR-20: 이번 달 요약은 한국 날짜로 이번 달 1일 0시부터의 판정 수와 산 옷의 +N 합이다")
    void summaryCountsThisMonth() {
        Instant monthStart = Instant.parse("2026-10-31T15:00:00Z"); // 2026-11-01 00:00 KST
        given(repository.countByUserIdAndCreatedAtGreaterThanEqual(userId, monthStart)).willReturn(6L);
        given(repository.sumBoughtPlusSince(userId, monthStart)).willReturn(9L);

        assertThat(service.summary(userId)).isEqualTo(new PurchaseSummaryResponse(6, 9));
    }

    @Test
    @DisplayName("FR-20: 실제 1회 가격은 가격 ÷ 착용 횟수(반올림)이고 가격이 없거나 0회면 null이다")
    void actualCostPerWear() {
        assertThat(ExpectedWears.actualCostPerWear(10000L, 3L)).isEqualTo(3333L);
        assertThat(ExpectedWears.actualCostPerWear(10000L, 0L)).isNull();
        assertThat(ExpectedWears.actualCostPerWear(null, 3L)).isNull();
        assertThat(ExpectedWears.actualCostPerWear(10000L, null)).isNull();
    }

    @Test
    @DisplayName("FR-13: 결정 전 건은 기록·초안의 분석값과 가격을 돌려준다")
    void editableReturnsAnalysedAttributes() {
        PurchaseCheck check = stored(NOW.minus(Duration.ofMinutes(10)));
        given(draftStore.find(check.getId()))
                .willReturn(Optional.of(new PurchaseDraftStore.Draft("오버핏", "면", "무지", "WINTER", null)));

        PurchaseRecordService.Editable editable = service.editable(userId, check.getId());

        assertThat(editable.current()).isEqualTo(new ClothesClassification(ClothesCategory.TOP, "블랙",
                "블랙 hoodie", "오버핏", "면", "무지", ClothesSeason.WINTER));
        assertThat(editable.price()).isEqualTo(39000L);
    }

    @Test
    @DisplayName("FR-13: BUY·SKIP이 끝난 건은 409, 30분이 지난 건은 410, 남의 건은 404")
    void editableRejectsDecidedExpiredAndOthers() {
        PurchaseCheck bought = stored(NOW.minus(Duration.ofMinutes(10)));
        bought.markBought(UUID.randomUUID());
        PurchaseCheck skipped = stored(NOW.minus(Duration.ofMinutes(10)));
        skipped.markSkipped();
        PurchaseCheck expired = stored(NOW.minus(Duration.ofMinutes(31)));

        assertError(() -> service.editable(userId, bought.getId()), ErrorCode.PURCHASE_ALREADY_DECIDED);
        assertError(() -> service.editable(userId, skipped.getId()), ErrorCode.PURCHASE_ALREADY_DECIDED);
        assertError(() -> service.editable(userId, expired.getId()), ErrorCode.PURCHASE_CHECK_EXPIRED);
        assertError(() -> service.editable(UUID.randomUUID(), bought.getId()), ErrorCode.PURCHASE_CHECK_NOT_FOUND);
    }

    @Test
    @DisplayName("FR-13: 재판정 결과로 같은 기록을 결정 전일 때만 고치고 초안의 속성·임베딩을 바꾼다")
    void reanalyzedUpdatesRecordAndDraft() {
        UUID checkId = UUID.randomUUID();
        float[] vector = {0.25f};
        PurchaseCheckResponse.Item item = new PurchaseCheckResponse.Item(ClothesCategory.BOTTOM, "블랙",
                "블랙 hoodie", "와이드", "면", "무지", "WINTER");
        given(repository.updateUndecided(checkId, "블랙 hoodie", "BOTTOM", "블랙", "SIMILAR", 2, 1500L)).willReturn(1);

        service.reanalyzed(checkId, item, PurchaseVerdict.SIMILAR, 2, 1500L, vector);

        verify(draftStore).save(checkId, new PurchaseDraftStore.Draft("와이드", "면", "무지", "WINTER", vector));
    }

    @Test
    @DisplayName("FR-13: 재판정 중에 결정이 먼저 끝났으면 409이고 초안을 덮어쓰지 않는다")
    void reanalyzedAfterDecisionIsConflict() {
        UUID checkId = UUID.randomUUID();
        given(repository.updateUndecided(any(), any(), any(), any(), any(), org.mockito.ArgumentMatchers.anyInt(),
                any()))
                .willReturn(0);

        assertError(() -> service.reanalyzed(checkId, ITEM, PurchaseVerdict.THINK, 4, null, null),
                ErrorCode.PURCHASE_ALREADY_DECIDED);
        verify(draftStore, never()).save(any(), any());
    }

    private static void assertError(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }
}
