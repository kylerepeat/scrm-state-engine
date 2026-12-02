package com.scrm.fsm.engine;

import org.springframework.expression.TypeLocator;
import org.springframework.expression.spel.SpelEvaluationException;
import org.springframework.expression.spel.SpelMessage;

/**
 * 禁用类型定位器: 在受限 SpEL 上下文中替换默认 TypeLocator,
 * 任何 {@code T(java.lang.Runtime)} 之类的类型引用都直接拒绝,
 * 从而阻断反射/静态方法等表达式注入路径。
 */
public class DisabledTypeLocator implements TypeLocator {

    @Override
    public Class<?> findType(String typeName) {
        throw new SpelEvaluationException(SpelMessage.TYPE_NOT_FOUND,
                "条件表达式禁止引用类型: " + typeName);
    }
}
