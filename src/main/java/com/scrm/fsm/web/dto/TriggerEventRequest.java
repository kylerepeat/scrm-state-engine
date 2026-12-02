package com.scrm.fsm.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 触发状态流转请求。
 *
 * @param eventId   外部事件唯一ID(企微回调消息ID等), 与 instanceId 共同构成幂等键
 * @param eventCode 事件编码, 须在当前版本白名单中存在出边
 * @param eventTime 业务发生时间(必填)。早于实例已记录时间的迟到事件判为过期乱序
 * @param payload   事件业务数据, SpEL 条件以此为根对象求值; 同时落审计/outbox
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TriggerEventRequest(
        @NotBlank(message = "eventId 不能为空") String eventId,
        @NotBlank(message = "eventCode 不能为空") String eventCode,
        @NotNull(message = "eventTime 业务发生时间不能为空") LocalDateTime eventTime,
        Map<String, Object> payload) {
}
