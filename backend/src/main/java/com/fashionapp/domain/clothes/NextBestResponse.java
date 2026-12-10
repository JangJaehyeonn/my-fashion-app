package com.fashionapp.domain.clothes;

/**
 * FR-42 "다음에 등록하면 좋은 옷" row: pieces of the category owned now ({@code count}) and the most combos one more
 * piece of it could add ({@code maxPlus}, assuming it goes with every piece).
 */
public record NextBestResponse(ClothesCategory category, int count, int maxPlus) {
}
