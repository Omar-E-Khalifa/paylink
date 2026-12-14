package com.uni.paylink.wallet.controller;

import com.uni.paylink.wallet.service.HoldNotFoundException;
import com.uni.paylink.wallet.service.InsufficientFundsException;
import com.uni.paylink.wallet.service.InvalidHoldStateException;
import com.uni.paylink.wallet.service.InvalidSettlementException;
import com.uni.paylink.wallet.service.TopUpConflictException;
import com.uni.paylink.wallet.service.WalletNotFoundException;
import com.uni.paylink.web.ApiError;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps wallet errors to HTTP. Payment Processing will reuse these exceptions directly. */
@RestControllerAdvice
public class WalletExceptionHandler {

    @ExceptionHandler(WalletNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ApiError notFound(WalletNotFoundException exception) {
        return new ApiError("wallet_not_found", exception.getMessage());
    }

    @ExceptionHandler(InsufficientFundsException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiError insufficientFunds(InsufficientFundsException exception) {
        return new ApiError("insufficient_funds", exception.getMessage());
    }

    @ExceptionHandler({InvalidHoldStateException.class, HoldNotFoundException.class,
            TopUpConflictException.class, InvalidSettlementException.class})
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiError conflict(RuntimeException exception) {
        return new ApiError("wallet_conflict", exception.getMessage());
    }
}
