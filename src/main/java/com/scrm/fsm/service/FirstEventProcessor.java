package com.scrm.fsm.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scrm.fsm.domain.FlowState;
import com.scrm.fsm.domain.FlowTransition;
import com.scrm.fsm.domain.RejectReason;
import com.scrm.fsm.domain.StateAuditLog;
import com.scrm.fsm.domain.StateInstance;
import com.scrm.fsm.domain.StateOutbox;
import com.scrm.fsm.domain.StateType;
import com.scrm.fsm.engine.ConditionEvaluator;
import com.scrm.fsm.engine.NotificationDispatcher;
import com.scrm.fsm.engine.TransitionResult;
import com.scrm.fsm.repo.AuditLogRepository;
import com.scrm.fsm.repo.FlowConfigRepository;
import com.scrm.fsm.repo.InstanceEventRepository;
import com.scrm.fsm.repo.OutboxRepository;
import com.scrm.fsm.repo.StateInstanceRepository;
import com.scrm.fsm.web.dto.TriggerEventRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 首事件处理(独立 Bean, 保证 {@link Transactional} 经过 Spring 代理生效)。
 *
 * <p>本类的 {@link #process} 运行在单个数据库事务内: 判定 -> 原子条件更新 ->
 * 回填事件结论 -> 审计 -> outbox 要么全部成功要么全部回滚。通知通过
 * {@link NotificationDispatcher} 注册 afterCommit 回调, 提交后才异步触发。
 */
@Service
public class FirstEventProcessor {

    private final FlowConfigRepository configRepo;
    private final StateInstanceRepository instanceRepo;
    private final InstanceEventRepository eventRepo;
    private final AuditLogRepository auditRepo;
    private final OutboxRepository outboxRepo;
    private final ConditionEvaluator conditionEvaluator;
    private final NotificationDispatcher dispatcher;
    private final ObjectMapper objectMapper;

    public FirstEventProcessor(FlowConfigRepository configRepo,
                               StateInstanceRepository instanceRepo,
                               InstanceEventRepository eventRepo,
                               AuditLogRepository auditRepo,
                               OutboxRepository outboxRepo,
                               ConditionEvaluator conditionEvaluator,
                               NotificationDispatcher dispatcher,
                               ObjectMapper objectMapper) {
        this.configRepo = configRepo;
        this.instanceRepo = instanceRepo;
        this.eventRepo = eventRepo;
        this.auditRepo = auditRepo;
        this.outboxRepo = outboxRepo;
        this.conditionEvaluator = conditionEvaluator;
        this.dispatcher = dispatcher;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public TransitionResult process(StateInstance instance, TriggerEventRequest req) {
        String instanceId = instance.getId();
        String currentState = instance.getCurrentState();
        long currentVersion = instance.getLockVersion();
        LocalDateTime eventTime = req.eventTime();
        String payloadJson = toJson(req.payload());

        // ---- 防线 2: 过期乱序 ----
        if (instance.getLastEventTime() != null && eventTime.isBefore(instance.getLastEventTime())) {
            return reject(instance, req, currentState, RejectReason.STALE_OUT_OF_ORDER,
                    "事件时间 " + eventTime + " 早于已记录时间 " + instance.getLastEventTime(), payloadJson);
        }

        // ---- 防线 3: 白名单匹配(终态无出边, 回退在此被挡) ----
        List<FlowTransition> edges = configRepo.findTransitions(instance.getFlowVersionId());
        Optional<FlowTransition> edge = edges.stream()
                .filter(t -> t.getSourceState().equals(currentState)
                        && t.getEventCode().equals(req.eventCode()))
                .findFirst();
        if (edge.isEmpty()) {
            RejectReason reason = isTerminal(instance.getFlowVersionId(), currentState)
                    ? RejectReason.TERMINAL_NO_ROLLBACK : RejectReason.NO_WHITELIST_MATCH;
            return reject(instance, req, currentState, reason,
                    "状态[" + currentState + "]下事件[" + req.eventCode() + "]无白名单出边", payloadJson);
        }

        // ---- 防线 4: 可选条件 ----
        FlowTransition target = edge.get();
        if (!conditionEvaluator.evaluate(target.getConditionExpr(), req.payload())) {
            return reject(instance, req, currentState, RejectReason.CONDITION_NOT_MATCHED,
                    "条件未满足: " + target.getConditionExpr(), payloadJson);
        }

        // ---- 防线 5: 原子条件更新(状态 + 乐观锁版本 + 事件时间) ----
        int rows = instanceRepo.atomicTransit(instanceId, currentState, currentVersion,
                target.getTargetState(), eventTime, req.eventId());
        if (rows == 0) {
            return reject(instance, req, currentState, RejectReason.CONCURRENT_VERSION_CONFLICT,
                    "原子条件更新0行: 状态/乐观锁版本/事件时间冲突", payloadJson);
        }

        long newVersion = currentVersion + 1;
        eventRepo.updateOutcome(instanceId, req.eventId(), true, "ACCEPTED", null,
                currentState, target.getTargetState());
        writeAudit(instance, req, currentState, target.getTargetState(), "ACCEPTED", null,
                "白名单命中并原子更新成功, lockVersion " + currentVersion + "->" + newVersion);
        writeOutbox(instance, req, currentState, target.getTargetState(), payloadJson);
        // 仅注册提交后回调, 不在事务内执行耗时通知
        dispatcher.dispatchAfterCommit(instanceId, req.eventId(), req.eventCode(),
                currentState, target.getTargetState());

        return TransitionResult.accepted(currentState, target.getTargetState(), newVersion, eventTime);
    }

    private TransitionResult reject(StateInstance instance, TriggerEventRequest req, String state,
                                    RejectReason reason, String detail, String payloadJson) {
        eventRepo.updateOutcome(instance.getId(), req.eventId(), false, "REJECTED",
                reason.name(), state, state);
        writeAudit(instance, req, state, state, "REJECTED", reason.name(), detail);
        StateInstance fresh = instanceRepo.findById(instance.getId()).orElse(instance);
        return TransitionResult.rejected(state, reason, fresh.getLockVersion(), fresh.getLastEventTime());
    }

    private boolean isTerminal(long flowVersionId, String stateCode) {
        return configRepo.findStates(flowVersionId).stream()
                .anyMatch(s -> s.getStateCode().equals(stateCode) && s.getStateType() == StateType.TERMINAL);
    }

    private void writeAudit(StateInstance instance, TriggerEventRequest req, String from, String to,
                            String result, String rejectReason, String detail) {
        StateAuditLog a = new StateAuditLog();
        a.setInstanceId(instance.getId());
        a.setFlowVersionId(instance.getFlowVersionId());
        a.setEventId(req.eventId());
        a.setEventCode(req.eventCode());
        a.setEventTime(req.eventTime());
        a.setFromState(from);
        a.setToState(to);
        a.setActionResult(result);
        a.setRejectReason(rejectReason);
        a.setDetail(detail);
        auditRepo.insert(a);
    }

    private void writeOutbox(StateInstance instance, TriggerEventRequest req, String from, String to,
                             String payloadJson) {
        StateOutbox o = new StateOutbox();
        o.setInstanceId(instance.getId());
        o.setFlowVersionId(instance.getFlowVersionId());
        o.setEventId(req.eventId());
        o.setEventCode(req.eventCode());
        o.setFromState(from);
        o.setToState(to);
        o.setPayload(payloadJson);
        outboxRepo.insert(o);
    }

    private String toJson(Map<String, Object> payload) {
        if (payload == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            return String.valueOf(payload);
        }
    }
}
