package com.uni.paylink.web;

/** One rejected input field and why it was rejected. */
public record FieldViolation(String field, String message) {
}
