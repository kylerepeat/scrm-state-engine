package com.scrm.fsm.runtime;

import com.scrm.fsm.AbstractPgIntegrationTest;
import com.scrm.fsm.domain.RejectReason;
import com.scrm.fsm.engine.TransitionResult;
import com.scrm.fsm.service.FlowConfigService;
import com.scrm.fsm.service.StateMachineService;
import com.scrm.fsm.web.dto.CreateInstanceRequest;
import com.scrm.fsm.web.dto.PublishVersionRequest;
import com.scrm.fsm.web.dto.TriggerEventRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static com.scrm.fsm.support.TestFixtures.condEdge;
import static com.scrm.fsm.support.TestFixtures.edge;
import static com.scrm.fsm.support.TestFixtures.state;
import static org.assertj.core.api.Assertions.assertThat;

/** 白名单与可选条件测试: 未配置组合一律拒绝; SpEL 条件按 payload 求值决定放行。 */
class WhitelistAndConditionTest extends AbstractPgIntegrationTest {

    @Autowired
    private FlowConfigService configService;
    @Autowired
    private StateMachineService stateMachine;

    @BeforeEach
    void clean() {
        truncateAll();
    }

    private TriggerEventRequest event(String id, String code, String time, Map<String, Object> payload) {
        return new TriggerEventRequest(id, code, LocalDateTime.parse(time), payload);
    }

    private PublishVersionRequest conditionalConfig() {
        // NEW --ADD_FRIEND(条件 channel=='WECHAT')--> FOLLOWING
        // FOLLOWING --DELETE_FRIEND--> LOST
        return new PublishVersionRequest("COND_FLOW", "tester", "条件流转",
                List.of(
                        state("NEW", "新线索", "INITIAL"),
                        state("FOLLOWING", "跟进中", "INTERMEDIATE"),
                        state("LOST", "已流失", "TERMINAL")),
                List.of(
                        condEdge("NEW", "ADD_FRIEND", "FOLLOWING", "channel == 'WECHAT'"),
                        edge("FOLLOWING", "DELETE_FRIEND", "LOST")));
    }

    @Test
    @DisplayName("白名单未配置的(状态,事件)组合被拒绝")
    void unconfiguredCombinationRejected() {
        configService.publishNewVersion(conditionalConfig());
        String id = "c1";
        stateMachine.createInstance(new CreateInstanceRequest(id, "COND_FLOW", "LEAD", null));

        // NEW 状态下没有 DELETE_FRIEND 出边
        TransitionResult r = stateMachine.trigger(id,
                event("x1", "DELETE_FRIEND", "2026-12-03T10:00:00", Map.of()));
        assertThat(r.accepted()).isFalse();
        assertThat(r.rejectReason()).isEqualTo(RejectReason.NO_WHITELIST_MATCH);
    }

    @Test
    @DisplayName("SpEL 条件满足则放行, 不满足则 CONDITION_NOT_MATCHED 拒绝")
    void conditionGatesTransition() {
        configService.publishNewVersion(conditionalConfig());
        String id = "c2";
        stateMachine.createInstance(new CreateInstanceRequest(id, "COND_FLOW", "LEAD", null));

        // 条件不满足: channel != WECHAT
        TransitionResult blocked = stateMachine.trigger(id,
                event("y1", "ADD_FRIEND", "2026-12-03T10:00:00", Map.of("channel", "PHONE")));
        assertThat(blocked.accepted()).isFalse();
        assertThat(blocked.rejectReason()).isEqualTo(RejectReason.CONDITION_NOT_MATCHED);
        assertThat(stateMachine.getInstance(id).orElseThrow().getCurrentState()).isEqualTo("NEW");

        // 条件满足: channel == WECHAT
        TransitionResult pass = stateMachine.trigger(id,
                event("y2", "ADD_FRIEND", "2026-12-03T10:05:00", Map.of("channel", "WECHAT")));
        assertThat(pass.accepted()).isTrue();
        assertThat(pass.toState()).isEqualTo("FOLLOWING");
    }

    @Test
    @DisplayName("无条件出边(conditionExpr 为空)始终放行")
    void blankConditionAlwaysPasses() {
        configService.publishNewVersion(conditionalConfig());
        String id = "c3";
        stateMachine.createInstance(new CreateInstanceRequest(id, "COND_FLOW", "LEAD", null));
        stateMachine.trigger(id,
                event("z1", "ADD_FRIEND", "2026-12-03T10:00:00", Map.of("channel", "WECHAT")));

        // DELETE_FRIEND 无条件, payload 给空也放行
        TransitionResult r = stateMachine.trigger(id,
                event("z2", "DELETE_FRIEND", "2026-12-03T10:10:00", Map.of()));
        assertThat(r.accepted()).isTrue();
        assertThat(r.toState()).isEqualTo("LOST");
    }
}
