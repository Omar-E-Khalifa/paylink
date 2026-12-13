package com.uni.paylink.accounts.controller;

import com.uni.paylink.accounts.service.AccountException;
import com.uni.paylink.accounts.service.AccountNotFoundException;
import com.uni.paylink.accounts.service.EmailAlreadyUsedException;
import com.uni.paylink.accounts.service.InvalidCredentialsException;
import com.uni.paylink.accounts.service.PhoneAlreadyUsedException;
import com.uni.paylink.accounts.service.UpgradeNotAllowedException;
import com.uni.paylink.web.ApiError;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps accounts errors to HTTP, so the controller carries no error logic. */
@RestControllerAdvice
public class AccountExceptionHandler {

    @ExceptionHandler({EmailAlreadyUsedException.class, PhoneAlreadyUsedException.class})
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiError alreadyUsed(AccountException exception) {
        return new ApiError("account_already_exists", exception.getMessage());
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public ApiError invalidCredentials(InvalidCredentialsException exception) {
        return new ApiError("invalid_credentials", exception.getMessage());
    }

    @ExceptionHandler(AccountNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ApiError notFound(AccountNotFoundException exception) {
        return new ApiError("account_not_found", exception.getMessage());
    }

    @ExceptionHandler(UpgradeNotAllowedException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiError upgradeNotAllowed(UpgradeNotAllowedException exception) {
        return new ApiError("upgrade_not_allowed", exception.getMessage());
    }
}
