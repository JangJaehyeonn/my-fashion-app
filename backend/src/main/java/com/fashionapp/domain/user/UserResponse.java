package com.fashionapp.domain.user;

import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

@Getter
@Builder
public class UserResponse {

    private UUID id;
    private String email;
    private String nickname;
    private String profileImageUrl;
    // google / kakao / local — 앱이 local일 때만 비밀번호 변경 메뉴를 보여줌
    private String provider;
    // 아이디·비밀번호 가입 사용자만 값이 있음
    private String loginId;
    // FR-38: 아이디 가입자가 이메일을 인증한 시각 (null = 미등록 → 앱이 등록 안내)
    private LocalDateTime emailVerifiedAt;
    private Integer height;
    private Integer weight;
    private String bodyType;
    // 옛 앱 호환용(선택한 스타일 중 첫 번째). 새 앱은 preferredStyles를 사용
    private String preferredStyle;
    private List<String> preferredStyles;
    // 만 14세 이상 확인 시각 (null = 미확인 → 앱이 확인 화면을 띄움)
    private LocalDateTime ageConfirmedAt;
    // 가상 피팅 사진 전송 동의 시각 (null = 미동의)
    private LocalDateTime vtonConsentAt;
    // FR-28 "HH:mm" (null = not set; weather uses 08:00 / 19:00) and WALK/TRANSIT/CAR
    private String commuteOutAt;
    private String commuteBackAt;
    private String travelMode;

    public static UserResponse from(User user) {
        return UserResponse.builder()
                .id(user.getId())
                .email(user.getEmail())
                .nickname(user.getNickname())
                .profileImageUrl(user.getProfileImageUrl())
                .provider(user.getProvider().name())
                .loginId(user.getLoginId())
                .emailVerifiedAt(user.getEmailVerifiedAt())
                .height(user.getHeight())
                .weight(user.getWeight())
                .bodyType(user.getBodyType() != null ? user.getBodyType().name() : null)
                .preferredStyle(user.getPreferredStyleNames().stream().findFirst().orElse(null))
                .preferredStyles(user.getPreferredStyleNames())
                .ageConfirmedAt(user.getAgeConfirmedAt())
                .vtonConsentAt(user.getCurrentVtonConsentAt())
                .commuteOutAt(format(user.getCommuteOutAt()))
                .commuteBackAt(format(user.getCommuteBackAt()))
                .travelMode(user.getTravelMode() != null ? user.getTravelMode().name() : null)
                .build();
    }

    private static String format(LocalTime time) {
        return time == null ? null : time.format(DateTimeFormatter.ofPattern("HH:mm"));
    }
}
