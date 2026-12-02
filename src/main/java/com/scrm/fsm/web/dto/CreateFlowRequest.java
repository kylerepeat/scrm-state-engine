package com.scrm.fsm.web.dto;

import jakarta.validation.constraints.NotBlank;

/** 创建/登记流程定义请求。 */
public record CreateFlowRequest(
        @NotBlank(message = "flowCode 不能为空") String flowCode,
        @NotBlank(message = "flowName 不能为空") String flowName,
        String description) {
}
