package com.yourorg.mailagent.common.exception;

/** 表示外部系统集成异常。 */
public class IntegrationException extends RuntimeException {

    public IntegrationException(String message) {
        super(message);
    }
}
