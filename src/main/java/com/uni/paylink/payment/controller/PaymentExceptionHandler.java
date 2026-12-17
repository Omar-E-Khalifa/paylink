package com.uni.paylink.payment.controller;

import com.uni.paylink.payment.exception.AgentTemporarilyLockedException;
import com.uni.paylink.payment.exception.BillAlreadyInFlightException;
import com.uni.paylink.payment.exception.BillNotFoundException;
import com.uni.paylink.payment.exception.BillerUnavailableException;
import com.uni.paylink.payment.exception.DuplicateRequestConflictException;
import com.uni.paylink.payment.exception.InvalidBillRequestException;
import com.uni.paylink.payment.exception.InvalidConfirmationCodeException;
import com.uni.paylink.payment.exception.PaymentNotFoundException;
import com.uni.paylink.payment.exception.ServiceNotAvailableException;
import com.uni.paylink.web.ApiError;
import com.uni.paylink.web.FieldViolation;
import com.uni.paylink.web.ValidationError;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps Payment Processing errors to HTTP, in the shared {@link ApiError} shape. */
@RestControllerAdvice(assignableTypes = {PaymentController.class, AgentPaymentController.class,
        SupportPaymentController.class})
public class PaymentExceptionHandler {

    @ExceptionHandler(InvalidBillRequestException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ValidationError invalidRequest(InvalidBillRequestException exception) {
        return new ValidationError("validation_failed", exception.getMessage(),
                List.of(new FieldViolation(exception.field(), exception.getMessage())));
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ValidationError missingHeader(MissingRequestHeaderException exception) {
        return new ValidationError("validation_failed", "The " + exception.getHeaderName() + " header is required",
                List.of(new FieldViolation(exception.getHeaderName(), "header is required")));
    }

    @ExceptionHandler({ServiceNotAvailableException.class, PaymentNotFoundException.class})
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ApiError notFound(RuntimeException exception) {
        String error = exception instanceof PaymentNotFoundException ? "payment_not_found" : "service_not_available";
        return new ApiError(error, exception.getMessage());
    }

    @ExceptionHandler(BillNotFoundException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
    public ApiError billNotFound(BillNotFoundException exception) {
        return new ApiError(exception.code().toLowerCase(Locale.ROOT), exception.getMessage());
    }

    @ExceptionHandler(DuplicateRequestConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiError idempotencyConflict(DuplicateRequestConflictException exception) {
        return new ApiError("idempotency_conflict", exception.getMessage());
    }

    @ExceptionHandler(BillAlreadyInFlightException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiError inFlight(BillAlreadyInFlightException exception) {
        return new ApiError("payment_in_progress", exception.getMessage());
    }

    @ExceptionHandler(BillerUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ApiError billerDown(BillerUnavailableException exception) {
        return new ApiError("biller_unavailable", exception.getMessage());
    }

    @ExceptionHandler(InvalidConfirmationCodeException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public ApiError wrongCode(InvalidConfirmationCodeException exception) {
        return new ApiError("confirmation_code_invalid", exception.getMessage());
    }

    @ExceptionHandler(AgentTemporarilyLockedException.class)
    @ResponseStatus(HttpStatus.TOO_MANY_REQUESTS)
    public ApiError agentLocked(AgentTemporarilyLockedException exception) {
        return new ApiError("agent_temporarily_locked", exception.getMessage());
    }
}
