package com.fashionapp.domain.style;

/** FR-51: POST /api/styles/intent body. [text] is used for this request only — never stored or logged. */
public record StyleIntentRequest(String text) {

    @Override
    public String toString() {
        return "StyleIntentRequest[text=<hidden>]";
    }
}
