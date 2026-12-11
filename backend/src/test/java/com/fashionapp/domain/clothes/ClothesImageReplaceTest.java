package com.fashionapp.domain.clothes;

import com.fashionapp.domain.event.EventRecorder;
import com.fashionapp.domain.user.User;
import com.fashionapp.domain.user.UserRepository;
import com.fashionapp.domain.wear.WearRecordRepository;
import com.fashionapp.domain.wear.WearStat;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import com.fashionapp.infra.AiServerClient;
import com.fashionapp.infra.ImageStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** FR-44: PUT /api/clothes/{id}/image swaps the photo only. */
@ExtendWith(MockitoExtension.class)
class ClothesImageReplaceTest {

    @Mock private ClothesRepository clothesRepository;
    @Mock private UserRepository userRepository;
    @Mock private AiServerClient aiServerClient;
    @Mock private ImageStorage imageStorage;
    @Mock private ClothesEmbedder clothesEmbedder;
    @Mock private WearRecordRepository wearRecordRepository;
    @Mock private EventRecorder eventRecorder;

    private ClothesService service;
    private final UUID userId = UUID.randomUUID();
    private final UUID clothesId = UUID.randomUUID();
    private Clothes clothes;

    @BeforeEach
    void setUp() {
        service = new ClothesService(clothesRepository, userRepository, new ClothesClassifier(aiServerClient),
                imageStorage, clothesEmbedder, com.fashionapp.domain.combo.ComboTestSupport.defaultService(),
                wearRecordRepository, eventRecorder, ClothesAvailabilityTest.defaultAvailability());
        User user = User.builder().ageConfirmedAt(LocalDateTime.now()).id(userId).nickname("테스터")
                .provider(User.AuthProvider.google).providerId("google-1").build();
        clothes = Clothes.builder().id(clothesId).user(user).imageUrl("clothes/old.jpg")
                .category("TOP").color("흰색").name("흰 셔츠").build();
    }

    private MockMultipartFile png() {
        return new MockMultipartFile("image", "cleaned.png", "image/png", new byte[]{(byte) 0x89, 'P', 'N', 'G'});
    }

    @Test
    @DisplayName("사진만 바꾸고 이름·종류·색·착용 횟수는 그대로이며 다시 분류하지 않는다")
    void replacesPhotoOnly() {
        given(clothesRepository.findByIdAndUser_Id(clothesId, userId)).willReturn(Optional.of(clothes));
        given(imageStorage.store(any(), any(), any())).willReturn("clothes/new.png");
        given(clothesRepository.save(clothes)).willReturn(clothes);
        given(imageStorage.resolveUrl("clothes/new.png")).willReturn("https://img/new.png");
        given(wearRecordRepository.findStatsByUserId(userId))
                .willReturn(List.of(new WearStat(clothesId, 3, LocalDate.of(2026, 12, 1))));

        ClothesResponse response = service.replaceImage(userId, clothesId, png());

        assertThat(clothes.getImageUrl()).isEqualTo("clothes/new.png");
        assertThat(response.getImageUrl()).isEqualTo("https://img/new.png");
        assertThat(response.getName()).isEqualTo("흰 셔츠");
        assertThat(response.getCategory()).isEqualTo(ClothesCategory.TOP);
        assertThat(response.getColor()).isEqualTo("흰색");
        assertThat(response.getWearCount()).isEqualTo(3);
        verifyNoInteractions(aiServerClient);
        verify(imageStorage, never()).delete(any());
    }

    @Test
    @DisplayName("다른 사용자의 옷이면 404이고 사진을 저장하지 않는다")
    void otherUsersPieceIsNotFound() {
        given(clothesRepository.findByIdAndUser_Id(clothesId, userId)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.replaceImage(userId, clothesId, png()))
                .isInstanceOf(CustomException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.CLOTHES_NOT_FOUND);
        verify(imageStorage, never()).store(any(), any(), any());
    }

    @Test
    @DisplayName("PNG·JPEG가 아니면 400이다 (WEBP·텍스트 거부)")
    void rejectsNonPngJpeg() {
        given(clothesRepository.findByIdAndUser_Id(clothesId, userId)).willReturn(Optional.of(clothes));

        for (String type : List.of("text/plain", "image/webp")) {
            MockMultipartFile file = new MockMultipartFile("image", "x", type, new byte[]{1, 2});
            assertThatThrownBy(() -> service.replaceImage(userId, clothesId, file))
                    .isInstanceOf(CustomException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_IMAGE_FORMAT);
        }
        verify(imageStorage, never()).store(any(), any(), any());
        assertThat(clothes.getImageUrl()).isEqualTo("clothes/old.jpg");
    }
}
