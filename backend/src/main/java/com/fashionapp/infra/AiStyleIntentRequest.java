package com.fashionapp.infra;

import java.util.List;

/**
 * FR-51: body of AI server POST /ai/style-intent. [allowed] is the fixed list of option names the model may pick
 * from; the backend still drops anything outside it.
 */
public record AiStyleIntentRequest(String text, List<String> allowed) {

    // The sentence must never show up in logs, even when a record is printed
    @Override
    public String toString() {
        return "AiStyleIntentRequest[allowed=" + allowed + "]";
    }
}
