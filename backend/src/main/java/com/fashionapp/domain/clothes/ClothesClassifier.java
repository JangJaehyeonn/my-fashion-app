package com.fashionapp.domain.clothes;

import com.fashionapp.infra.AiClothesClassifyResponse;
import com.fashionapp.infra.AiServerClient;
import com.fashionapp.infra.TransparentImages;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Wraps AI clothes classification. Connection failure, timeout, 5xx and malformed responses all become an empty result
 * so callers can decide the fallback (register: save as unclassified, reclassify: 503).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ClothesClassifier {

    private final AiServerClient aiServerClient;

    public Optional<ClothesClassification> classify(MultipartFile image) {
        Optional<byte[]> flattened = flattenedCopy(image);
        if (flattened.isPresent()) {
            return safely(() -> aiServerClient.classifyClothes(
                    flattened.get(), java.util.Objects.requireNonNullElse(image.getOriginalFilename(), "image.png"),
                    TransparentImages.PNG));
        }
        return safely(() -> aiServerClient.classifyClothes(image));
    }

    public Optional<ClothesClassification> classify(byte[] bytes, String filename, String contentType) {
        // FR-44: a transparent PNG goes to the AI with its transparent parts filled light gray
        byte[] sent = TransparentImages.flattenIfTransparent(bytes, contentType).orElse(bytes);
        return safely(() -> aiServerClient.classifyClothes(sent, filename, contentType));
    }

    /** FR-44: flattened copy of a transparent PNG upload; empty for anything else (the upload is sent as is). */
    private static Optional<byte[]> flattenedCopy(MultipartFile image) {
        if (image == null || !TransparentImages.PNG.equals(image.getContentType())) {
            return Optional.empty();
        }
        try {
            return TransparentImages.flattenIfTransparent(image.getBytes(), TransparentImages.PNG);
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private Optional<ClothesClassification> safely(Supplier<AiClothesClassifyResponse> call) {
        try {
            Optional<ClothesClassification> result = ClothesClassification.from(call.get());
            if (result.isEmpty()) {
                log.warn("AI clothes classify returned a malformed response");
            }
            return result;
        } catch (RuntimeException e) {
            // AiServerClient already logs the cause (timeout / server error)
            log.warn("AI clothes classify unavailable: {}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
