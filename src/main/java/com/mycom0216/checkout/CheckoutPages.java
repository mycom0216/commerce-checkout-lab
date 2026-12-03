package com.mycom0216.checkout;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
class CheckoutPages {
    @GetMapping({"/payment-success.html", "/payment-fail.html"})
    String callback() { return "forward:/index.html"; }
}
