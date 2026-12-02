package com.scrm.fsm.engine;

/** 条件表达式非法或求值失败。 */
public class InvalidConditionException extends RuntimeException {
    public InvalidConditionException(String message, Throwable cause) {
        super(message, cause);
    }
}
