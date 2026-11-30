package com.fashionapp.domain.event;

import com.fashionapp.domain.purchase.PurchaseVerdict;

import java.util.LinkedHashMap;
import java.util.Map;

/** FR-33 POST /api/events/result-shared body: {"verdict": "BUY" | "THINK" | "SIMILAR", "plus": 3}. */
public record ResultSharedRequest(String verdict, Integer plus) {

    /** Only a known verdict and a non-negative plus are kept; anything else is left out of the event. */
    public Map<String, Object> props() {
        Map<String, Object> props = new LinkedHashMap<>();
        PurchaseVerdict parsed = parseVerdict();
        if (parsed != null) {
            props.put("verdict", parsed.name());
        }
        if (plus != null && plus >= 0) {
            props.put("plus", plus);
        }
        return props;
    }

    private PurchaseVerdict parseVerdict() {
        if (verdict == null) {
            return null;
        }
        for (PurchaseVerdict candidate : PurchaseVerdict.values()) {
            if (candidate.name().equalsIgnoreCase(verdict.trim())) {
                return candidate;
            }
        }
        return null;
    }
}
