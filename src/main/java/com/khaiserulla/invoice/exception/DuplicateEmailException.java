package com.khaiserulla.invoice.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)     // → 409
public class DuplicateEmailException extends RuntimeException {

    public DuplicateEmailException (String email) {
        super("Email already in use: " + email);
    }
}
