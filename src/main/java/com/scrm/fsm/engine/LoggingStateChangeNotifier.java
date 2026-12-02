package com.scrm.fsm.engine;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 默认通知实现: 仅记录日志。真实项目替换为调用企微欢迎语/CRM 的实现即可,
 * 或直接消费 state_outbox 表。保持无副作用, 便于测试。
 */
@Component
public class LoggingStateChangeNotifier implements StateChangeNotifier {

    private static final Logger log = LoggerFactory.getLogger(LoggingStateChangeNotifier.class);

    @Override
    public void onStateChanged(String instanceId, String eventId, String eventCode,
                               String fromState, String toState) {
        log.info("[状态变更通知] instance={} event={}({}) : {} -> {}",
                instanceId, eventCode, eventId, fromState, toState);
    }
}
