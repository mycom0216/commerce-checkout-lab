package com.mycom0216.checkout;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

final class PaymentAccess {
    private PaymentAccess() {}
    // 이 해시는 무작위 발급한 주문 토큰을 저장용 값으로 바꾼다. 사용자 비밀번호 저장에는 이 함수를 쓰지 않는다.
    static String hash(String token) {
        if (token == null || token.length() > 256) return "";
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
    // 비교에 같은 길이의 해시 표현을 사용해 가능한 한 문자열 접두사 비교 차이를 피한다.
    static boolean matches(String a, String b) {
        return MessageDigest.isEqual(hash(a).getBytes(StandardCharsets.US_ASCII),
                hash(b).getBytes(StandardCharsets.US_ASCII));
    }
}
