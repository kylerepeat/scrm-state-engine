package com.scrm.fsm.validation;

import com.scrm.fsm.AbstractPgIntegrationTest;
import com.scrm.fsm.service.ConfigValidationException;
import com.scrm.fsm.service.FlowConfigService;
import com.scrm.fsm.support.TestFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 静态校验测试: 缺初始态 / 重复出边 / 孤立节点 / 终态回退 / 悬挂引用 / 非法 SpEL
 * 都必须在发布前被拦截, 且不产生任何版本。
 */
class FlowValidationTest extends AbstractPgIntegrationTest {

    @Autowired
    private FlowConfigService configService;

    @BeforeEach
    void clean() {
        truncateAll();
    }

    @Test
    @DisplayName("合法配置发布成功, 版本号为 v1")
    void validConfigPublishesV1() {
        int version = configService.publishNewVersion(TestFixtures.validV1());
        assertThat(version).isEqualTo(1);
    }

    @Test
    @DisplayName("缺少 INITIAL 初始态被拦截")
    void missingInitialRejected() {
        List<String> errors = configService.dryValidate(TestFixtures.missingInitial());
        assertThat(errors).anyMatch(e -> e.contains("INITIAL"));
        assertThatThrownBy(() -> configService.publishNewVersion(TestFixtures.missingInitial()))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("INITIAL");
    }

    @Test
    @DisplayName("同状态同事件重复出边被拦截")
    void duplicateEdgeRejected() {
        List<String> errors = configService.dryValidate(TestFixtures.duplicateEdge());
        assertThat(errors).anyMatch(e -> e.contains("重复出边"));
        assertThatThrownBy(() -> configService.publishNewVersion(TestFixtures.duplicateEdge()))
                .isInstanceOf(ConfigValidationException.class);
    }

    @Test
    @DisplayName("不可达孤立节点被拦截")
    void unreachableNodeRejected() {
        List<String> errors = configService.dryValidate(TestFixtures.unreachableNode());
        assertThat(errors).anyMatch(e -> e.contains("孤立节点") && e.contains("ORPHAN"));
    }

    @Test
    @DisplayName("终态非法回退出边与悬挂引用同时被拦截")
    void terminalRollbackAndDanglingRejected() {
        List<String> errors = configService.dryValidate(TestFixtures.terminalRollbackAndDangling());
        assertThat(errors)
                .anyMatch(e -> e.contains("终态") && e.contains("LOST"))
                .anyMatch(e -> e.contains("悬挂") && e.contains("GHOST"));
    }

    @Test
    @DisplayName("非法 SpEL 条件被拦截")
    void invalidSpelRejected() {
        List<String> errors = configService.dryValidate(TestFixtures.invalidSpel());
        assertThat(errors).anyMatch(e -> e.contains("条件表达式非法"));
    }

    @Test
    @DisplayName("脏配置发布失败后不残留任何版本/节点/出边")
    void rejectedPublishLeavesNothing() {
        assertThatThrownBy(() -> configService.publishNewVersion(TestFixtures.duplicateEdge()))
                .isInstanceOf(ConfigValidationException.class);

        Integer versionCount = jdbc.queryForObject(
                "select count(*) from flow_version", Integer.class);
        Integer stateCount = jdbc.queryForObject("select count(*) from flow_state", Integer.class);
        Integer edgeCount = jdbc.queryForObject("select count(*) from flow_transition", Integer.class);
        assertThat(versionCount).isZero();
        assertThat(stateCount).isZero();
        assertThat(edgeCount).isZero();
    }
}
