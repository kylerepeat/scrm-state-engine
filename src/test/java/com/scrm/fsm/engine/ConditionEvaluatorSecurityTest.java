package com.scrm.fsm.engine;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SpEL 安全沙箱测试: 后台配置的条件表达式不得突破数据读取边界,
 * 类型引用 / 构造器 / Bean 引用等注入手法必须被拒绝。
 */
class ConditionEvaluatorSecurityTest {

    private final ConditionEvaluator evaluator = new ConditionEvaluator();
    private final Map<String, Object> payload = Map.of("channel", "WECHAT", "amount", 100);

    @Test
    @DisplayName("正常数据比较表达式可求值")
    void benignExpressionWorks() {
        assertThat(evaluator.evaluate("channel == 'WECHAT'", payload)).isTrue();
        assertThat(evaluator.evaluate("amount > 50", payload)).isTrue();
        assertThat(evaluator.evaluate("channel == 'PHONE'", payload)).isFalse();
    }

    @Test
    @DisplayName("T(...) 类型引用被拒绝")
    void typeReferenceBlocked() {
        assertThatThrownBy(() ->
                evaluator.evaluate("T(java.lang.Runtime).getRuntime() != null", payload))
                .isInstanceOf(InvalidConditionException.class);
    }

    @Test
    @DisplayName("new 构造器调用被拒绝(构造器解析器为空)")
    void constructorBlocked() {
        assertThatThrownBy(() ->
                evaluator.evaluate("new java.lang.ProcessBuilder('id') != null", payload))
                .isInstanceOf(InvalidConditionException.class);
    }

    @Test
    @DisplayName("@bean 容器引用被拒绝")
    void beanReferenceBlocked() {
        assertThatThrownBy(() -> evaluator.evaluate("@dataSource != null", payload))
                .isInstanceOf(InvalidConditionException.class);
    }

    @Test
    @DisplayName("缺失键的表达式安全返回 false 而非抛事务异常")
    void missingKeyReturnsFalse() {
        assertThat(evaluator.evaluate("notExistKey == 'x'", payload)).isFalse();
    }
}
