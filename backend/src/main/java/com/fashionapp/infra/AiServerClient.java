package com.fashionapp.infra;

import com.fashionapp.global.config.RestClientConfig;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

@Slf4j
@Component
public class AiServerClient {

    public static final String VTON_MODE_SINGLE = "single";
    public static final String VTON_MODE_OUTFIT = "outfit";
    // FR-47: who is in the person image
    public static final String VTON_PERSON_PHOTO = "photo";
    public static final String VTON_PERSON_AVATAR = "avatar";

    private final RestClient restClient;
    // 가상 피팅 전용 — read 타임아웃이 일반 호출보다 김 (RestClientConfig 참고)
    private final RestClient vtonRestClient;
    private final Executor aiServerExecutor;
    private final String aiServerUrl;

    public AiServerClient(@Qualifier(RestClientConfig.AI_REST_CLIENT) RestClient restClient,
                          @Qualifier(RestClientConfig.AI_VTON_REST_CLIENT) RestClient vtonRestClient,
                          Executor aiServerExecutor,
                          @Value("${app.ai-server-url}") String aiServerUrl) {
        this.restClient = restClient;
        this.vtonRestClient = vtonRestClient;
        this.aiServerExecutor = aiServerExecutor;
        this.aiServerUrl = aiServerUrl;
    }

    /**
     * 연결·응답 타임아웃이면 AI_SERVER_TIMEOUT(504), 그 밖의 통신 실패·AI 서버 오류 응답은 AI_SERVER_ERROR(503).
     * 타임아웃은 SocketTimeoutException이 감싸져서 온다 — 연결 단계면 ResourceAccessException,
     * 응답(헤더·본문)을 읽는 도중이면 "Error while extracting response" RestClientException 안에 들어 있어 원인 체인 전체를 본다.
     */
    static CustomException toAiException(String operation, Exception e) {
        if (isTimeout(e)) {
            log.warn("AI server {} timed out: {}", operation, e.getMessage());
            return new CustomException(ErrorCode.AI_SERVER_TIMEOUT);
        }
        log.error("AI server {} failed: {}", operation, e.getMessage());
        return new CustomException(ErrorCode.AI_SERVER_ERROR);
    }

    private static boolean isTimeout(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SocketTimeoutException) return true;
        }
        return false;
    }

    public CompletableFuture<AiSituationRecommendResponse> recommendOutfitsBySituation(AiSituationRecommendRequest request) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return restClient.post()
                        .uri(aiServerUrl + "/ai/outfits/recommend/situation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(request)
                        .retrieve()
                        .body(AiSituationRecommendResponse.class);
            } catch (RestClientException e) {
                throw toAiException("situation recommend", e);
            }
        }, aiServerExecutor);
    }

    public CompletableFuture<AiClosetRecommendResponse> recommendOutfitsByCloset(AiClosetRecommendRequest request) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return restClient.post()
                        .uri(aiServerUrl + "/ai/outfits/recommend/closet")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(request)
                        .retrieve()
                        .body(AiClosetRecommendResponse.class);
            } catch (RestClientException e) {
                throw toAiException("closet recommend", e);
            }
        }, aiServerExecutor);
    }

    public CompletableFuture<AiVtonResponse> virtualTryOn(MultipartFile personImage, MultipartFile garmentImage, String garmentDesc) {
        return virtualTryOn(personImage, garmentImage, garmentDesc, VTON_MODE_SINGLE);
    }

    /**
     * FR-45: mode "outfit" tells the AI server the garment image is an outfit board with several pieces.
     * FR-47: the person image is the user's own photo (personKind=photo).
     */
    public CompletableFuture<AiVtonResponse> virtualTryOn(MultipartFile personImage, MultipartFile garmentImage,
                                                          String garmentDesc, String mode) {
        return virtualTryOn(personImage, garmentImage, garmentDesc, mode, "");
    }

    /**
     * FR-50: [styleOptions] is the comma-joined option names (e.g. "TOP_TUCKED_IN,SLEEVES_ROLLED"); the AI server
     * turns them into its fixed instructions. Blank sends no field.
     */
    public CompletableFuture<AiVtonResponse> virtualTryOn(MultipartFile personImage, MultipartFile garmentImage,
                                                          String garmentDesc, String mode, String styleOptions) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                MultipartBodyBuilder builder = new MultipartBodyBuilder();
                addImagePart(builder, "person_image", personImage);
                return postVton(builder, garmentImage, garmentDesc, mode, VTON_PERSON_PHOTO, styleOptions);
            } catch (IOException | RestClientException e) {
                throw toAiException("VTON", e);
            }
        }, aiServerExecutor);
    }

    /** FR-47: outfit fitting on the user's stored avatar image (personKind=avatar, mode=outfit). */
    public CompletableFuture<AiVtonResponse> virtualTryOnAvatar(byte[] avatarImage, String avatarContentType,
                                                                MultipartFile garmentImage, String garmentDesc) {
        return virtualTryOnAvatar(avatarImage, avatarContentType, garmentImage, garmentDesc, "");
    }

    /** FR-50: as above with the comma-joined option names (blank sends no field). */
    public CompletableFuture<AiVtonResponse> virtualTryOnAvatar(byte[] avatarImage, String avatarContentType,
                                                                MultipartFile garmentImage, String garmentDesc,
                                                                String styleOptions) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                MultipartBodyBuilder builder = new MultipartBodyBuilder();
                addBytesPart(builder, "person_image", avatarImage, "avatar.png", avatarContentType);
                return postVton(builder, garmentImage, garmentDesc, VTON_MODE_OUTFIT, VTON_PERSON_AVATAR,
                        styleOptions);
            } catch (IOException | RestClientException e) {
                throw toAiException("VTON", e);
            }
        }, aiServerExecutor);
    }

    private AiVtonResponse postVton(MultipartBodyBuilder builder, MultipartFile garmentImage, String garmentDesc,
                                    String mode, String personKind, String styleOptions) throws IOException {
        addImagePart(builder, "garment_image", garmentImage);
        builder.part("garment_desc", garmentDesc != null ? garmentDesc : "");
        builder.part("mode", mode != null ? mode : VTON_MODE_SINGLE);
        builder.part("personKind", personKind);
        if (styleOptions != null && !styleOptions.isBlank()) {
            builder.part("styleOptions", styleOptions);
        }
        return vtonRestClient.post()
                .uri(aiServerUrl + "/ai/vton")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(builder.build())
                .retrieve()
                .body(AiVtonResponse.class);
    }

    private static void addBytesPart(MultipartBodyBuilder builder, String name, byte[] bytes, String filename,
                                     String contentType) {
        ByteArrayResource resource = new ByteArrayResource(bytes) {
            @Override
            public String getFilename() { return filename; }
        };
        builder.part(name, resource)
                .filename(filename)
                .contentType(MediaType.parseMediaType(contentType));
    }

    /** FR-46: avatar candidates (Gemini, several images in parallel) — uses the long fitting timeout. */
    public AiAvatarResponse createAvatars(AiAvatarRequest request) {
        try {
            return vtonRestClient.post()
                    .uri(aiServerUrl + "/ai/avatar")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(AiAvatarResponse.class);
        } catch (RestClientException e) {
            throw toAiException("avatar", e);
        }
    }

    private void addImagePart(MultipartBodyBuilder builder, String name, MultipartFile file) throws IOException {
        String filename = file.getOriginalFilename() != null ? file.getOriginalFilename() : "image.jpg";
        String contentType = file.getContentType() != null ? file.getContentType() : "image/jpeg";

        ByteArrayResource resource = new ByteArrayResource(file.getBytes()) {
            @Override
            public String getFilename() { return filename; }
        };

        builder.part(name, resource)
                .filename(filename)
                .contentType(MediaType.parseMediaType(contentType));
    }

    public AiClothesClassifyResponse classifyClothes(MultipartFile file) {
        try {
            MultipartBodyBuilder builder = new MultipartBodyBuilder();
            addImagePart(builder, "image", file);
            return postClassify(builder);
        } catch (IOException | RestClientException e) {
            throw toAiException("clothes classify", e);
        }
    }

    /** Classify an image the server already stores (reclassification). */
    public AiClothesClassifyResponse classifyClothes(byte[] bytes, String filename, String contentType) {
        try {
            ByteArrayResource resource = new ByteArrayResource(bytes) {
                @Override
                public String getFilename() { return filename; }
            };
            MultipartBodyBuilder builder = new MultipartBodyBuilder();
            builder.part("image", resource)
                    .filename(filename)
                    .contentType(MediaType.parseMediaType(contentType));
            return postClassify(builder);
        } catch (RestClientException e) {
            throw toAiException("clothes classify", e);
        }
    }

    private AiClothesClassifyResponse postClassify(MultipartBodyBuilder builder) {
        return restClient.post()
                .uri(aiServerUrl + "/ai/clothes/classify")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(builder.build())
                .retrieve()
                .body(AiClothesClassifyResponse.class);
    }

    /** FR-07: text embedding (text-embedding-3-small on the AI server). */
    public AiEmbedResponse embed(String text) {
        try {
            return restClient.post()
                    .uri(aiServerUrl + "/ai/embed")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("text", text))
                    .retrieve()
                    .body(AiEmbedResponse.class);
        } catch (RestClientException e) {
            throw toAiException("embed", e);
        }
    }

    /** FR-08: batch text embedding (at most 100 texts, AI server limit). */
    public AiEmbedBatchResponse embedBatch(List<String> texts) {
        try {
            return restClient.post()
                    .uri(aiServerUrl + "/ai/embed")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("texts", texts))
                    .retrieve()
                    .body(AiEmbedBatchResponse.class);
        } catch (RestClientException e) {
            throw toAiException("embed batch", e);
        }
    }

    /**
     * FR-51: lets the AI server pick wearing options for a sentence. Failures are logged by type only (never the
     * message: an error body may echo the sentence) and surface as AI_SERVER_TIMEOUT / AI_SERVER_ERROR.
     */
    public AiStyleIntentResponse selectStyleIntent(AiStyleIntentRequest request) {
        try {
            return restClient.post()
                    .uri(aiServerUrl + "/ai/style-intent")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(AiStyleIntentResponse.class);
        } catch (RestClientException e) {
            boolean timeout = isTimeout(e);
            log.warn("AI server style intent failed: {}{}", e.getClass().getSimpleName(), timeout ? " (timeout)" : "");
            throw new CustomException(timeout ? ErrorCode.AI_SERVER_TIMEOUT : ErrorCode.AI_SERVER_ERROR);
        }
    }

    /** FR-11: representative combos and reason sentences for a rule-decided purchase check. */
    public AiPurchaseExplainResponse explainPurchase(AiPurchaseExplainRequest request) {
        try {
            return restClient.post()
                    .uri(aiServerUrl + "/ai/purchase-check/explain")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(AiPurchaseExplainResponse.class);
        } catch (RestClientException e) {
            throw toAiException("purchase explain", e);
        }
    }

    public AiDiagnosisResponse diagnoseOutfit(MultipartFile file) {
        try {
            String filename = file.getOriginalFilename() != null ? file.getOriginalFilename() : "image.jpg";
            String contentType = file.getContentType() != null ? file.getContentType() : "image/jpeg";

            ByteArrayResource resource = new ByteArrayResource(file.getBytes()) {
                @Override
                public String getFilename() { return filename; }
            };

            MultipartBodyBuilder builder = new MultipartBodyBuilder();
            builder.part("image", resource)
                    .filename(filename)
                    .contentType(MediaType.parseMediaType(contentType));

            return restClient.post()
                    .uri(aiServerUrl + "/ai/diagnosis")
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(builder.build())
                    .retrieve()
                    .body(AiDiagnosisResponse.class);

        } catch (IOException | RestClientException e) {
            throw toAiException("diagnosis", e);
        }
    }
}
