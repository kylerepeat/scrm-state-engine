package com.scrm.fsm.web.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/**
 * 发布流程新版本请求(整套状态机配置)。
 *
 * <p>服务端先做静态校验(初始态/孤立节点/重复出边/悬挂引用/SpEL), 全部通过才生成新版本,
 * 任何脏配置都会被整体拒绝, 不会产生半成品版本。
 */
public record PublishVersionRequest(
        @NotBlank(message = "flowCode 不能为空") String flowCode,
        String publishedBy,
        String remark,
        @NotEmpty(message = "states 至少需要一个初始态") @Valid List<StateDto> states,
        @NotEmpty(message = "transitions 不能为空") @Valid List<TransitionDto> transitions) {

    /** 状态节点配置。stateType ∈ INITIAL / INTERMEDIATE / TERMINAL。 */
    public record StateDto(
            @NotBlank(message = "stateCode 不能为空") String stateCode,
            @NotBlank(message = "stateName 不能为空") String stateName,
            @NotBlank(message = "stateType 不能为空") String stateType,
            String description) {
    }

    /** 白名单出边配置。conditionExpr 可空(无条件), 非空须为合法 SpEL。 */
    public record TransitionDto(
            @NotBlank(message = "sourceState 不能为空") String sourceState,
            @NotBlank(message = "eventCode 不能为空") String eventCode,
            @NotBlank(message = "targetState 不能为空") String targetState,
            String conditionExpr,
            String description) {
    }
}
