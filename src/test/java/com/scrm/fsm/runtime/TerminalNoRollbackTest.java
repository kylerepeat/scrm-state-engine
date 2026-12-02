package com.scrm.fsm.runtime;

import com.scrm.fsm.AbstractPgIntegrationTest;
import com.scrm.fsm.domain.RejectReason;
import com.scrm.fsm.engine.TransitionResult;
import com.scrm.fsm.service.FlowConfigService;
import com.scrm.fsm.service.StateMachineService;
import com.scrm.fsm.support.TestFixtures;
import com.scrm.fsm.web.dto.CreateInstanceRequest;
import com.scrm.fsm.web.dto.TriggerEventRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 终态防护: 进入 WON/LOST 后任何事件都不得使其离开终态(非法回退)。 */
class TerminalNoRollbackTest extends AbstractPgIntegrationTest {

    @Autowired
    private FlowConfigService configService;
    @Autowired
    private StateMachineService stateMachine;

    @BeforeEach
    void clean() {
        truncateAll();
    }

    private TriggerEventRequest event(String id, String code, String time) {
        return new TriggerEventRequest(id, code, LocalDateTime.parse(time), Map.of());
    }

    @Test
    @DisplayName("进入 LOST 终态后, 后续任何事件都被拒绝且状态不变")
    void terminalStateRejectsAllFurtherEvents() {
        configService.publishNewVersion(TestFixtures.validV1());
        String id = "lead-terminal";
        stateMachine.createInstance(new CreateInstanceRequest(id, TestFixtures.FLOW_CODE, "LEAD", null));
        stateMachine.trigger(id, event("e1", "ADD_FRIEND", "2026-12-03T10:00:00"));
        TransitionResult lost = stateMachine.trigger(id,
                event("e2", "DELETE_FRIEND", "2026-12-03T10:03:00"));
        assertThat(lost.toState()).isEqualTo("LOST");

        // 终态上的跟进事件: 语义为终态不可回退
        TransitionResult follow = stateMachine.trigger(id,
                event("e3", "FOLLOW_UP", "2026-12-03T10:10:00"));
        assertThat(follow.accepted()).isFalse();
        assertThat(follow.rejectReason()).isEqualTo(RejectReason.TERMINAL_NO_ROLLBACK);
        assertThat(follow.toState()).isEqualTo("LOST");

        // 即使伪造一个更晚时间的加好友, 也无法离开终态
        TransitionResult add = stateMachine.trigger(id,
                event("e4", "ADD_FRIEND", "2026-12-03T11:00:00"));
        assertThat(add.accepted()).isFalse();
        assertThat(add.toState()).isEqualTo("LOST");

        String current = jdbc.queryForObject(
                "select current_state from state_instance where id = ?", String.class, id);
        assertThat(current).isEqualTo("LOST");
    }

    @Test
    @DisplayName("WON 成交终态同样不可回退")
    void wonTerminalIsImmutable() {
        configService.publishNewVersion(TestFixtures.validV1());
        String id = "lead-won";
        stateMachine.createInstance(new CreateInstanceRequest(id, TestFixtures.FLOW_CODE, "LEAD", null));
        stateMachine.trigger(id, event("w1", "ADD_FRIEND", "2026-12-03T10:00:00"));
        TransitionResult won = stateMachine.trigger(id,
                event("w2", "CONVERT_DEAL", "2026-12-03T10:05:00"));
        assertThat(won.toState()).isEqualTo("WON");

        TransitionResult retry = stateMachine.trigger(id,
                event("w3", "FOLLOW_UP", "2026-12-03T10:20:00"));
        assertThat(retry.accepted()).isFalse();
        assertThat(retry.rejectReason()).isEqualTo(RejectReason.TERMINAL_NO_ROLLBACK);
    }
}
