package com.uni.paylink.catalog.controller;

import com.uni.paylink.catalog.exception.DuplicateCatalogEntryException;
import com.uni.paylink.catalog.exception.InvalidCatalogEntryException;
import com.uni.paylink.catalog.exception.UnknownBillerException;
import com.uni.paylink.catalog.exception.UnknownCatalogServiceException;
import com.uni.paylink.web.ApiError;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps catalog domain errors to HTTP answers. */
@RestControllerAdvice
public class CatalogExceptionHandler {

    @ExceptionHandler(UnknownBillerException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ApiError unknownBiller(UnknownBillerException exception) {
        return new ApiError("catalog_biller_not_found", exception.getMessage());
    }

    @ExceptionHandler(UnknownCatalogServiceException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ApiError unknownService(UnknownCatalogServiceException exception) {
        return new ApiError("catalog_service_not_found", exception.getMessage());
    }

    @ExceptionHandler(InvalidCatalogEntryException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiError invalidEntry(InvalidCatalogEntryException exception) {
        return new ApiError("invalid_catalog_entry", exception.getMessage());
    }

    @ExceptionHandler(DuplicateCatalogEntryException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiError duplicateEntry(DuplicateCatalogEntryException exception) {
        return new ApiError("duplicate_catalog_entry", exception.getMessage());
    }
}
