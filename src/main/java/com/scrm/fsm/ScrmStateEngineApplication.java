package com.scrm.fsm;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * SCRM 可配置显式有限状态机服务入口。
 *
 * <p>核心能力:
 * <ul>
 *   <li>流程/状态/流转规则后台动态配置, 显式白名单 + 静态校验 + 版本化发布</li>
 *   <li>运行时幂等、乱序拦截、乐观锁并发控制、全量审计、Outbox 解耦下游</li>
 * </ul>
 */
@EnableAsync
@SpringBootApplication
public class ScrmStateEngineApplication {

    public static void main(String[] args) {
        SpringApplication.run(ScrmStateEngineApplication.class, args);
    }
}
