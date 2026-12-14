package com.fashionapp.infra;

import java.util.List;

/** FR-46: AI server avatar images (only the ones that succeeded). */
public record AiAvatarResponse(List<String> imagesBase64) {
}
