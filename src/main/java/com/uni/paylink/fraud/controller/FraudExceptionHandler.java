package com.uni.paylink.fraud.controller;

import com.uni.paylink.fraud.exception.AccountAlreadyBlockedException;
import com.uni.paylink.fraud.exception.AccountNotBlockedException;
import com.uni.paylink.fraud.exception.InvalidAccountBlockException;
import com.uni.paylink.web.ApiError;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps fraud/admin block errors to HTTP. */
@RestControllerAdvice
public class FraudExceptionHandler {

    @ExceptionHandler(AccountAlreadyBlockedException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiError alreadyBlocked(AccountAlreadyBlockedException exception) {
        return new ApiError("account_already_blocked", exception.getMessage());
    }

    @ExceptionHandler(AccountNotBlockedException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiError notBlocked(AccountNotBlockedException exception) {
        return new ApiError("account_not_blocked", exception.getMessage());
    }

    @ExceptionHandler(InvalidAccountBlockException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiError invalidBlock(InvalidAccountBlockException exception) {
        return new ApiError("invalid_account_block", exception.getMessage());
    }
}
