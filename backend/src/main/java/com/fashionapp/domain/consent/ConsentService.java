package com.fashionapp.domain.consent;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Consent history (FR-04). The users.age_confirmed_at / users.vton_consent_at columns stay the source of truth for
 * existing checks (AgeGateInterceptor, VtonService); this service only keeps the history next to them.
 */
@Service
@RequiredArgsConstructor
public class ConsentService {

    private final ConsentRecordRepository consentRecordRepository;
    private final Clock clock;

    /**
     * Records an agreement unless one is already active (idempotent: repeated grants keep a single active row).
     *
     * @param agreedAt when the user agreed; null means now
     */
    @Transactional
    public void ensureAgreed(UUID userId, ConsentType type, LocalDateTime agreedAt) {
        if (!consentRecordRepository.findByUserIdAndConsentTypeAndRevokedAtIsNull(userId, type).isEmpty()) {
            return;
        }
        LocalDateTime at = agreedAt != null ? agreedAt : LocalDateTime.now(clock);
        consentRecordRepository.save(ConsentRecord.agreed(userId, type, type.currentVersion(), at));
    }

    /**
     * Like {@link #ensureAgreed}, but an active row for an older version of the notice is revoked and a new row with
     * the current version is added (FR-37: the virtual fitting transfer notice changed from Hugging Face to Google).
     */
    @Transactional
    public void ensureAgreedToCurrentVersion(UUID userId, ConsentType type, LocalDateTime agreedAt) {
        List<ConsentRecord> active = consentRecordRepository.findByUserIdAndConsentTypeAndRevokedAtIsNull(userId, type);
        if (active.stream().anyMatch(record -> type.currentVersion().equals(record.getVersion()))) {
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        active.forEach(record -> record.revoke(now));
        LocalDateTime at = agreedAt != null ? agreedAt : now;
        consentRecordRepository.save(ConsentRecord.agreed(userId, type, type.currentVersion(), at));
    }

    /**
     * Records the three required agreements (terms, privacy, 14 or older). Idempotent per type.
     *
     * @param ageConfirmedAt users.age_confirmed_at, kept as the agreed time of the age row
     */
    @Transactional
    public void recordRequiredAgreements(UUID userId, LocalDateTime ageConfirmedAt) {
        LocalDateTime now = LocalDateTime.now(clock);
        ensureAgreed(userId, ConsentType.TERMS, now);
        ensureAgreed(userId, ConsentType.PRIVACY, now);
        ensureAgreed(userId, ConsentType.AGE_OVER_14, ageConfirmedAt);
    }

    /** Sets the revoke time on every active row of this type. Rows are never deleted. */
    @Transactional
    public void revoke(UUID userId, ConsentType type) {
        LocalDateTime now = LocalDateTime.now(clock);
        List<ConsentRecord> active = consentRecordRepository.findByUserIdAndConsentTypeAndRevokedAtIsNull(userId, type);
        active.forEach(record -> record.revoke(now));
    }

    /** Account deletion only. */
    @Transactional
    public void deleteAll(UUID userId) {
        consentRecordRepository.deleteAllByUserId(userId);
    }
}
