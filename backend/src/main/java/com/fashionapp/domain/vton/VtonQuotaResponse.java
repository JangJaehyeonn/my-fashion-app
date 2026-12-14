package com.fashionapp.domain.vton;

/**
 * FR-37: successful own-photo fittings left this week (null = counter unavailable, the request is allowed).
 * FR-47: avatarRemainingThisWeek is the avatar fitting count, kept apart.
 */
public record VtonQuotaResponse(Integer remainingThisWeek, Integer avatarRemainingThisWeek) {
}
