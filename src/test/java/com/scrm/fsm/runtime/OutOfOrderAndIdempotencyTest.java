package com.scrm.fsm.runtime;

import com.scrm.fsm.AbstractPgIntegrationTest;
import com.scrm.fsm.domain.InstanceEvent;
import com.scrm.fsm.domain.RejectReason;
import com.scrm.fsm.domain.StateInstance;
import com.scrm.fsm.engine.TransitionResult;
import com.scrm.fsm.repo.InstanceEventRepository;
import com.scrm.fsm.service.FlowConfigService;
import com.scrm.fsm.service.StateMachineService;
import com.scrm.fsm.support.RecordingNotifierConfig;
import com.scrm.fsm.support.TestFixtures;
import com.scrm.fsm.web.dto.CreateInstanceRequest;
import com.scrm.fsm.web.dto.TriggerEventRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 乱序与幂等测试(企微回调最容易翻车的点):
 * 跟进中客户先到 10:03 删好友(进入 LOST 终态), 迟到的 10:02 加好友必须被拦、不得覆盖;
 * 同一 eventId 重放返回原始结果且不重复触发下游通知; 库中最终状态与审计流水严丝合缝。
 */
@Import(RecordingNotifierConfig.class)
class OutOfOrderAndIdempotencyTest extends AbstractPgIntegrationTest {

    @Autowired
    private FlowConfigService configService;
    @Autowired
    private StateMachineService stateMachine;
    @Autowired
    private InstanceEventRepository eventRepo;

    @BeforeEach
    void clean() {
        truncateAll();
        RecordingNotifierConfig.reset();
    }

    private TriggerEventRequest event(String id, String code, String time) {
        return new TriggerEventRequest(id, code, LocalDateTime.parse(time), Map.of());
    }

    private void seedFollowingInstance(String instanceId) {
        configService.publishNewVersion(TestFixtures.validV1());
        stateMachine.createInstance(
                new CreateInstanceRequest(instanceId, TestFixtures.FLOW_CODE, "LEAD", null));
        // 10:00 加好友 -> FOLLOWING
        TransitionResult r = stateMachine.trigger(instanceId,
                event("evt-1000", "ADD_FRIEND", "2026-12-03T10:00:00"));
        assertThat(r.accepted()).isTrue();
        assertThat(r.toState()).isEqualTo("FOLLOWING");
    }

    @Test
    @DisplayName("迟到的更早事件(10:02 加好友)不得覆盖 10:03 删好友形成的 LOST 终态")
    void staleEventAfterTerminalIsRejected() {
        String id = "lead-ooo";
        seedFollowingInstance(id);

        // 10:03 删好友 -> LOST 终态
        TransitionResult delete = stateMachine.trigger(id,
                event("evt-1003", "DELETE_FRIEND", "2026-12-03T10:03:00"));
        assertThat(delete.accepted()).isTrue();
        assertThat(delete.toState()).isEqualTo("LOST");

        // 10:02 加好友迟到(业务时间早于已记录的 10:03) -> 必须拦在乱序防线
        TransitionResult lateAdd = stateMachine.trigger(id,
                event("evt-1002-late", "ADD_FRIEND", "2026-12-03T10:02:00"));
        assertThat(lateAdd.accepted()).isFalse();
        assertThat(lateAdd.rejectReason()).isEqualTo(RejectReason.STALE_OUT_OF_ORDER);

        // 最终状态仍为 LOST, 乐观锁只在成功那次 +1 (0->1->2, 共两次成功)
        StateInstance finalInstance = stateMachine.getInstance(id).orElseThrow();
        assertThat(finalInstance.getCurrentState()).isEqualTo("LOST");
        assertThat(finalInstance.getLockVersion()).isEqualTo(2L);
        assertThat(finalInstance.getLastEventTime()).isEqualTo(LocalDateTime.parse("2026-12-03T10:03:00"));
    }

    @Test
    @DisplayName("同一 eventId 重放返回首次原始结果(duplicate=true), 且不重复触发下游通知")
    void duplicateEventIdIsIdempotentAndNotifiesOnce() {
        String id = "lead-idem";
        seedFollowingInstance(id);

        TriggerEventRequest first = event("evt-follow", "FOLLOW_UP", "2026-12-03T10:10:00");
        TransitionResult r1 = stateMachine.trigger(id, first);
        assertThat(r1.accepted()).isTrue();
        assertThat(r1.duplicate()).isFalse();

        // 完全相同的 eventId 重放(模拟企微回调重试)
        TransitionResult r2 = stateMachine.trigger(id,
                event("evt-follow", "FOLLOW_UP", "2026-12-03T10:10:00"));
        assertThat(r2.duplicate()).isTrue();
        assertThat(r2.accepted()).isTrue();
        assertThat(r2.resultStatus()).isEqualTo("DUPLICATE");
        assertThat(r2.fromState()).isEqualTo(r1.fromState());
        assertThat(r2.toState()).isEqualTo(r1.toState());

        // 第三次重放, 结果依然稳定
        TransitionResult r3 = stateMachine.trigger(id,
                event("evt-follow", "FOLLOW_UP", "2026-12-03T10:10:00"));
        assertThat(r3.duplicate()).isTrue();

        // 实例乐观锁只增加一次(重放不再产生状态更新)
        StateInstance instance = stateMachine.getInstance(id).orElseThrow();
        assertThat(instance.getLockVersion()).isEqualTo(2L); // ADD_FRIEND + FOLLOW_UP 各一次

        // 下游通知只对真正变更触发: ADD_FRIEND、FOLLOW_UP 各一次, 重放零新增
        List<String> notified = RecordingNotifierConfig.snapshot();
        assertThat(notified).containsExactly("evt-1000", "evt-follow");

        // 幂等表中该 eventId 只有一行, 且为 ACCEPTED 终态
        List<InstanceEvent> rows = eventRepo.findByIdempotentKey(id, "evt-follow").stream().toList();
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getResultStatus()).isEqualTo("ACCEPTED");
    }

    @Test
    @DisplayName("被拒事件重放仍返回首次拒绝结论, 且不会变成接受")
    void rejectedEventReplayStaysRejected() {
        String id = "lead-rej";
        seedFollowingInstance(id);

        TriggerEventRequest bad = event("evt-bad", "ADD_FRIEND", "2026-12-03T10:30:00");
        TransitionResult r1 = stateMachine.trigger(id, bad);
        // FOLLOWING 上没有 ADD_FRIEND 出边 -> 白名单拒绝
        assertThat(r1.accepted()).isFalse();
        assertThat(r1.rejectReason()).isEqualTo(RejectReason.NO_WHITELIST_MATCH);

        TransitionResult r2 = stateMachine.trigger(id, bad);
        assertThat(r2.duplicate()).isTrue();
        assertThat(r2.accepted()).isFalse();
        assertThat(r2.rejectReason()).isEqualTo(RejectReason.NO_WHITELIST_MATCH);

        // 被拒不产生 outbox / 通知
        List<String> notified = RecordingNotifierConfig.snapshot();
        assertThat(notified).containsExactly("evt-1000");
        Integer outboxCount = jdbc.queryForObject(
                "select count(*) from state_outbox where instance_id = ?", Integer.class, id);
        assertThat(outboxCount).isOne(); // 只有 ADD_FRIEND 成功那一次
    }

    @Test
    @DisplayName("审计流水与库中最终状态严丝合缝: 成功/被拒各有明确记录")
    void auditTrailMatchesFinalState() {
        String id = "lead-audit";
        seedFollowingInstance(id);

        stateMachine.trigger(id, event("evt-del", "DELETE_FRIEND", "2026-12-03T10:03:00"));
        stateMachine.trigger(id, event("evt-late", "ADD_FRIEND", "2026-12-03T10:02:00"));

        List<Map<String, Object>> audits = jdbc.queryForList(
                "select event_id, action_result, reject_reason, from_state, to_state "
                        + "from state_audit_log where instance_id = ? order by id", id);

        // 共 3 条: seed 内 10:00 ADD_FRIEND(成功), 10:03 DELETE_FRIEND(成功), 10:02 迟到 ADD(被拒)
        assertThat(audits).hasSize(3);
        // 逐条核对关键流水
        assertThat(audits.get(0).get("action_result")).isEqualTo("ACCEPTED");      // 10:00 ADD
        assertThat(audits.get(0).get("to_state")).isEqualTo("FOLLOWING");
        assertThat(audits.get(1).get("action_result")).isEqualTo("ACCEPTED");      // 10:03 DELETE
        assertThat(audits.get(1).get("to_state")).isEqualTo("LOST");
        assertThat(audits.get(2).get("action_result")).isEqualTo("REJECTED");     // 10:02 迟到
        assertThat(audits.get(2).get("reject_reason")).isEqualTo("STALE_OUT_OF_ORDER");
        assertThat(audits.get(2).get("to_state")).isEqualTo("LOST");

        // 终态实例与审计结论一致
        Map<String, Object> inst = jdbc.queryForMap(
                "select current_state, lock_version from state_instance where id = ?", id);
        assertThat(inst.get("current_state")).isEqualTo("LOST");
        assertThat(((Number) inst.get("lock_version")).longValue()).isEqualTo(2L);
    }
}
