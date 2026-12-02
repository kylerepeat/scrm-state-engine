package com.scrm.fsm.engine;

/**
 * 状态变更通知扩展点。实现可对接企微欢迎语、CRM 消息、数据同步等耗时下游。
 *
 * <p>关键约束: 实现不会在状态机数据库事务内被同步调用。状态机只在事务内写 outbox 表,
 * 事务成功提交后再由分发器异步触发本接口, 因此下游慢/失败都不会拖垮或回滚状态流转。
 * 生产上也可完全不依赖本接口, 直接由独立进程轮询/CDC 消费 state_outbox 表。
 */
public interface StateChangeNotifier {

    /**
     * @param instanceId 业务实例ID
     * @param eventId    触发本次变更的事件ID(幂等键的一部分, 下游可据此去重)
     * @param eventCode  事件编码
     * @param fromState  变更前状态
     * @param toState    变更后状态
     */
    void onStateChanged(String instanceId, String eventId, String eventCode,
                        String fromState, String toState);
}
