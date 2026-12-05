package com.mycom0216.checkout;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
class CheckoutPages {
    // PG가 돌려보낸 성공·실패 경로에서도 같은 화면을 제공한다. 실제 승인 여부는 뒤이어 서버에서 확인한다.
    @GetMapping({"/payment-success.html", "/payment-fail.html"})
    String callback() { return "forward:/index.html"; }
}
