package com.scrm.fsm.runtime;

import com.scrm.fsm.AbstractPgIntegrationTest;
import com.scrm.fsm.domain.RejectReason;
import com.scrm.fsm.domain.StateInstance;
import com.scrm.fsm.engine.TransitionResult;
import com.scrm.fsm.service.FirstEventProcessor;
import com.scrm.fsm.service.FlowConfigService;
import com.scrm.fsm.service.StateMachineService;
import com.scrm.fsm.support.TestFixtures;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 乐观锁并发测试: 多线程持有<b>同一份过期快照</b>(相同 currentState + lockVersion)抢改同一行,
 * 数据库原子条件更新保证只有一个线程成功, 其余 lock_version 不匹配 -> CONCURRENT_VERSION_CONFLICT。
 *
 * <p>这里直接调用 {@link FirstEventProcessor} 并人为传入过期快照, 精确复现
 * "两个请求几乎同时读到同一版本、随后并发写回"的竞争窗口。
 */
class OptimisticConcurrencyTest extends AbstractPgIntegrationTest {

    @Autowired
    private FlowConfigService configService;
    @Autowired
    private StateMachineService stateMachine;
    @Autowired
    private FirstEventProcessor firstEventProcessor;

    @BeforeEach
    void clean() {
        truncateAll();
    }

    private PublishVersionRequest selfLoopConfig() {
        return new PublishVersionRequest(TestFixtures.FLOW_CODE, "tester", "并发自环",
                List.of(
                        TestFixtures.state("NEW", "新线索", "INITIAL"),
                        TestFixtures.state("FOLLOWING", "跟进中", "INTERMEDIATE"),
                        TestFixtures.state("LOST", "已流失", "TERMINAL")),
                List.of(
                        TestFixtures.edge("NEW", "ADD_FRIEND", "FOLLOWING"),
                        TestFixtures.edge("FOLLOWING", "FOLLOW_UP", "FOLLOWING"),
                        TestFixtures.edge("FOLLOWING", "DELETE_FRIEND", "LOST")));
    }

    @Test
    @DisplayName("并发抢改同一行: 仅一个线程成功, 其余乐观锁冲突, 版本号只增 1")
    void concurrentTransitsOnlyOneWins() throws Exception {
        configService.publishNewVersion(selfLoopConfig());
        String id = "lead-concurrent";
        stateMachine.createInstance(new CreateInstanceRequest(id, TestFixtures.FLOW_CODE, "LEAD", null));
        // 先正常进入 FOLLOWING, 此时 lock_version = 1
        stateMachine.trigger(id, new TriggerEventRequest("init", "ADD_FRIEND",
                LocalDateTime.parse("2026-12-03T09:00:00"), Map.of()));

        // 所有线程共享同一份过期快照(相同状态与 lockVersion=1)
        StateInstance staleSnapshot = stateMachine.getInstance(id).orElseThrow();
        assertThat(staleSnapshot.getLockVersion()).isEqualTo(1L);

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        AtomicInteger conflict = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            final int idx = i;
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    TriggerEventRequest req = new TriggerEventRequest(
                            "ce-" + idx, "FOLLOW_UP",
                            LocalDateTime.parse("2026-12-03T10:00:0" + idx), Map.of());
                    // 关键: 传入同一个过期快照, 制造对同一行的乐观锁竞争
                    TransitionResult result = firstEventProcessor.process(staleSnapshot, req);
                    if (result.accepted()) {
                        ok.incrementAndGet();
                    } else if (result.rejectReason() == RejectReason.CONCURRENT_VERSION_CONFLICT) {
                        conflict.incrementAndGet();
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }
        ready.await();
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(20, TimeUnit.SECONDS)).isTrue();

        assertThat(ok.get()).isEqualTo(1);
        assertThat(conflict.get()).isEqualTo(threads - 1);

        // 数据库最终只前进了一个版本, 没有脏写
        StateInstance after = stateMachine.getInstance(id).orElseThrow();
        assertThat(after.getLockVersion()).isEqualTo(2L);
        assertThat(after.getCurrentState()).isEqualTo("FOLLOWING");

        // 审计流水: 1 条并发成功 + 7 条并发冲突拒绝, 全部留痕
        Integer conflictAudits = jdbc.queryForObject(
                "select count(*) from state_audit_log where instance_id = ? "
                        + "and reject_reason = 'CONCURRENT_VERSION_CONFLICT'", Integer.class, id);
        assertThat(conflictAudits).isEqualTo(threads - 1);
    }
}
