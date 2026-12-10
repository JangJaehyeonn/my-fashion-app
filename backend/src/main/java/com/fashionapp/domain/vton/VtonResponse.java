package com.fashionapp.domain.vton;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class VtonResponse {
    private String resultImageUrl;
    // FR-37: successful fittings left this week after this request (null = counter unavailable)
    private Integer remainingThisWeek;
}
