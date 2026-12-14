package com.fashionapp.domain.avatar;

import java.util.UUID;

/** FR-46: POST /api/avatar body. */
public record AvatarSelectRequest(UUID candidateId) {
}
