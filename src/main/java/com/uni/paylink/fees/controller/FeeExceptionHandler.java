package com.uni.paylink.fees.controller;

import com.uni.paylink.fees.service.InvalidFeeRuleException;
import com.uni.paylink.fees.service.InvalidLimitException;
import com.uni.paylink.fees.service.UnknownLimitException;
import com.uni.paylink.fees.service.UnknownServiceException;
import com.uni.paylink.web.ApiError;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps fee errors to HTTP. */
@RestControllerAdvice
public class FeeExceptionHandler {

    @ExceptionHandler(UnknownServiceException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ApiError unknownService(UnknownServiceException exception) {
        return new ApiError("unknown_service", exception.getMessage());
    }

    @ExceptionHandler(InvalidFeeRuleException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiError invalidRule(InvalidFeeRuleException exception) {
        return new ApiError("invalid_fee_rule", exception.getMessage());
    }

    @ExceptionHandler(UnknownLimitException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ApiError unknownLimit(UnknownLimitException exception) {
        return new ApiError("unknown_limit", exception.getMessage());
    }

    @ExceptionHandler(InvalidLimitException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiError invalidLimit(InvalidLimitException exception) {
        return new ApiError("invalid_limit", exception.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiError badRequest(IllegalArgumentException exception) {
        return new ApiError("invalid_request", exception.getMessage());
    }
}
