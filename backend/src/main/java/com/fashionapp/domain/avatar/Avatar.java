package com.fashionapp.domain.avatar;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * FR-46: one avatar candidate image and the options it was made from. The user's avatar is the row with
 * {@code selected = true} (at most one per user). Height and weight live here, apart from the profile, and are
 * cleared when the user removes the avatar. Codes are plain strings (no DB check constraint, like clothes.category);
 * user_id has no FK (like purchase_checks): AccountDeletionService deletes the rows explicitly.
 */
@Entity
@Table(name = "avatars", indexes = {
        @Index(name = "idx_avatars_user_selected", columnList = "user_id, selected")
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Avatar {

    @Id
    private UUID id;

    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "image_key")
    private String imageKey;

    @Column(length = 10)
    private String gender;

    @Column(name = "age_group", length = 10)
    private String ageGroup;

    @Column(name = "height_cm")
    private Integer heightCm;

    @Column(name = "weight_kg")
    private Integer weightKg;

    @Column(length = 10)
    private String shoulder;

    @Column(length = 10)
    private String belly;

    @Column(length = 20)
    private String hair;

    @Column(name = "face_mood", length = 10)
    private String faceMood;

    @Column(name = "skin_tone", length = 10)
    private String skinTone;

    @Column(length = 10)
    private String build;

    private Boolean selected;

    @Column(name = "created_at")
    private Instant createdAt;

    Avatar(UUID id, UUID userId, String imageKey, AvatarSpec spec, Instant createdAt) {
        this.id = id;
        this.userId = userId;
        this.imageKey = imageKey;
        this.gender = spec.gender();
        this.ageGroup = spec.ageGroup();
        this.heightCm = spec.heightCm();
        this.weightKg = spec.weightKg();
        this.shoulder = spec.shoulder();
        this.belly = spec.belly();
        this.hair = spec.hair();
        this.faceMood = spec.faceMood();
        this.skinTone = spec.skinTone();
        this.build = spec.build().name();
        this.selected = false;
        this.createdAt = createdAt;
    }

    public boolean isSelected() {
        return Boolean.TRUE.equals(selected);
    }

    /** A candidate whose height and weight were cleared (avatar removed) can no longer be chosen. */
    public boolean hasBody() {
        return heightCm != null && weightKg != null;
    }

    public AvatarBuild buildValue() {
        return build == null ? null : AvatarBuild.valueOf(build);
    }

    void select() {
        this.selected = true;
    }
}
