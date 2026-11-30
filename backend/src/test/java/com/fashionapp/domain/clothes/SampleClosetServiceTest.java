package com.fashionapp.domain.clothes;

import com.fashionapp.domain.event.EventRecorder;
import com.fashionapp.domain.event.EventType;
import com.fashionapp.domain.user.User;
import com.fashionapp.domain.user.UserRepository;
import com.fashionapp.domain.wear.WearRecordRepository;
import com.fashionapp.infra.ImageStorage;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** FR-32: sample closet catalog, one-time creation, removing samples only, and the isSample response field. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SampleClosetServiceTest {

    @Mock private ClothesRepository clothesRepository;
    @Mock private UserRepository userRepository;
    @Mock private WearRecordRepository wearRecordRepository;
    @Mock private ImageStorage imageStorage;
    @Mock private ClothesEmbedder clothesEmbedder;
    @Mock private EventRecorder eventRecorder;

    private final SampleClosetCatalog catalog = new SampleClosetCatalog(new ObjectMapper());
    private final UUID userId = UUID.randomUUID();
    private SampleClosetService service;

    @BeforeEach
    void setUp() {
        SampleClosetWriter writer = new SampleClosetWriter(clothesRepository, userRepository, wearRecordRepository,
                imageStorage, catalog);
        service = new SampleClosetService(writer, clothesRepository, clothesEmbedder, eventRecorder);
        User user = User.builder().id(userId).nickname("테스터").provider(User.AuthProvider.google)
                .providerId("g-1").build();
        given(userRepository.findByIdForUpdate(userId)).willReturn(Optional.of(user));
        given(imageStorage.storeBytes(any(), anyString(), anyString(), any()))
                .willAnswer(inv -> "clothes/" + userId + "/" + UUID.randomUUID() + ".png");
        given(clothesRepository.saveAll(any())).willAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("카탈로그는 상의3·하의2·아우터1·신발2의 고정 8벌이고 이미지는 모두 읽을 수 있는 PNG다")
    void catalogHasEightFixedPiecesWithPngIllustrations() throws IOException {
        List<SampleClosetCatalog.Item> items = catalog.items();

        assertThat(items).hasSize(8);
        assertThat(items).extracting(SampleClosetCatalog.Item::category).containsExactlyInAnyOrder(
                ClothesCategory.TOP, ClothesCategory.TOP, ClothesCategory.TOP, ClothesCategory.BOTTOM,
                ClothesCategory.BOTTOM, ClothesCategory.OUTER, ClothesCategory.SHOES, ClothesCategory.SHOES);
        for (SampleClosetCatalog.Item item : items) {
            assertThat(item.color()).isNotBlank();
            assertThat(item.name()).isNotBlank();
            assertThat(ImageIO.read(new ByteArrayInputStream(item.image()))).as(item.key()).isNotNull();
        }
    }

    @Test
    @DisplayName("샘플이 없으면 8벌을 is_sample=true로 만들고 임베딩·SAMPLE_CLOSET_ADDED(개수만)를 남긴다")
    void createsEightSamplePieces() {
        given(clothesRepository.existsByUser_IdAndSampleTrue(userId)).willReturn(false);

        SampleClosetResponse response = service.create(userId);

        assertThat(response).isEqualTo(new SampleClosetResponse(true, 8, 0));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Clothes>> saved = ArgumentCaptor.forClass(List.class);
        verify(clothesRepository).saveAll(saved.capture());
        assertThat(saved.getValue()).hasSize(8).allMatch(Clothes::isSampleItem);
        assertThat(saved.getValue()).extracting(Clothes::getName).contains("화이트 옥스퍼드 셔츠", "브라운 로퍼");
        verify(imageStorage, times(8)).storeBytes(any(), eq("image/png"), eq("clothes"), eq(userId));
        verify(clothesEmbedder).fillBatch(saved.getValue());
        verify(eventRecorder).record(userId, EventType.SAMPLE_CLOSET_ADDED, Map.of("pieces", 8));
    }

    @Test
    @DisplayName("이미 샘플이 있으면 아무것도 만들지 않고 그대로 둔다 (멱등)")
    void secondCreateKeepsExistingSamples() {
        given(clothesRepository.existsByUser_IdAndSampleTrue(userId)).willReturn(true);
        given(clothesRepository.findByUser_IdAndSampleTrue(userId)).willReturn(samples(8));

        SampleClosetResponse response = service.create(userId);

        assertThat(response).isEqualTo(new SampleClosetResponse(false, 8, 0));
        verify(clothesRepository, never()).saveAll(any());
        verify(imageStorage, never()).storeBytes(any(), anyString(), anyString(), any());
        verify(eventRecorder, never()).record(any(), any(), anyMap());
    }

    @Test
    @DisplayName("저장 중 실패하면 이미 올린 샘플 이미지를 지우고 예외를 그대로 던진다")
    void failedSaveCleansUpImages() {
        given(clothesRepository.existsByUser_IdAndSampleTrue(userId)).willReturn(false);
        given(clothesRepository.saveAll(any())).willThrow(new IllegalStateException("db down"));

        assertThatThrownBy(() -> service.create(userId)).isInstanceOf(IllegalStateException.class);

        verify(imageStorage, times(8)).delete(anyString());
        verify(eventRecorder, never()).record(any(), any(), anyMap());
    }

    @Test
    @DisplayName("샘플 지우기: 샘플 옷과 그 착용 기록·이미지만 지우고 SAMPLE_CLOSET_REMOVED를 남긴다")
    void deleteRemovesSamplesAndTheirWears() {
        List<Clothes> samples = samples(2);
        given(clothesRepository.findByUser_IdAndSampleTrue(userId)).willReturn(samples);
        given(wearRecordRepository.deleteAllByClothesId(samples.get(0).getId())).willReturn(3);

        SampleClosetResponse response = service.delete(userId);

        assertThat(response).isEqualTo(new SampleClosetResponse(false, 0, 2));
        verify(clothesRepository).deleteAll(samples);
        verify(wearRecordRepository).deleteAllByClothesId(samples.get(0).getId());
        verify(wearRecordRepository).deleteAllByClothesId(samples.get(1).getId());
        verify(wearRecordRepository, never()).deleteAllByUserId(any());
        verify(imageStorage).delete(samples.get(0).getImageUrl());
        verify(imageStorage).delete(samples.get(1).getImageUrl());
        verify(eventRecorder).record(userId, EventType.SAMPLE_CLOSET_REMOVED, Map.of("pieces", 2, "wears", 3));
    }

    @Test
    @DisplayName("응답의 isSample: 샘플 옷은 true, 예전 행(null)과 직접 등록한 옷은 false")
    void responseCarriesIsSample() throws Exception {
        Clothes sample = Clothes.builder().sample(true).build();
        Clothes legacy = Clothes.builder().build();
        Clothes real = Clothes.builder().sample(false).build();
        assertThat(sample.isSampleItem()).isTrue();
        assertThat(legacy.isSampleItem()).isFalse();
        assertThat(real.isSampleItem()).isFalse();

        String json = new ObjectMapper().findAndRegisterModules()
                .writeValueAsString(ClothesResponse.builder().category(ClothesCategory.TOP).sample(true).build());
        assertThat(json).contains("\"isSample\":true").doesNotContain("\"sample\"");
    }

    private List<Clothes> samples(int count) {
        return java.util.stream.IntStream.range(0, count)
                .mapToObj(i -> Clothes.builder().id(UUID.randomUUID()).category("TOP").sample(true)
                        .imageUrl("clothes/" + userId + "/" + UUID.randomUUID() + ".png").build())
                .toList();
    }
}
