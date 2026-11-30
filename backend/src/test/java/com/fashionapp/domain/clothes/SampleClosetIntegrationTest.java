package com.fashionapp.domain.clothes;

import com.fashionapp.domain.event.EventLog;
import com.fashionapp.domain.event.EventLogRepository;
import com.fashionapp.domain.user.User;
import com.fashionapp.domain.user.UserRepository;
import com.fashionapp.domain.wear.WearRecordRepository;
import com.fashionapp.domain.wear.WearStat;
import com.fashionapp.global.jwt.JwtTokenProvider;
import com.fashionapp.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** FR-32 over the real DB and security: create once, isSample in the clothes list, remove samples and their wears only. */
class SampleClosetIntegrationTest extends IntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired JwtTokenProvider jwtTokenProvider;
    @Autowired UserRepository userRepository;
    @Autowired ClothesRepository clothesRepository;
    @Autowired WearRecordRepository wearRecordRepository;
    @Autowired EventLogRepository eventLogRepository;

    private User user;
    private String token;
    private final AtomicInteger stored = new AtomicInteger();

    @BeforeEach
    void setUp() {
        user = userRepository.save(User.builder().ageConfirmedAt(java.time.LocalDateTime.now())
                .nickname("샘플옷장").provider(User.AuthProvider.google)
                .providerId("sample-" + UUID.randomUUID()).build());
        token = jwtTokenProvider.createAccessToken(user.getId());
        given(imageStorage.storeBytes(any(), anyString(), anyString(), any())).willAnswer(inv -> {
            stored.incrementAndGet();
            return "clothes/" + user.getId() + "/" + UUID.randomUUID() + ".png";
        });
        given(imageStorage.resolveUrl(anyString())).willAnswer(inv -> "/api/images/" + inv.getArgument(0));
    }

    @AfterEach
    void tearDown() {
        eventLogRepository.deleteAllByUserId(user.getId());
        wearRecordRepository.deleteAllByUserId(user.getId());
        clothesRepository.deleteAllByUserId(user.getId());
        userRepository.deleteById(user.getId());
    }

    private ResultActions call(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
            throws Exception {
        return mockMvc.perform(request.header("Authorization", "Bearer " + token));
    }

    private UUID realPiece() {
        return clothesRepository.save(Clothes.builder().user(user).imageUrl("clothes/" + UUID.randomUUID() + ".jpg")
                .category("TOP").color("레드").name("레드 맨투맨").build()).getId();
    }

    private void wear(UUID id) throws Exception {
        call(post("/api/wears").contentType(MediaType.APPLICATION_JSON)
                .content("{\"clothesIds\":[\"" + id + "\"]}")).andExpect(status().isOk());
    }

    private List<String> eventTypes() {
        return eventLogRepository.findByUserIdOrderByCreatedAtAsc(user.getId()).stream()
                .map(EventLog::getType).toList();
    }

    @Test
    @DisplayName("빈 옷장에서 샘플을 만들면 8벌(상의3·하의2·아우터1·신발2)이 isSample=true로 보이고 코디 수가 0보다 크다")
    void createsEightSamplesWithCombos() throws Exception {
        call(post("/api/clothes/sample")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.created").value(true))
                .andExpect(jsonPath("$.data.sampleCount").value(8));

        String body = call(get("/api/clothes")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(8))
                .andReturn().getResponse().getContentAsString();
        List<Boolean> flags = JsonPath.read(body, "$.data[*].isSample");
        assertThat(flags).hasSize(8).containsOnly(true);
        List<String> categories = JsonPath.read(body, "$.data[*].category");
        assertThat(categories).filteredOn("TOP"::equals).hasSize(3);
        assertThat(categories).filteredOn("BOTTOM"::equals).hasSize(2);
        assertThat(categories).filteredOn("OUTER"::equals).hasSize(1);
        assertThat(categories).filteredOn("SHOES"::equals).hasSize(2);

        String summary = call(get("/api/clothes/summary")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat((Integer) JsonPath.read(summary, "$.data.comboCount")).isGreaterThan(0);
        assertThat(eventTypes()).containsExactly("SAMPLE_CLOSET_ADDED");
    }

    @Test
    @DisplayName("두 번 눌러도 샘플은 8벌이고 두 번째는 아무것도 만들지 않는다")
    void secondCreateChangesNothing() throws Exception {
        call(post("/api/clothes/sample")).andExpect(status().isOk());
        call(post("/api/clothes/sample")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.created").value(false))
                .andExpect(jsonPath("$.data.sampleCount").value(8));

        assertThat(clothesRepository.findByUser_IdAndSampleTrue(user.getId())).hasSize(8);
        assertThat(stored.get()).isEqualTo(8);
        assertThat(eventTypes()).containsExactly("SAMPLE_CLOSET_ADDED");
    }

    @Test
    @DisplayName("샘플 지우기는 샘플 옷과 그 착용 기록만 지우고 직접 등록한 옷과 그 기록은 남긴다")
    void deleteRemovesOnlySamplesAndTheirWears() throws Exception {
        UUID real = realPiece();
        call(post("/api/clothes/sample")).andExpect(status().isOk());
        UUID sample = clothesRepository.findByUser_IdAndSampleTrue(user.getId()).get(0).getId();
        wear(real);
        wear(sample);

        call(delete("/api/clothes/sample")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.removed").value(8))
                .andExpect(jsonPath("$.data.sampleCount").value(0));

        assertThat(clothesRepository.findByUser_IdOrderByCreatedAtDesc(user.getId()))
                .extracting(Clothes::getId).containsExactly(real);
        assertThat(wearRecordRepository.findStatsByUserId(user.getId()))
                .extracting(WearStat::clothesId).containsExactly(real);
        call(get("/api/clothes")).andExpect(jsonPath("$.data[0].isSample").value(false));
        assertThat(eventTypes()).contains("SAMPLE_CLOSET_ADDED", "SAMPLE_CLOSET_REMOVED");
    }

    @Test
    @DisplayName("샘플이 없을 때 지우기는 0벌이고 직접 등록한 옷은 그대로다")
    void deleteWithoutSamplesRemovesNothing() throws Exception {
        realPiece();
        call(delete("/api/clothes/sample")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.removed").value(0));
        assertThat(clothesRepository.findByUser_IdOrderByCreatedAtDesc(user.getId())).hasSize(1);
        assertThat(eventTypes()).doesNotContain("SAMPLE_CLOSET_REMOVED");
    }

    @Test
    @DisplayName("로그인하지 않으면 샘플 옷장을 만들 수 없다")
    void requiresLogin() throws Exception {
        mockMvc.perform(post("/api/clothes/sample")).andExpect(status().isUnauthorized());
    }
}
