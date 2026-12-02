package com.scrm.fsm.service;

import java.util.List;

/** 流程配置静态校验未通过, 携带全部错误项。 */
public class ConfigValidationException extends RuntimeException {

    private final transient List<String> errors;

    public ConfigValidationException(List<String> errors) {
        super("流程配置校验失败, 共 " + errors.size() + " 项问题: " + String.join("; ", errors));
        this.errors = List.copyOf(errors);
    }

    public List<String> getErrors() {
        return errors;
    }
}
