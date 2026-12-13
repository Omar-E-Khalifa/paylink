package com.uni.paylink.accounts.service;

/** Registration used a phone number that already has an account. */
public class PhoneAlreadyUsedException extends AccountException {

    public PhoneAlreadyUsedException(String phone) {
        super("An account already exists for " + phone);
    }
}
