package com.uni.paylink.reconciliation.controller;

import com.uni.paylink.reconciliation.exception.InvalidReconciliationRequestException;
import com.uni.paylink.reconciliation.exception.InvalidSettlementFileException;
import com.uni.paylink.reconciliation.exception.ReconciliationRunNotFoundException;
import com.uni.paylink.web.ApiError;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps reconciliation errors to HTTP in the shared {@link ApiError} shape. */
@RestControllerAdvice
public class ReconciliationExceptionHandler {

    @ExceptionHandler(InvalidSettlementFileException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiError invalidSettlementFile(InvalidSettlementFileException exception) {
        return new ApiError("invalid_settlement_file", exception.getMessage());
    }

    @ExceptionHandler(InvalidReconciliationRequestException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiError invalidRequest(InvalidReconciliationRequestException exception) {
        return new ApiError("invalid_reconciliation_request", exception.getMessage());
    }

    @ExceptionHandler(ReconciliationRunNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ApiError runNotFound(ReconciliationRunNotFoundException exception) {
        return new ApiError("reconciliation_run_not_found", exception.getMessage());
    }
}
