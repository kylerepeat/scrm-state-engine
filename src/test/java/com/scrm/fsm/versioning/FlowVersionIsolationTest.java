package com.scrm.fsm.versioning;

import com.scrm.fsm.AbstractPgIntegrationTest;
import com.scrm.fsm.domain.RejectReason;
import com.scrm.fsm.domain.StateInstance;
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

/**
 * 版本隔离测试: 发布 v1 -> 用 v1 起实例 -> 发布 v2, 验证:
 * 旧实例的 flow_version_id 不变且仍按 v1 规则流转; 新实例自动走 v2。
 */
class FlowVersionIsolationTest extends AbstractPgIntegrationTest {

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
    @DisplayName("v1 实例在 v2 发布后仍锁定并按 v1 规则运行")
    void oldInstanceStaysOnV1AfterV2Published() {
        int v1 = configService.publishNewVersion(TestFixtures.validV1());
        int v2 = configService.publishNewVersion(TestFixtures.validV2());
        assertThat(v1).isEqualTo(1);
        assertThat(v2).isEqualTo(2);

        // 老实例在 v1 发布后、v2 已存在的情况下创建(不显式指定版本, 但这里手动锁定 v1 模拟历史实例)
        StateInstance old = stateMachine.createInstance(
                new CreateInstanceRequest("inst-old", TestFixtures.FLOW_CODE, "LEAD", v1));
        Long oldVersionId = old.getFlowVersionId();

        // 新实例不显式指定版本 -> 自动取最新 v2
        StateInstance newest = stateMachine.createInstance(
                new CreateInstanceRequest("inst-new", TestFixtures.FLOW_CODE, "LEAD", null));

        assertThat(old.getCurrentState()).isEqualTo("NEW");
        assertThat(newest.getCurrentState()).isEqualTo("NEW");
        // 两个实例锁定的版本不同
        assertThat(newest.getFlowVersionId()).isNotEqualTo(oldVersionId);

        // 老实例加好友 -> FOLLOWING
        TransitionResult r1 = stateMachine.trigger("inst-old",
                event("e-old-1", "ADD_FRIEND", "2026-12-03T10:00:00"));
        assertThat(r1.accepted()).isTrue();
        assertThat(r1.toState()).isEqualTo("FOLLOWING");

        // v2 才有的 RISK_LOST 事件, 在老实例(v1)上必须被白名单拒绝
        TransitionResult rejectedOnV1 = stateMachine.trigger("inst-old",
                event("e-old-2", "RISK_LOST", "2026-12-03T10:05:00"));
        assertThat(rejectedOnV1.accepted()).isFalse();
        assertThat(rejectedOnV1.rejectReason()).isEqualTo(RejectReason.NO_WHITELIST_MATCH);
        assertThat(rejectedOnV1.toState()).isEqualTo("FOLLOWING");

        // 老实例版本快照未被任何操作改变
        StateInstance oldReloaded = stateMachine.getInstance("inst-old").orElseThrow();
        assertThat(oldReloaded.getFlowVersionId()).isEqualTo(oldVersionId);

        // 新实例(v2)可以使用 RISK_LOST 进入 v2 新增的 RECOVERING
        stateMachine.trigger("inst-new",
                event("e-new-1", "ADD_FRIEND", "2026-12-03T10:00:00"));
        TransitionResult v2Only = stateMachine.trigger("inst-new",
                event("e-new-2", "RISK_LOST", "2026-12-03T10:05:00"));
        assertThat(v2Only.accepted()).isTrue();
        assertThat(v2Only.toState()).isEqualTo("RECOVERING");
    }

    @Test
    @DisplayName("新版本号递增且旧版本记录保留, 不被原地覆盖")
    void versionsAreAppendOnly() {
        configService.publishNewVersion(TestFixtures.validV1());
        configService.publishNewVersion(TestFixtures.validV2());

        Integer versions = jdbc.queryForObject(
                "select count(*) from flow_version where flow_id = "
                        + "(select id from flow_definition where flow_code = ?)",
                Integer.class, TestFixtures.FLOW_CODE);
        assertThat(versions).isEqualTo(2);

        // v1 的出边数量保持 4 条, 未被 v2 覆盖
        Integer v1Edges = jdbc.queryForObject(
                "select count(*) from flow_transition t join flow_version v on t.flow_version_id = v.id "
                        + "where v.version = 1 and v.flow_id = "
                        + "(select id from flow_definition where flow_code = ?)",
                Integer.class, TestFixtures.FLOW_CODE);
        assertThat(v1Edges).isEqualTo(4);
    }
}
