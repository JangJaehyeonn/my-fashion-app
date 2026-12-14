package com.fashionapp.domain.vton;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/**
 * FR-37: reuses a fitting result when the same user sends the same person and garment photos (SHA-256 of the
 * uploaded, already compressed bytes) to the same engine and model. Redis
 * {@code vton:result:{userId}:{sha256(person)}:{sha256(garment)}:{sha256(engine/model)}} → stored image key,
 * deleted after {@code wearon.vton.reuse-ttl} (7 days). FR-45 outfit fittings append the sorted clothes ids
 * ({@code ...:outfit:{id,id,...}}) so a different set of pieces on the same board image is not reused; single fittings
 * keep the original key. FR-47: own-photo outfit fittings use VTON_PHOTO_MODEL in the engine tag; avatar fittings use
 * {@code vton:avatar-result:{userId}:{avatarId}:{sha256(pieces)}:{sha256(engine/model)}}.
 * The user id is part of the key so results never cross users.
 * Only hashes are kept; the original person photo is still not stored.
 *
 * <p>A Redis failure behaves like a cache miss (lookup) or is ignored (store): reuse only saves cost.
 */
@Slf4j
@Component
public class VtonResultCache {

    static final String DEFAULT_PHOTO_MODEL = "gemini-3-pro-image";

    private final RedisTemplate<String, String> redisTemplate;
    private final Duration ttl;
    private final String engineTag;
    // FR-47: own-photo outfit fittings run on VTON_PHOTO_MODEL on the AI server
    private final String photoOutfitEngineTag;

    public VtonResultCache(RedisTemplate<String, String> redisTemplate, Duration ttl, String engine,
                           String geminiModel) {
        this(redisTemplate, ttl, engine, geminiModel, DEFAULT_PHOTO_MODEL);
    }

    @Autowired
    public VtonResultCache(RedisTemplate<String, String> redisTemplate,
                           @Value("${wearon.vton.reuse-ttl:P7D}") Duration ttl,
                           @Value("${wearon.vton.engine:idm}") String engine,
                           @Value("${wearon.vton.gemini-model:gemini-2.5-flash-image}") String geminiModel,
                           @Value("${wearon.vton.photo-model:gemini-3-pro-image}") String photoModel) {
        this.redisTemplate = redisTemplate;
        this.ttl = ttl;
        this.engineTag = engineTag(engine, geminiModel);
        this.photoOutfitEngineTag = engineTag(engine, photoModel);
    }

    /**
     * FR-47: earlier avatar fitting of the same avatar and the same pieces (sorted ids with their image keys) on the
     * same engine and model. The outfit board bytes are not part of the key: the app draws them from the pieces.
     */
    public Optional<String> findAvatar(UUID userId, UUID avatarId, String piecesKey) {
        try {
            return Optional.ofNullable(redisTemplate.opsForValue().get(avatarKey(userId, avatarId, piecesKey)));
        } catch (RuntimeException e) {
            log.warn("vton result cache unavailable: {}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    public void putAvatar(UUID userId, UUID avatarId, String piecesKey, String imageKey) {
        try {
            redisTemplate.opsForValue().set(avatarKey(userId, avatarId, piecesKey), imageKey, ttl);
        } catch (RuntimeException e) {
            log.warn("vton result cache unavailable: {}", e.getClass().getSimpleName());
        }
    }

    String avatarKey(UUID userId, UUID avatarId, String piecesKey) {
        return "vton:avatar-result:" + userId + ":" + avatarId + ":"
                + sha256(piecesKey.getBytes(StandardCharsets.UTF_8)) + ":"
                + sha256(engineTag.getBytes(StandardCharsets.UTF_8));
    }

    /** Stored image key of an earlier result for exactly these photos, engine and model. */
    public Optional<String> find(UUID userId, byte[] person, byte[] garment) {
        return find(userId, person, garment, null);
    }

    /** @param outfitIds sorted clothes ids of an outfit fitting (FR-45), null for a single fitting */
    public Optional<String> find(UUID userId, byte[] person, byte[] garment, String outfitIds) {
        try {
            return Optional.ofNullable(redisTemplate.opsForValue().get(key(userId, person, garment, outfitIds)));
        } catch (RuntimeException e) {
            log.warn("vton result cache unavailable: {}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    public void put(UUID userId, byte[] person, byte[] garment, String imageKey) {
        put(userId, person, garment, null, imageKey);
    }

    public void put(UUID userId, byte[] person, byte[] garment, String outfitIds, String imageKey) {
        try {
            redisTemplate.opsForValue().set(key(userId, person, garment, outfitIds), imageKey, ttl);
        } catch (RuntimeException e) {
            log.warn("vton result cache unavailable: {}", e.getClass().getSimpleName());
        }
    }

    String key(UUID userId, byte[] person, byte[] garment) {
        return key(userId, person, garment, null);
    }

    String key(UUID userId, byte[] person, byte[] garment, String outfitIds) {
        String tag = outfitIds == null ? engineTag : photoOutfitEngineTag;
        String base = "vton:result:" + userId + ":" + sha256(person) + ":" + sha256(garment) + ":"
                + sha256(tag.getBytes(StandardCharsets.UTF_8));
        return outfitIds == null ? base : base + ":outfit:" + outfitIds;
    }

    /** Engine plus the model that engine runs. IDM-VTON has a single fixed Space, so only the engine name. */
    static String engineTag(String engine, String geminiModel) {
        String normalized = engine == null || engine.isBlank() ? "idm" : engine.trim().toLowerCase();
        if ("gemini".equals(normalized)) {
            String model = geminiModel == null || geminiModel.isBlank() ? "gemini-2.5-flash-image" : geminiModel.trim();
            return normalized + "/" + model;
        }
        return normalized;
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
