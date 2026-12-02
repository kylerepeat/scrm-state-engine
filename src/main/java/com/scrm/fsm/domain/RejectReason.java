package com.scrm.fsm.domain;

/**
 * 流转被拒绝的原因码。既写入审计, 也作为 API 返回的机器可读原因。
 */
public enum RejectReason {

    /** 当前(状态,事件)组合在白名单中没有配置出边 */
    NO_WHITELIST_MATCH,
    /** 出边配置了 SpEL 条件, 但本次事件上下文求值结果不为 true */
    CONDITION_NOT_MATCHED,
    /** 事件业务发生时间早于实例已记录的最近事件时间 -> 过期乱序 */
    STALE_OUT_OF_ORDER,
    /** 终态收到任何事件(终态无出边, 理论上由白名单拦截, 此码用于显式语义) */
    TERMINAL_NO_ROLLBACK,
    /** 乐观锁版本号 / 当前状态并发冲突, 原子条件更新影响行数为 0 */
    CONCURRENT_VERSION_CONFLICT,
    /** 引用的目标状态在本版本中不存在(脏配置, 正常应在静态校验期拦截) */
    TARGET_STATE_NOT_FOUND
}
