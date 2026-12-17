package com.uni.paylink.catalog.dto;

/**
 * One input a biller service needs (FR-7, US-07), e.g. {@code meterNumber} for ElectroCo.
 *
 * @param name     the key the client sends, and the key the biller adapter reads
 * @param label    what the customer sees
 * @param required whether the value must be present
 * @param pattern  regular expression the value must match, or null for no format rule
 */
public record ServiceFieldView(String name, String label, boolean required, String pattern) {
}
