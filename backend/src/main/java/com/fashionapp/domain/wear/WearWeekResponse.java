package com.fashionapp.domain.wear;

import com.fashionapp.domain.clothes.ClothesCategory;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * FR-43 GET /api/wears/week: the Monday–Sunday week holding the asked date. days always has 7 entries
 * (Monday first, an empty list on days without records).
 */
public record WearWeekResponse(LocalDate start, LocalDate end, int recordedDays, int distinctClothesCount,
                               List<Day> days) {

    public record Day(LocalDate date, List<Piece> clothes) {
    }

    public record Piece(UUID id, String name, ClothesCategory category, String imageUrl) {
    }
}
