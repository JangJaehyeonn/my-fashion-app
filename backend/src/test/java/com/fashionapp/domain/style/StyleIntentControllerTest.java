package com.fashionapp.domain.style;

import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** FR-51: the body is parsed by hand so a malformed one is 400 without the parser message (which may quote it). */
class StyleIntentControllerTest {

    private final StyleIntentController controller =
            new StyleIntentController(mock(StyleIntentService.class), new ObjectMapper());

    @Test
    @DisplayName("{text}의 문자열만 꺼내고, 없거나 문자열이 아니면 null (서비스가 400)")
    void parsesText() {
        assertThat(controller.parse("{\"text\":\"소매 걷어줘\"}").text()).isEqualTo("소매 걷어줘");
        assertThat(controller.parse("{\"text\":3}").text()).isNull();
        assertThat(controller.parse("{}").text()).isNull();
        assertThat(controller.parse(null).text()).isNull();
    }

    @Test
    @DisplayName("JSON이 아니면 400 STYLE_INTENT_INVALID")
    void malformedIs400() {
        assertThatThrownBy(() -> controller.parse("{\"text\": 소매")).isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.STYLE_INTENT_INVALID));
    }
}
