package com.uni.paylink.accounts.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** US-01: a missing field is rejected and named, so the client can show it. */
class RegisterRequestTest {

    private static final Validator VALIDATOR =
            Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void aCompleteRequestIsValid() {
        assertTrue(VALIDATOR.validate(new RegisterRequest("Nour Hassan", "nour@example.com",
                "+201001234567", "password123")).isEmpty());
    }

    @Test
    void aMissingPhoneIsReportedAsTheRejectedField() {
        Set<String> fields = invalidFields(new RegisterRequest("Nour Hassan",
                "nour@example.com", " ", "password123"));

        assertEquals(Set.of("phone"), fields);
    }

    @Test
    void aPhoneThatIsNotMadeOfDigitsIsRejected() {
        Set<String> fields = invalidFields(new RegisterRequest("Nour Hassan",
                "nour@example.com", "call-me", "password123"));

        assertEquals(Set.of("phone"), fields);
    }

    @Test
    void aShortPasswordAndABadEmailAreBothListed() {
        Set<String> fields = invalidFields(new RegisterRequest("Nour Hassan", "not-an-email",
                "+201001234567", "short"));

        assertEquals(Set.of("email", "password"), fields);
    }

    private static Set<String> invalidFields(RegisterRequest request) {
        return VALIDATOR.validate(request).stream()
                .map(violation -> violation.getPropertyPath().toString())
                .collect(Collectors.toSet());
    }
}
