package org.sfa.volunteer.exception;

import lombok.Getter;

@Getter
public class DuplicateUserException extends RuntimeException {
    private final String field;

    public DuplicateUserException(String field) {
        super("A user already exists with this " + field);
        this.field = field;
    }
}
