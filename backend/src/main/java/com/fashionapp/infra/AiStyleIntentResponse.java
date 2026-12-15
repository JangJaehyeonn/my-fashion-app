package com.fashionapp.infra;

import java.util.List;

/** FR-51: AI server POST /ai/style-intent response — the option names the model picked (unchecked). */
public record AiStyleIntentResponse(List<String> options) {
}
