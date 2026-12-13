package com.fashionapp.domain.outfit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ClosetFallbackTextTest {

    // FR-30 bug #153: a temperature like "6.91°C" must never reach the user; any number in the default sentence is whole
    private static final String DECIMAL_NUMBER = ".*\\d+[.,]\\d+.*";

    @Test
    @DisplayName("규칙 기반 기본 문장에는 소수점 기온(예: 6.91°C)이 들어가지 않는다")
    void reason_hasNoDecimalTemperature() {
        List<List<String>> ruleSets = List.of(
                List.of(),
                List.of(WeatherOutfitPlanner.TEMP_RANGE),
                List.of(WeatherOutfitPlanner.RAIN),
                List.of(WeatherOutfitPlanner.TEMP_RANGE, WeatherOutfitPlanner.RAIN));

        for (List<String> rules : ruleSets) {
            String reason = ClosetFallbackText.reason(rules);
            assertThat(reason).isNotBlank();
            assertThat(reason).doesNotMatch(DECIMAL_NUMBER);
        }
    }
}
