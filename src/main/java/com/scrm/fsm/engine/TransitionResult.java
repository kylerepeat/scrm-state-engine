package com.scrm.fsm.engine;

import com.scrm.fsm.domain.RejectReason;

import java.time.LocalDateTime;

/**
 * 一次流转触发的结果。无论成功、被拒还是幂等命中都返回同一结构,
 * 这样外部回调重试时拿到的是首次的原始结果(幂等)。
 *
 * @param duplicate    true 表示命中 (instanceId,eventId) 幂等键, 本次为重复投递
 * @param accepted     是否真正驱动了状态变更
 * @param resultStatus ACCEPTED / REJECTED / DUPLICATE
 * @param rejectReason 被拒原因码(成功或重复时为 null)
 * @param fromState    触发前状态
 * @param toState      触发后状态(被拒时与 fromState 相同)
 * @param lockVersion  触发后实例乐观锁版本(重复时返回当前版本)
 */
public record TransitionResult(
        boolean duplicate,
        boolean accepted,
        String resultStatus,
        RejectReason rejectReason,
        String fromState,
        String toState,
        long lockVersion,
        LocalDateTime lastEventTime) {

    public static TransitionResult accepted(String from, String to, long version, LocalDateTime eventTime) {
        return new TransitionResult(false, true, "ACCEPTED", null, from, to, version, eventTime);
    }

    public static TransitionResult rejected(String state, RejectReason reason, long version,
                                            LocalDateTime lastEventTime) {
        return new TransitionResult(false, false, "REJECTED", reason, state, state, version, lastEventTime);
    }

    public static TransitionResult duplicate(TransitionResult original) {
        return new TransitionResult(true, original.accepted, "DUPLICATE", original.rejectReason,
                original.fromState, original.toState, original.lockVersion, original.lastEventTime);
    }
}
