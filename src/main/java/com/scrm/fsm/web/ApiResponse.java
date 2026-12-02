package com.scrm.fsm.web;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDateTime;

/** 统一 API 返回包装。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(boolean success, T data, ApiError error, LocalDateTime timestamp) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, null, LocalDateTime.now());
    }

    public static <T> ApiResponse<T> fail(String code, String message) {
        return new ApiResponse<>(false, null, new ApiError(code, message, null), LocalDateTime.now());
    }

    public static <T> ApiResponse<T> fail(String code, String message, Object detail) {
        return new ApiResponse<>(false, null, new ApiError(code, message, detail), LocalDateTime.now());
    }

    public record ApiError(String code, String message, Object detail) {
    }
}
