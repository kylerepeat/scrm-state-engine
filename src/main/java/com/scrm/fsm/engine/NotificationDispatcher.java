package com.scrm.fsm.engine;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 通知分发器: 保证下游通知只在状态机事务提交后触发, 且异步执行不占用事务。
 *
 * <p>两层保障:
 * <ol>
 *   <li>{@link TransactionSynchronization#afterCommit()} —— 事务回滚则绝不发通知</li>
 *   <li>独立线程池异步执行 —— 欢迎语等耗时动作不阻塞触发接口</li>
 * </ol>
 * 通过 fsm.notify.async=false 可切为提交后同步(便于确定性测试)。
 */
@Component
public class NotificationDispatcher {

    private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);

    private final StateChangeNotifier notifier;
    private final boolean async;
    private final Executor executor;

    public NotificationDispatcher(StateChangeNotifier notifier,
                                  @Value("${fsm.notify.async:true}") boolean async) {
        this.notifier = notifier;
        this.async = async;
        AtomicInteger seq = new AtomicInteger();
        this.executor = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "fsm-notify-" + seq.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
    }

    /** 在状态机事务内调用: 注册一个"提交后"回调, 而非立即执行。 */
    public void dispatchAfterCommit(String instanceId, String eventId, String eventCode,
                                   String fromState, String toState) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            // 无事务上下文(理论上不会发生), 直接异步兜底
            doDispatch(instanceId, eventId, eventCode, fromState, toState);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                doDispatch(instanceId, eventId, eventCode, fromState, toState);
            }
        });
    }

    private void doDispatch(String instanceId, String eventId, String eventCode,
                            String fromState, String toState) {
        if (async) {
            executor.execute(() -> safeNotify(instanceId, eventId, eventCode, fromState, toState));
        } else {
            safeNotify(instanceId, eventId, eventCode, fromState, toState);
        }
    }

    private void safeNotify(String instanceId, String eventId, String eventCode,
                            String fromState, String toState) {
        try {
            notifier.onStateChanged(instanceId, eventId, eventCode, fromState, toState);
        } catch (Exception ex) {
            // 下游失败不影响状态机; outbox 仍在, 可由补偿任务重投
            log.error("状态变更通知执行失败 instance={} event={} -> {} (outbox 可补偿)",
                    instanceId, eventId, toState, ex);
        }
    }
}
