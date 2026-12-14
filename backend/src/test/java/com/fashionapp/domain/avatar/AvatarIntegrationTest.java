package com.fashionapp.domain.avatar;

import com.fashionapp.domain.user.User;
import com.fashionapp.domain.user.UserRepository;
import com.fashionapp.global.jwt.JwtTokenProvider;
import com.fashionapp.infra.AiAvatarResponse;
import com.fashionapp.support.IntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** FR-46: candidates → choose → read → remove through the real filter chain, DB and Redis (AI and storage mocked). */
class AvatarIntegrationTest extends IntegrationTest {

    private static final String PNG = Base64.getEncoder().encodeToString(new byte[]{(byte) 0x89, 'P', 'N', 'G'});
    private static final String BODY = "{\"gender\":\"MALE\",\"ageGroup\":\"20S\",\"heightCm\":183,\"weightKg\":80,"
            + "\"shoulder\":\"BROAD\"}";

    @Autowired MockMvc mockMvc;
    @Autowired UserRepository userRepository;
    @Autowired AvatarRepository avatarRepository;
    @Autowired JwtTokenProvider jwtTokenProvider;
    @Autowired RedisTemplate<String, String> redisTemplate;
    @Autowired ObjectMapper objectMapper;

    private User user;
    private User other;

    @BeforeEach
    void setUp() {
        user = saveUser("아바타");
        other = saveUser("남의아바타");
        given(aiServerClient.createAvatars(any())).willReturn(new AiAvatarResponse(List.of(PNG, PNG, PNG)));
        given(imageStorage.storeBytes(any(), anyString(), anyString(), any()))
                .willAnswer(inv -> "avatar/" + inv.getArgument(3) + "/" + UUID.randomUUID() + ".png");
        given(imageStorage.resolveUrl(anyString())).willAnswer(inv -> "https://img/" + inv.getArgument(0));
    }

    @AfterEach
    void tearDown() {
        for (User u : List.of(user, other)) {
            avatarRepository.deleteAllByUserId(u.getId());
            redisTemplate.delete(redisTemplate.keys("avatar:weekly:" + u.getId() + ":*"));
            userRepository.deleteById(u.getId());
        }
    }

    private User saveUser(String nickname) {
        return userRepository.save(User.builder().ageConfirmedAt(LocalDateTime.now()).nickname(nickname)
                .provider(User.AuthProvider.google).providerId("avatar-" + UUID.randomUUID()).build());
    }

    private String token(User u) {
        return "Bearer " + jwtTokenProvider.createAccessToken(u.getId());
    }

    private ResultActions candidates(User u, String body) throws Exception {
        return mockMvc.perform(post("/api/avatar/candidates").header("Authorization", token(u))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode data(ResultActions actions) throws Exception {
        return objectMapper.readTree(actions.andReturn().getResponse().getContentAsString()).get("data");
    }

    @Test
    @DisplayName("후보 3개·체형·남은 횟수를 돌려주고, 고르면 GET이 그 아바타, DELETE 뒤에는 404")
    void fullFlow() throws Exception {
        mockMvc.perform(get("/api/avatar").header("Authorization", token(user)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("AVATAR_NOT_FOUND"));

        JsonNode made = data(candidates(user, BODY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.candidates.length()").value(3))
                .andExpect(jsonPath("$.data.build").value("AVERAGE"))
                .andExpect(jsonPath("$.data.bodyDescription").value("어깨 넓은 탄탄한 보통 체형"))
                .andExpect(jsonPath("$.data.remainingThisWeek").value(2)));
        String chosen = made.get("candidates").get(1).get("id").asText();

        mockMvc.perform(post("/api/avatar").header("Authorization", token(user))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"candidateId\":\"" + chosen + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/avatar").header("Authorization", token(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(chosen))
                .andExpect(jsonPath("$.data.imageUrl").exists())
                .andExpect(jsonPath("$.data.heightCm").value(183))
                .andExpect(jsonPath("$.data.weightKg").value(80))
                .andExpect(jsonPath("$.data.hair").value("SHORT"))
                .andExpect(jsonPath("$.data.build").value("AVERAGE"))
                .andExpect(jsonPath("$.data.bodyDescription").value("어깨 넓은 탄탄한 보통 체형"));

        mockMvc.perform(delete("/api/avatar").header("Authorization", token(user))).andExpect(status().isOk());
        mockMvc.perform(get("/api/avatar").header("Authorization", token(user)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("AVATAR_NOT_FOUND"));
        assertThat(avatarRepository.findAll().stream().filter(a -> a.getUserId().equals(user.getId())))
                .allSatisfy(a -> {
                    assertThat(a.getHeightCm()).isNull();
                    assertThat(a.getWeightKg()).isNull();
                });
    }

    @Test
    @DisplayName("다른 후보를 고르면 이전 아바타는 선택 해제되고 행은 남는다")
    void reselectKeepsOldRow() throws Exception {
        JsonNode made = data(candidates(user, BODY));
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/avatar").header("Authorization", token(user))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"candidateId\":\"" + made.get("candidates").get(i).get("id").asText() + "\"}"));
        }
        List<Avatar> rows = avatarRepository.findAll().stream()
                .filter(a -> a.getUserId().equals(user.getId())).toList();
        assertThat(rows).hasSize(3);
        assertThat(rows.stream().filter(Avatar::isSelected)).hasSize(1)
                .allSatisfy(a -> assertThat(a.getId().toString()).isEqualTo(made.get("candidates").get(1).get("id").asText()));
    }

    @Test
    @DisplayName("남의 후보를 고르면 404")
    void othersCandidate() throws Exception {
        String theirs = data(candidates(other, BODY)).get("candidates").get(0).get("id").asText();
        mockMvc.perform(post("/api/avatar").header("Authorization", token(user))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"candidateId\":\"" + theirs + "\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("키 250, 목록에 없는 hair, 숫자가 아닌 키, 성별 없음은 400 AVATAR_INVALID이고 AI를 부르지 않는다")
    void invalidRequests() throws Exception {
        for (String body : List.of(
                BODY.replace("183", "250"),
                BODY.replace("\"shoulder\":\"BROAD\"", "\"hair\":\"MOHAWK\""),
                BODY.replace("183", "\"abc\""),
                BODY.replace("\"gender\":\"MALE\",", ""))) {
            candidates(user, body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("AVATAR_INVALID"));
        }
        verify(aiServerClient, never()).createAvatars(any());
    }

    @Test
    @DisplayName("한 주에 3번 만든 뒤 네 번째는 AI 호출 없이 429 AVATAR_WEEKLY_LIMIT")
    void weeklyLimit() throws Exception {
        for (int i = 0; i < 3; i++) {
            candidates(user, BODY).andExpect(status().isOk());
        }
        candidates(user, BODY).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AVATAR_WEEKLY_LIMIT"));
        verify(aiServerClient, org.mockito.Mockito.times(3)).createAvatars(any());
    }
}
