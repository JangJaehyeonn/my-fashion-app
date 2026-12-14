package com.fashionapp.domain.avatar;

import java.util.List;
import java.util.UUID;

/** FR-46: candidates made by one request. remainingThisWeek is null when the weekly counter cannot be read. */
public record AvatarCandidatesResponse(
        List<Candidate> candidates,
        AvatarBuild build,
        String bodyDescription,
        Integer remainingThisWeek
) {
    public record Candidate(UUID id, String imageUrl) {
    }
}
