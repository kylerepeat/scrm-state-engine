package com.scrm.fsm.engine;

import org.springframework.context.expression.MapAccessor;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.Expression;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.SpelEvaluationException;
import org.springframework.expression.spel.SpelMessage;
import org.springframework.expression.spel.SpelParseException;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 流转条件 SpEL 求值器。
 *
 * <p>安全模型: 基于 {@link StandardEvaluationContext} 但做最小权限加固——
 * <ul>
 *   <li>{@link DisabledTypeLocator}: 拒绝一切 {@code T(...)} 类型引用, 封死反射/静态方法</li>
 *   <li>构造器解析器置空: 禁止 {@code new ...}</li>
 *   <li>Bean 解析器置空: 禁止 {@code @bean} 访问 Spring 容器</li>
 *   <li>方法解析器置空: 只允许属性导航与运算, 不允许调用任意方法</li>
 *   <li>注册 {@link MapAccessor}: payload(Map) 支持裸 key 访问, {@code channel == 'WECHAT'} 可用</li>
 * </ul>
 * 这样既保留直观的属性写法, 又把表达式能力收敛到纯数据读取与比较。
 */
@Component
public class ConditionEvaluator {

    private final ExpressionParser parser = new SpelExpressionParser();

    /** 校验表达式能否被解析(发布期静态检查用)。非法则抛出带定位信息的异常。 */
    public void assertParseable(String expr) {
        try {
            parser.parseExpression(expr);
        } catch (SpelParseException e) {
            throw new InvalidConditionException("非法条件表达式: " + expr, e);
        }
    }

    /**
     * 求值条件表达式。
     *
     * @return 表达式为 null/空白视为无条件 true; 否则求值并要求结果为 Boolean。
     */
    public boolean evaluate(String expr, Map<String, Object> payload) {
        if (expr == null || expr.isBlank()) {
            return true;
        }
        Expression expression;
        try {
            expression = parser.parseExpression(expr);
        } catch (SpelParseException e) {
            throw new InvalidConditionException("非法条件表达式: " + expr, e);
        }

        EvaluationContext ctx = buildSandbox(payload == null ? Map.of() : payload);
        try {
            Boolean value = expression.getValue(ctx, Boolean.class);
            return Boolean.TRUE.equals(value);
        } catch (SpelEvaluationException e) {
            SpelMessage code = e.getMessageCode();
            // 仅"数据层面"的缺失(属性/键/索引越界)才视为条件不满足;
            // 安全违规(T 类型引用 / 构造器 / Bean)不在此列, 落入下方异常分支直接拒绝执行。
            if (code == SpelMessage.PROPERTY_OR_FIELD_NOT_READABLE
                    || code == SpelMessage.PROPERTY_OR_FIELD_NOT_READABLE_ON_NULL
                    || code == SpelMessage.METHOD_NOT_FOUND
                    || code == SpelMessage.ARRAY_INDEX_OUT_OF_BOUNDS
                    || code == SpelMessage.COLLECTION_INDEX_OUT_OF_BOUNDS
                    || code == SpelMessage.CANNOT_INDEX_INTO_NULL_VALUE) {
                return false;
            }
            // TYPE_NOT_FOUND / CONSTRUCTOR_* / BEAN_* 等都属于越权, 抛出阻断
            throw new InvalidConditionException("条件表达式包含被禁止的能力: " + expr, e);
        }
    }

    private EvaluationContext buildSandbox(Object root) {
        StandardEvaluationContext ctx = new StandardEvaluationContext(root);
        // 危险能力全部关闭
        ctx.setTypeLocator(new DisabledTypeLocator());
        ctx.setConstructorResolvers(List.of());
        ctx.setMethodResolvers(List.of());
        ctx.setBeanResolver((context, beanName) -> {
            throw new SpelEvaluationException(SpelMessage.NO_BEAN_RESOLVER_REGISTERED,
                    "条件表达式禁止访问 Bean: " + beanName);
        });
        // Map 裸 key 访问(channel 等价于 ['channel'])
        ctx.addPropertyAccessor(new MapAccessor());
        return ctx;
    }
}
