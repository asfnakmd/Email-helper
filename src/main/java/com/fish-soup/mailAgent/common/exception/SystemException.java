package com.yourorg.mailagent.common.exception;

/** 表示系统级不可预期异常。 */
public class SystemException extends RuntimeException {

    public SystemException(String message) {
        super(message);
    }
}
