package com.uni.paylink.fees.controller;

import com.uni.paylink.fees.dto.LimitRuleChangeView;
import com.uni.paylink.fees.dto.LimitRuleView;
import com.uni.paylink.fees.dto.UpdateLimitRequest;
import com.uni.paylink.fees.service.LimitService;
import com.uni.paylink.web.CurrentUser;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Daily limits for administrators (US-21). Like fees, the change is saved with its author, so the
 * history answers "who changed the limit and from what".
 */
@RestController
@RequestMapping("/api/admin/limits")
@PreAuthorize("hasRole('ADMIN')")
public class AdminLimitController {

    private final LimitService limits;

    public AdminLimitController(LimitService limits) {
        this.limits = limits;
    }

    @GetMapping
    public List<LimitRuleView> limits() {
        return limits.allLimits();
    }

    @PutMapping("/{verificationLevel}")
    public LimitRuleView update(@PathVariable String verificationLevel,
            @Valid @RequestBody UpdateLimitRequest request, Authentication authentication) {
        return limits.update(verificationLevel, request.dailyLimit(),
                CurrentUser.id(authentication));
    }

    @GetMapping("/{verificationLevel}/changes")
    public List<LimitRuleChangeView> changes(@PathVariable String verificationLevel) {
        return limits.changes(verificationLevel);
    }
}
