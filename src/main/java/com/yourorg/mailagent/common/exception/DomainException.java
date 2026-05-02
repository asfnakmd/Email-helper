package com.yourorg.mailagent.common.exception;

/** 表示领域规则违反异常。 */
public class DomainException extends RuntimeException {

    public DomainException(String message) {
        super(message);
    }
}
