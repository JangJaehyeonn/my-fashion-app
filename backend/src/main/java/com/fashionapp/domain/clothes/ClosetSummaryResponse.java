package com.fashionapp.domain.clothes;

import java.util.List;

/**
 * FR-09 closet summary: {@code comboCount} = total valid combos of the closet.
 * FR-39 {@code missingForCombo}: categories a combo requires (TOP/BOTTOM/SHOES) that the closet has none of,
 * computed from the same pieces the combo count uses.
 */
public record ClosetSummaryResponse(int comboCount, List<ClothesCategory> missingForCombo) {
}
