package com.scrm.fsm.domain;

/**
 * 状态节点类型: 显式区分初始态 / 中间态 / 终态。
 */
public enum StateType {
    /** 初始态: 每个版本必须有且仅有一个, 实例创建后落在此状态 */
    INITIAL,
    /** 中间态: 业务流转过程中的工作状态 */
    INTERMEDIATE,
    /** 终态: 业务结束态, 不允许任何出边(非法回退在静态校验期即被拦截) */
    TERMINAL
}
