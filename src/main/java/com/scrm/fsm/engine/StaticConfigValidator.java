package com.scrm.fsm.engine;

import com.scrm.fsm.domain.StateType;
import com.scrm.fsm.web.dto.PublishVersionRequest;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 流程配置静态校验器。发布前对整套(状态 + 出边)做一次性全量检查,
 * 收集所有问题而不是遇错即停, 便于后台一次性提示修正。任何错误都会阻断发布。
 *
 * <p>校验项:
 * <ol>
 *   <li>状态/事件编码非空白, stateType 取值合法</li>
 *   <li>状态节点 stateCode 不重复</li>
 *   <li>有且仅有一个 INITIAL 初始态</li>
 *   <li>出边 (sourceState, eventCode) 不重复(同状态同事件重复出边)</li>
 *   <li>出边的 source / target 都必须是已声明状态(无悬挂引用)</li>
 *   <li>TERMINAL 终态不允许任何出边(杜绝终态非法回退)</li>
 *   <li>从初始态出发, 所有节点必须可达(拦截不可达孤立节点)</li>
 *   <li>所有 conditionExpr 必须是可解析的合法 SpEL</li>
 * </ol>
 */
@Component
public class StaticConfigValidator {

    private final ConditionEvaluator conditionEvaluator;

    public StaticConfigValidator(ConditionEvaluator conditionEvaluator) {
        this.conditionEvaluator = conditionEvaluator;
    }

    /**
     * 执行校验。
     *
     * @return 错误信息列表; 空列表表示校验通过。
     */
    public List<String> validate(PublishVersionRequest req) {
        List<String> errors = new ArrayList<>();
        List<PublishVersionRequest.StateDto> states = req.states();
        List<PublishVersionRequest.TransitionDto> transitions = req.transitions();

        // ---- 1. 状态本身: 编码/类型/重复 ----
        Map<String, StateType> stateTypes = new LinkedHashMap<>();
        List<String> initialStates = new ArrayList<>();
        for (PublishVersionRequest.StateDto s : states) {
            if (isBlank(s.stateCode()) || isBlank(s.stateName())) {
                errors.add("存在 stateCode/stateName 为空的状态节点");
                continue;
            }
            StateType type;
            try {
                type = StateType.valueOf(s.stateType());
            } catch (IllegalArgumentException ex) {
                errors.add("状态[" + s.stateCode() + "]的 stateType 非法: " + s.stateType()
                        + "(只允许 INITIAL/INTERMEDIATE/TERMINAL)");
                continue;
            }
            if (stateTypes.containsKey(s.stateCode())) {
                errors.add("状态节点 stateCode 重复: " + s.stateCode());
            }
            stateTypes.put(s.stateCode(), type);
            if (type == StateType.INITIAL) {
                initialStates.add(s.stateCode());
            }
        }

        // ---- 2. 初始态: 有且仅有一个 ----
        if (initialStates.isEmpty()) {
            errors.add("缺少 INITIAL 初始态, 每个流程版本必须定义一个初始态");
        } else if (initialStates.size() > 1) {
            errors.add("INITIAL 初始态只能有一个, 当前有 " + initialStates.size() + " 个: " + initialStates);
        }

        // ---- 3. 出边: 重复出边 / 悬挂引用 / 终态回退 ----
        // key = source + "||" + event, 用于检测同状态同事件重复
        Map<String, PublishVersionRequest.TransitionDto> edgeSeen = new HashMap<>();
        // 邻接表, 供可达性分析
        Map<String, List<String>> adjacency = new HashMap<>();

        for (PublishVersionRequest.TransitionDto t : transitions) {
            if (isBlank(t.sourceState()) || isBlank(t.eventCode()) || isBlank(t.targetState())) {
                errors.add("存在 sourceState/eventCode/targetState 为空的流转规则");
                continue;
            }
            String edgeKey = t.sourceState() + "||" + t.eventCode();
            if (edgeSeen.containsKey(edgeKey)) {
                errors.add("重复出边: 状态[" + t.sourceState() + "]下事件[" + t.eventCode()
                        + "]配置了多条目标不同的规则, 白名单要求同状态同事件唯一");
            } else {
                edgeSeen.put(edgeKey, t);
            }

            StateType sourceType = stateTypes.get(t.sourceState());
            if (sourceType == null) {
                errors.add("流转规则的源状态[" + t.sourceState() + "]未在 states 中声明(悬挂引用)");
            } else if (sourceType == StateType.TERMINAL) {
                errors.add("终态[" + t.sourceState() + "]不允许配置任何出边, 终态不可回退");
            }

            if (!stateTypes.containsKey(t.targetState())) {
                errors.add("流转规则的目标状态[" + t.targetState() + "]未在 states 中声明(悬挂引用)");
            }

            if (!isBlank(t.conditionExpr())) {
                try {
                    conditionEvaluator.assertParseable(t.conditionExpr());
                } catch (InvalidConditionException ex) {
                    errors.add("出边[" + t.sourceState() + "-" + t.eventCode() + "]的条件表达式非法: "
                            + ex.getMessage());
                }
            }

            adjacency.computeIfAbsent(t.sourceState(), k -> new ArrayList<>()).add(t.targetState());
        }

        // ---- 4. 可达性: 从唯一初始态 BFS, 找不可达孤立节点 ----
        if (initialStates.size() == 1) {
            String root = initialStates.get(0);
            Set<String> reachable = new HashSet<>();
            Deque<String> queue = new ArrayDeque<>();
            queue.add(root);
            reachable.add(root);
            while (!queue.isEmpty()) {
                String cur = queue.poll();
                for (String next : adjacency.getOrDefault(cur, List.of())) {
                    if (reachable.add(next)) {
                        queue.add(next);
                    }
                }
            }
            List<String> unreachable = stateTypes.keySet().stream()
                    .filter(code -> !reachable.contains(code))
                    .toList();
            if (!unreachable.isEmpty()) {
                errors.add("存在从初始态不可达的孤立节点: " + unreachable);
            }
        }

        return errors;
    }

    private boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
