package com.scrm.fsm.web;

import com.scrm.fsm.domain.StateAuditLog;
import com.scrm.fsm.domain.StateInstance;
import com.scrm.fsm.domain.StateOutbox;
import com.scrm.fsm.engine.TransitionResult;
import com.scrm.fsm.repo.AuditLogRepository;
import com.scrm.fsm.repo.OutboxRepository;
import com.scrm.fsm.service.StateMachineService;
import com.scrm.fsm.web.dto.CreateInstanceRequest;
import com.scrm.fsm.web.dto.TriggerEventRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 运行时侧接口: 创建实例、触发流转、查实例状态、审计流水、outbox。 */
@RestController
@RequestMapping("/api/instances")
public class StateMachineController {

    private final StateMachineService stateMachine;
    private final AuditLogRepository auditRepo;
    private final OutboxRepository outboxRepo;

    public StateMachineController(StateMachineService stateMachine,
                                  AuditLogRepository auditRepo,
                                  OutboxRepository outboxRepo) {
        this.stateMachine = stateMachine;
        this.auditRepo = auditRepo;
        this.outboxRepo = outboxRepo;
    }

    /** 创建实例, 锁定当前最新已发布版本(或显式版本)。 */
    @PostMapping
    public ApiResponse<StateInstance> create(@Valid @RequestBody CreateInstanceRequest req) {
        return ApiResponse.ok(stateMachine.createInstance(req));
    }

    @GetMapping("/{instanceId}")
    public ApiResponse<StateInstance> get(@PathVariable String instanceId) {
        return ApiResponse.ok(stateMachine.getInstance(instanceId)
                .orElseThrow(() -> new IllegalArgumentException("实例不存在: " + instanceId)));
    }

    /**
     * 触发流转。必须带 eventId(幂等) 与 eventTime(乱序判定)。
     * 重复 eventId 直接返回首次原始结果(duplicate=true)。
     */
    @PostMapping("/{instanceId}/events")
    public ApiResponse<TransitionResult> trigger(@PathVariable String instanceId,
                                                 @Valid @RequestBody TriggerEventRequest req) {
        return ApiResponse.ok(stateMachine.trigger(instanceId, req));
    }

    /** 审计流水: 每次触发(成功/被拒/重复语义)都可在此追溯。 */
    @GetMapping("/{instanceId}/audits")
    public ApiResponse<List<StateAuditLog>> audits(@PathVariable String instanceId) {
        return ApiResponse.ok(auditRepo.findByInstance(instanceId));
    }

    /** 该实例产生的 outbox(仅真正状态变更才会有记录)。 */
    @GetMapping("/{instanceId}/outbox")
    public ApiResponse<List<StateOutbox>> outbox(@PathVariable String instanceId) {
        return ApiResponse.ok(outboxRepo.findByInstance(instanceId));
    }

    /** 全局待投递 outbox, 供轮询投递器/运维查看。 */
    @GetMapping("/outbox/pending")
    public ApiResponse<List<StateOutbox>> pending(@RequestParam(defaultValue = "50") int limit) {
        return ApiResponse.ok(outboxRepo.findPending(Math.min(limit, 500)));
    }

    /** 手动标记 outbox 已投递(补偿任务用)。 */
    @PostMapping("/outbox/{id}/mark-processed")
    public ApiResponse<Map<String, Object>> markProcessed(@PathVariable long id) {
        int rows = outboxRepo.markProcessed(id);
        return ApiResponse.ok(Map.of("id", id, "updated", rows));
    }
}
