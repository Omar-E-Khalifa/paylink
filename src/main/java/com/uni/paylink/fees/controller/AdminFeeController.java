package com.uni.paylink.fees.controller;

import com.uni.paylink.fees.dto.CreateFeeRuleRequest;
import com.uni.paylink.fees.dto.FeeRuleChangeView;
import com.uni.paylink.fees.dto.FeeRuleView;
import com.uni.paylink.fees.dto.UpdateFeeRuleRequest;
import com.uni.paylink.fees.service.FeeAdminService;
import com.uni.paylink.web.CurrentUser;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Fee configuration for administrators (US-21). The change is saved with the administrator as its
 * author, so the history answers "who changed this fee and to what".
 */
@RestController
@RequestMapping("/api/admin/fees")
@PreAuthorize("hasRole('ADMIN')")
public class AdminFeeController {

    private final FeeAdminService fees;

    public AdminFeeController(FeeAdminService fees) {
        this.fees = fees;
    }

    @GetMapping
    public List<FeeRuleView> rules() {
        return fees.allRules();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public FeeRuleView create(@Valid @RequestBody CreateFeeRuleRequest request,
            Authentication authentication) {
        return fees.create(request, CurrentUser.id(authentication));
    }

    @PutMapping("/{serviceCode}")
    public FeeRuleView update(@PathVariable String serviceCode,
            @Valid @RequestBody UpdateFeeRuleRequest request, Authentication authentication) {
        return fees.update(serviceCode, request, CurrentUser.id(authentication));
    }

    /** The saved history of one service, newest first. */
    @GetMapping("/{serviceCode}/changes")
    public List<FeeRuleChangeView> changes(@PathVariable String serviceCode) {
        return fees.changes(serviceCode);
    }
}
