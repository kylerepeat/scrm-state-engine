package com.scrm.fsm.support;

import com.scrm.fsm.engine.StateChangeNotifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 测试专用通知探针: 替换默认日志通知器, 记录每次状态变更通知。
 * 用于断言"同一 eventId 重放不会重复触发下游通知", 以及 outbox 与通知次数一致。
 */
@TestConfiguration
public class RecordingNotifierConfig {

    /** 记录被通知到的 eventId 列表(线程安全, 支持并发用例)。 */
    public static final List<String> NOTIFIED_EVENT_IDS = new CopyOnWriteArrayList<>();

    @Bean
    @Primary
    public StateChangeNotifier recordingNotifier() {
        return (instanceId, eventId, eventCode, fromState, toState) ->
                NOTIFIED_EVENT_IDS.add(eventId);
    }

    public static void reset() {
        NOTIFIED_EVENT_IDS.clear();
    }

    public static List<String> snapshot() {
        return Collections.unmodifiableList(new ArrayList<>(NOTIFIED_EVENT_IDS));
    }
}
