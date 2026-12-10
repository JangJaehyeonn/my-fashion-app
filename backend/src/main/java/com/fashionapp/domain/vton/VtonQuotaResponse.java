package com.fashionapp.domain.vton;

/** FR-37: successful fittings left this week (null = counter unavailable, the request is allowed). */
public record VtonQuotaResponse(Integer remainingThisWeek) {
}
