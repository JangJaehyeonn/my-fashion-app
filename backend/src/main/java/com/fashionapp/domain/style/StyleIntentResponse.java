package com.fashionapp.domain.style;

import com.fashionapp.domain.vton.VtonStyleOption;

import java.util.List;

/** FR-51: chosen wearing options (canonical order, at most one per group); matched=false when none. */
public record StyleIntentResponse(List<VtonStyleOption> options, boolean matched) {

    static StyleIntentResponse of(List<VtonStyleOption> options) {
        return new StyleIntentResponse(List.copyOf(options), !options.isEmpty());
    }
}
