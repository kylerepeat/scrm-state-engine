package com.scrm.fsm.service;

import com.scrm.fsm.domain.FlowDefinition;
import com.scrm.fsm.domain.FlowState;
import com.scrm.fsm.domain.FlowVersion;
import com.scrm.fsm.domain.InstanceEvent;
import com.scrm.fsm.domain.RejectReason;
import com.scrm.fsm.domain.StateInstance;
import com.scrm.fsm.domain.StateType;
import com.scrm.fsm.engine.TransitionResult;
import com.scrm.fsm.repo.FlowConfigRepository;
import com.scrm.fsm.repo.FlowDefinitionRepository;
import com.scrm.fsm.repo.StateInstanceRepository;
import com.scrm.fsm.web.dto.CreateInstanceRequest;
import com.scrm.fsm.web.dto.TriggerEventRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * 状态机门面: 负责实例生命周期与触发编排(幂等判定 + 委托首事件处理器)。
 *
 * <p>事务边界刻意拆分:
 * <ul>
 *   <li>{@link IdempotencyService} 用 REQUIRES_NEW 独立事务登记/查重事件</li>
 *   <li>{@link FirstEventProcessor} 用独立 Bean 的代理事务做状态更新+审计+outbox</li>
 * </ul>
 * 因此本门面的 {@link #trigger} 自身不加事务, 避免自调用导致事务注解失效。
 */
@Service
public class StateMachineService {

    private final FlowDefinitionRepository flowRepo;
    private final FlowConfigRepository configRepo;
    private final StateInstanceRepository instanceRepo;
    private final IdempotencyService idempotency;
    private final FirstEventProcessor firstEventProcessor;
    private final ObjectMapper objectMapper;

    public StateMachineService(FlowDefinitionRepository flowRepo,
                               FlowConfigRepository configRepo,
                               StateInstanceRepository instanceRepo,
                               IdempotencyService idempotency,
                               FirstEventProcessor firstEventProcessor,
                               ObjectMapper objectMapper) {
        this.flowRepo = flowRepo;
        this.configRepo = configRepo;
        this.instanceRepo = instanceRepo;
        this.idempotency = idempotency;
        this.firstEventProcessor = firstEventProcessor;
        this.objectMapper = objectMapper;
    }

    // ============================ 实例生命周期 ============================

    /**
     * 创建实例并锁定一个已发布版本(显式指定或取最新)。版本快照终身不变,
     * 这是"老实例按旧版跑、新实例走新版"的根。
     */
    @Transactional
    public StateInstance createInstance(CreateInstanceRequest req) {
        FlowDefinition flow = flowRepo.findByCode(req.flowCode())
                .orElseThrow(() -> new IllegalArgumentException("流程不存在: " + req.flowCode()));

        FlowVersion version;
        if (req.explicitVersion() != null) {
            version = configRepo.findVersion(flow.getId(), req.explicitVersion())
                    .filter(v -> "PUBLISHED".equals(v.getStatus()))
                    .orElseThrow(() -> new IllegalArgumentException(
                            "流程[" + req.flowCode() + "]不存在已发布版本 v" + req.explicitVersion()));
        } else {
            version = configRepo.findLatestPublished(flow.getId())
                    .orElseThrow(() -> new IllegalStateException(
                            "流程[" + req.flowCode() + "]尚无已发布版本, 无法创建实例"));
        }

        String initialState = configRepo.findStates(version.getId()).stream()
                .filter(s -> s.getStateType() == StateType.INITIAL)
                .map(FlowState::getStateCode)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("版本 v" + version.getVersion() + "缺少初始态"));

        StateInstance instance = new StateInstance();
        instance.setId(req.instanceId());
        instance.setFlowId(flow.getId());
        instance.setFlowVersionId(version.getId());
        instance.setBizType(req.bizType());
        instance.setCurrentState(initialState);
        instance.setLockVersion(0L);
        instanceRepo.insert(instance);
        return instance;
    }

    public Optional<StateInstance> getInstance(String instanceId) {
        return instanceRepo.findById(instanceId);
    }

    // ============================ 触发流转 ============================

    public TransitionResult trigger(String instanceId, TriggerEventRequest req) {
        StateInstance instance = instanceRepo.findById(instanceId)
                .orElseThrow(() -> new IllegalArgumentException("实例不存在: " + instanceId));

        // 防线 1: 幂等。重复回调直接返回首次原始结果, 不重复触发任何下游
        Optional<InstanceEvent> existed = idempotency.findProcessed(instanceId, req.eventId());
        if (existed.isPresent()) {
            return toResultFromHistory(existed.get(), instance);
        }

        // 独立事务登记事件; 撞唯一键 = 并发重复投递
        InstanceEvent registered = buildEvent(instanceId, req);
        boolean firstTime = idempotency.tryRegister(registered);
        if (!firstTime) {
            InstanceEvent again = idempotency.findProcessed(instanceId, req.eventId())
                    .orElseThrow(() -> new IllegalStateException("幂等记录竞态异常"));
            return toResultFromHistory(again, instance);
        }

        // 首次事件: 代理事务内完成 乱序/白名单/条件/原子更新/审计/outbox
        return firstEventProcessor.process(instance, req);
    }

    // ============================ 辅助 ============================

    private InstanceEvent buildEvent(String instanceId, TriggerEventRequest req) {
        InstanceEvent e = new InstanceEvent();
        e.setInstanceId(instanceId);
        e.setEventId(req.eventId());
        e.setEventCode(req.eventCode());
        e.setEventTime(req.eventTime());
        e.setPayload(writeJson(req));
        e.setAccepted(false);
        e.setResultStatus("PROCESSING");
        return e;
    }

    private TransitionResult toResultFromHistory(InstanceEvent e, StateInstance instance) {
        TransitionResult original;
        if (e.isAccepted()) {
            original = TransitionResult.accepted(e.getFromState(), e.getToState(),
                    instance.getLockVersion(), instance.getLastEventTime());
        } else {
            RejectReason reason = e.getRejectReason() == null ? null
                    : RejectReason.valueOf(e.getRejectReason());
            original = TransitionResult.rejected(e.getFromState(), reason,
                    instance.getLockVersion(), instance.getLastEventTime());
        }
        return TransitionResult.duplicate(original);
    }

    private String writeJson(TriggerEventRequest req) {
        if (req.payload() == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(req.payload());
        } catch (Exception ex) {
            return String.valueOf(req.payload());
        }
    }
}
