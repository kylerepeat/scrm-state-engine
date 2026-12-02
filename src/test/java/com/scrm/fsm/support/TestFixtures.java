package com.scrm.fsm.support;

import com.scrm.fsm.web.dto.PublishVersionRequest;
import com.scrm.fsm.web.dto.PublishVersionRequest.StateDto;
import com.scrm.fsm.web.dto.PublishVersionRequest.TransitionDto;

import java.util.List;

/**
 * 测试夹具: 以"企微好友/线索"生命周期为背景的状态机配置。
 *
 * <pre>
 *   NEW(初始) --ADD_FRIEND--> FOLLOWING(跟进中)
 *   FOLLOWING --FOLLOW_UP--> FOLLOWING (自环, 持续跟进)
 *   FOLLOWING --CONVERT_DEAL--> WON(已成交, 终态)
 *   FOLLOWING --DELETE_FRIEND--> LOST(已流失, 终态)
 * </pre>
 */
public final class TestFixtures {

    public static final String FLOW_CODE = "WECOM_FRIEND";

    private TestFixtures() {
    }

    public static StateDto state(String code, String name, String type) {
        return new StateDto(code, name, type, null);
    }

    public static TransitionDto edge(String source, String event, String target) {
        return new TransitionDto(source, event, target, null, null);
    }

    public static TransitionDto condEdge(String source, String event, String target, String expr) {
        return new TransitionDto(source, event, target, expr, null);
    }

    /** 合法 v1: NEW -> FOLLOWING -> WON/LOST。 */
    public static PublishVersionRequest validV1() {
        return new PublishVersionRequest(FLOW_CODE, "tester", "v1 基线",
                List.of(
                        state("NEW", "新线索", "INITIAL"),
                        state("FOLLOWING", "跟进中", "INTERMEDIATE"),
                        state("WON", "已成交", "TERMINAL"),
                        state("LOST", "已流失", "TERMINAL")),
                List.of(
                        edge("NEW", "ADD_FRIEND", "FOLLOWING"),
                        edge("FOLLOWING", "FOLLOW_UP", "FOLLOWING"),
                        edge("FOLLOWING", "CONVERT_DEAL", "WON"),
                        edge("FOLLOWING", "DELETE_FRIEND", "LOST")));
    }

    /**
     * 合法 v2: 在 v1 基础上新增中间态 RECOVERING(召回中) 与召回事件,
     * 并让 LOST 可经 RECALL 回到 RECOVERING(注意: LOST 在本版改为中间态以演示演进)。
     * 结构变化足以验证"老实例按 v1、新实例走 v2"。
     */
    public static PublishVersionRequest validV2() {
        return new PublishVersionRequest(FLOW_CODE, "tester", "v2 增加召回态",
                List.of(
                        state("NEW", "新线索", "INITIAL"),
                        state("FOLLOWING", "跟进中", "INTERMEDIATE"),
                        state("RECOVERING", "召回中", "INTERMEDIATE"),
                        state("WON", "已成交", "TERMINAL"),
                        state("LOST", "已流失", "TERMINAL")),
                List.of(
                        edge("NEW", "ADD_FRIEND", "FOLLOWING"),
                        edge("FOLLOWING", "FOLLOW_UP", "FOLLOWING"),
                        edge("FOLLOWING", "CONVERT_DEAL", "WON"),
                        edge("FOLLOWING", "DELETE_FRIEND", "LOST"),
                        // v2 新增: 流失后可召回(从终态外的前置动作进入召回态)
                        edge("FOLLOWING", "RISK_LOST", "RECOVERING"),
                        edge("RECOVERING", "RECALL_SUCCESS", "FOLLOWING"),
                        edge("RECOVERING", "DELETE_FRIEND", "LOST")));
    }

    /** 脏配置: 缺 INITIAL 初始态。 */
    public static PublishVersionRequest missingInitial() {
        return new PublishVersionRequest(FLOW_CODE, "tester", "缺初始态",
                List.of(
                        state("FOLLOWING", "跟进中", "INTERMEDIATE"),
                        state("LOST", "已流失", "TERMINAL")),
                List.of(edge("FOLLOWING", "DELETE_FRIEND", "LOST")));
    }

    /** 脏配置: 同状态同事件重复出边。 */
    public static PublishVersionRequest duplicateEdge() {
        return new PublishVersionRequest(FLOW_CODE, "tester", "重复出边",
                List.of(
                        state("NEW", "新线索", "INITIAL"),
                        state("FOLLOWING", "跟进中", "INTERMEDIATE"),
                        state("LOST", "已流失", "TERMINAL")),
                List.of(
                        edge("NEW", "ADD_FRIEND", "FOLLOWING"),
                        // 同一 (NEW, ADD_FRIEND) 配了第二条 -> 必须拦截
                        edge("NEW", "ADD_FRIEND", "LOST"),
                        edge("FOLLOWING", "DELETE_FRIEND", "LOST")));
    }

    /** 脏配置: 含从初始态不可达的孤立节点。 */
    public static PublishVersionRequest unreachableNode() {
        return new PublishVersionRequest(FLOW_CODE, "tester", "孤立节点",
                List.of(
                        state("NEW", "新线索", "INITIAL"),
                        state("FOLLOWING", "跟进中", "INTERMEDIATE"),
                        state("LOST", "已流失", "TERMINAL"),
                        // ORPHAN 没有任何入边, 从 NEW 不可达
                        state("ORPHAN", "孤立态", "INTERMEDIATE")),
                List.of(
                        edge("NEW", "ADD_FRIEND", "FOLLOWING"),
                        edge("FOLLOWING", "DELETE_FRIEND", "LOST")));
    }

    /** 脏配置: 终态配置了出边(非法回退) + 目标状态悬挂引用。 */
    public static PublishVersionRequest terminalRollbackAndDangling() {
        return new PublishVersionRequest(FLOW_CODE, "tester", "终态回退/悬挂",
                List.of(
                        state("NEW", "新线索", "INITIAL"),
                        state("FOLLOWING", "跟进中", "INTERMEDIATE"),
                        state("LOST", "已流失", "TERMINAL")),
                List.of(
                        edge("NEW", "ADD_FRIEND", "FOLLOWING"),
                        edge("FOLLOWING", "DELETE_FRIEND", "LOST"),
                        // 终态出边 -> 拦截; 且目标 GHOST 未声明 -> 悬挂
                        edge("LOST", "ADD_FRIEND", "GHOST")));
    }

    /** 脏配置: 非法 SpEL 条件。 */
    public static PublishVersionRequest invalidSpel() {
        return new PublishVersionRequest(FLOW_CODE, "tester", "非法SpEL",
                List.of(
                        state("NEW", "新线索", "INITIAL"),
                        state("FOLLOWING", "跟进中", "INTERMEDIATE")),
                List.of(
                        condEdge("NEW", "ADD_FRIEND", "FOLLOWING", "channel ==== 'WECHAT'")));
    }
}
