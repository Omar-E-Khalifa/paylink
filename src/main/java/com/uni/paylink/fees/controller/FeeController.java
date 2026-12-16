package com.uni.paylink.fees.controller;

import com.uni.paylink.Money;
import com.uni.paylink.fees.dto.FeeQuote;
import com.uni.paylink.fees.service.FeeService;
import java.math.BigDecimal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Fee preview for a bill, used by the payment screen and by the Sprint 1 demo. */
@RestController
@RequestMapping("/api/fees")
public class FeeController {

    private final FeeService fees;

    public FeeController(FeeService fees) {
        this.fees = fees;
    }

    @GetMapping("/quote")
    public FeeQuote quote(@RequestParam String service, @RequestParam BigDecimal amount) {
        return fees.quote(service, new Money(amount));
    }
}
