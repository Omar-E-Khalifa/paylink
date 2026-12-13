package com.uni.paylink.web;

/** Body of every error answer, so a client always parses the same shape. */
public record ApiError(String error, String message) {
}
