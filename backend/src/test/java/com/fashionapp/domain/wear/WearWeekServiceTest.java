package com.fashionapp.domain.wear;

import com.fashionapp.domain.clothes.Clothes;
import com.fashionapp.domain.clothes.ClothesCategory;
import com.fashionapp.domain.clothes.ClothesRepository;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import com.fashionapp.infra.ImageStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

/** FR-43: the Monday–Sunday week of wear records grouped by day. */
@ExtendWith(MockitoExtension.class)
class WearWeekServiceTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 23);
    private static final LocalDate SUNDAY = MONDAY.plusDays(6);

    @Mock private WearRecordRepository wearRecordRepository;
    @Mock private ClothesRepository clothesRepository;
    @Mock private ImageStorage imageStorage;

    private WearWeekService service;
    private final UUID userId = UUID.randomUUID();
    private final UUID top = UUID.randomUUID();
    private final UUID bottom = UUID.randomUUID();
    private final UUID shoes = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new WearWeekService(wearRecordRepository, clothesRepository, imageStorage);
    }

    private static WearRecord record(UUID clothesId, LocalDate day) {
        WearRecord record = newRecord();
        ReflectionTestUtils.setField(record, "clothesId", clothesId);
        ReflectionTestUtils.setField(record, "wornOn", day);
        return record;
    }

    private static WearRecord newRecord() {
        try {
            var ctor = WearRecord.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Clothes clothes(UUID id, String category, String name) {
        return Clothes.builder().id(id).imageUrl("clothes/" + name + ".jpg").category(category).name(name).build();
    }

    private void records(WearRecord... records) {
        given(wearRecordRepository.findByUserIdAndWornOnBetween(userId, MONDAY, SUNDAY)).willReturn(Arrays.asList(records));
    }

    private void owns(Clothes... owned) {
        given(clothesRepository.findByUser_IdAndIdIn(eq(userId), anyCollection())).willReturn(List.of(owned));
        given(imageStorage.resolveUrl(anyString())).willAnswer(inv -> "/img/" + inv.getArgument(0));
    }

    @Test
    @DisplayName("주 중간 날짜를 주면 그 주 월~일 7일을 날짜별 옷 목록으로 돌려준다")
    void groupsWeekByDay() {
        records(record(top, MONDAY), record(bottom, MONDAY), record(shoes, MONDAY.plusDays(2)),
                record(top, MONDAY.plusDays(2)));
        owns(clothes(top, "TOP", "흰 셔츠"), clothes(bottom, "BOTTOM", "슬랙스"), clothes(shoes, "SHOES", "스니커즈"));

        WearWeekResponse week = service.week(userId, "2026-11-26");

        assertThat(week.start()).isEqualTo(MONDAY);
        assertThat(week.end()).isEqualTo(SUNDAY);
        assertThat(week.days()).extracting(WearWeekResponse.Day::date)
                .containsExactly(MONDAY, MONDAY.plusDays(1), MONDAY.plusDays(2), MONDAY.plusDays(3),
                        MONDAY.plusDays(4), MONDAY.plusDays(5), SUNDAY);
        assertThat(week.recordedDays()).isEqualTo(2);
        assertThat(week.distinctClothesCount()).isEqualTo(3);
        assertThat(week.days().get(0).clothes()).extracting(WearWeekResponse.Piece::id).containsExactly(top, bottom);
        assertThat(week.days().get(1).clothes()).isEmpty();
        assertThat(week.days().get(2).clothes()).extracting(WearWeekResponse.Piece::id).containsExactly(top, shoes);
        WearWeekResponse.Piece first = week.days().get(0).clothes().get(0);
        assertThat(first.name()).isEqualTo("흰 셔츠");
        assertThat(first.category()).isEqualTo(ClothesCategory.TOP);
        assertThat(first.imageUrl()).isEqualTo("/img/clothes/흰 셔츠.jpg");
    }

    @Test
    @DisplayName("같은 날 같은 옷은 한 번만 나온다")
    void sameDaySamePieceOnce() {
        records(record(top, MONDAY), record(top, MONDAY));
        owns(clothes(top, "TOP", "티"));

        WearWeekResponse week = service.week(userId, "2026-11-23");

        assertThat(week.days().get(0).clothes()).hasSize(1);
        assertThat(week.recordedDays()).isEqualTo(1);
        assertThat(week.distinctClothesCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("일요일 날짜는 그 앞 월요일부터의 주다")
    void sundayBelongsToPrecedingMonday() {
        records();

        WearWeekResponse week = service.week(userId, "2026-11-29");

        assertThat(week.start()).isEqualTo(MONDAY);
        assertThat(week.recordedDays()).isZero();
        assertThat(week.distinctClothesCount()).isZero();
        assertThat(week.days()).hasSize(7).allMatch(d -> d.clothes().isEmpty());
    }

    @Test
    @DisplayName("내 옷장에 없는(지워진) 옷 기록은 빠지고 그날은 기록 없는 날로 센다")
    void missingPiecesAreDropped() {
        records(record(top, MONDAY), record(bottom, MONDAY.plusDays(1)));
        owns(clothes(top, "TOP", "티"));

        WearWeekResponse week = service.week(userId, "2026-11-23");

        assertThat(week.recordedDays()).isEqualTo(1);
        assertThat(week.days().get(1).clothes()).isEmpty();
    }

    @Test
    @DisplayName("date가 없거나 형식이 틀리면 400")
    void dateRequired() {
        for (String raw : new String[]{null, " ", "2026/11/23", "어제"}) {
            assertThatThrownBy(() -> service.week(userId, raw))
                    .isInstanceOf(CustomException.class)
                    .extracting(e -> ((CustomException) e).getErrorCode())
                    .isEqualTo(ErrorCode.INVALID_WEAR_WEEK_DATE);
        }
        verifyNoInteractions(wearRecordRepository);
    }
}
