package com.scrm.fsm.web.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 创建业务状态实例请求。
 * 不传 flowVersion 时取该流程最新已发布版本; 传入则显式锁定指定版本。
 */
public record CreateInstanceRequest(
        @NotBlank(message = "instanceId 业务实例ID不能为空") String instanceId,
        @NotBlank(message = "flowCode 不能为空") String flowCode,
        @NotBlank(message = "bizType 业务类型不能为空") String bizType,
        Integer explicitVersion) {
}
