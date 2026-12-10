package com.fashionapp.domain.auth;

/** FR-38: Korean plain-text mail subjects and bodies. */
final class AccountMailTexts {

    static final String CODE_SUBJECT = "[Wearon] 인증번호를 알려 드려요";
    static final String FIND_ID_SUBJECT = "[Wearon] 가입한 아이디를 알려 드려요";

    private AccountMailTexts() {}

    static String codeBody(String code) {
        return "Wearon 인증번호: " + code + "\n\n"
                + "10분 안에 앱에 입력해 주세요. 5번 틀리면 인증번호를 다시 받아야 해요.\n"
                + "요청하지 않았다면 이 메일은 무시해 주세요.\n";
    }

    static String findIdBody(String maskedLoginId) {
        return "이 이메일로 가입한 Wearon 아이디는 " + maskedLoginId + " 이에요.\n\n"
                + "비밀번호가 기억나지 않으면 앱 로그인 화면의 '비밀번호 재설정'을 이용해 주세요.\n"
                + "요청하지 않았다면 이 메일은 무시해 주세요.\n";
    }
}
