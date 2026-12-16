package com.uni.paylink.web;

import java.util.List;

/**
 * Body of a 400 answer when the request fields are invalid. US-01 asks the system to list the
 * missing fields, and US-21 asks an invalid value to be rejected, so the answer carries one entry
 * per field instead of a single sentence.
 */
public record ValidationError(String error, String message, List<FieldViolation> fields) {
}
