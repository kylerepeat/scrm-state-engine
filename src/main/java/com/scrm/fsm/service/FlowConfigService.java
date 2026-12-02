package com.scrm.fsm.service;

import com.scrm.fsm.domain.FlowDefinition;
import com.scrm.fsm.domain.FlowState;
import com.scrm.fsm.domain.FlowTransition;
import com.scrm.fsm.domain.StateType;
import com.scrm.fsm.engine.InvalidConditionException;
import com.scrm.fsm.engine.StaticConfigValidator;
import com.scrm.fsm.repo.FlowConfigRepository;
import com.scrm.fsm.repo.FlowDefinitionRepository;
import com.scrm.fsm.web.dto.PublishVersionRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 流程配置服务: 流程登记 + 版本化发布。
 *
 * <p>发布语义:
 * <ul>
 *   <li>静态校验不通过 -> 抛 {@link ConfigValidationException}, 整个发布回滚, 不留半成品</li>
 *   <li>通过 -> 在该流程下生成 max(version)+1 的新版本行, 旧版本原样保留</li>
 *   <li>已存在的业务实例在创建时已快照 flowVersionId, 因此天然继续按旧版本运行</li>
 * </ul>
 */
@Service
public class FlowConfigService {

    private final FlowDefinitionRepository flowRepo;
    private final FlowConfigRepository configRepo;
    private final StaticConfigValidator validator;

    public FlowConfigService(FlowDefinitionRepository flowRepo,
                             FlowConfigRepository configRepo,
                             StaticConfigValidator validator) {
        this.flowRepo = flowRepo;
        this.configRepo = configRepo;
        this.validator = validator;
    }

    @Transactional
    public long registerFlow(String flowCode, String flowName, String description) {
        return flowRepo.findByCode(flowCode)
                .map(FlowDefinition::getId)
                .orElseGet(() -> flowRepo.insert(flowCode, flowName, description));
    }

    /**
     * 发布新版本。
     *
     * @return 新版本号(从 1 开始递增)
     * @throws ConfigValidationException 静态校验未通过
     */
    @Transactional
    public int publishNewVersion(PublishVersionRequest req) {
        List<String> errors = validator.validate(req);
        if (!errors.isEmpty()) {
            throw new ConfigValidationException(errors);
        }

        FlowDefinition flow = flowRepo.findByCode(req.flowCode())
                .orElseGet(() -> {
                    long id = flowRepo.insert(req.flowCode(), req.flowCode(), "自动登记:" + req.flowCode());
                    FlowDefinition f = new FlowDefinition();
                    f.setId(id);
                    f.setFlowCode(req.flowCode());
                    return f;
                });

        int newVersion = configRepo.maxVersion(flow.getId()) + 1;
        long versionId = configRepo.insertVersion(flow.getId(), newVersion, "PUBLISHED",
                req.publishedBy(), req.remark());

        for (PublishVersionRequest.StateDto s : req.states()) {
            StateType type;
            try {
                type = StateType.valueOf(s.stateType());
            } catch (IllegalArgumentException ex) {
                // 理论上已被 validator 拦截, 这里防御性处理
                throw new ConfigValidationException(List.of("非法 stateType: " + s.stateType()));
            }
            configRepo.insertState(versionId, s.stateCode(), s.stateName(), type, s.description());
        }

        for (PublishVersionRequest.TransitionDto t : req.transitions()) {
            try {
                FlowTransition ft = new FlowTransition(t.sourceState(), t.eventCode(),
                        t.targetState(), t.conditionExpr());
                ft.setDescription(t.description());
                configRepo.insertTransition(versionId, ft);
            } catch (InvalidConditionException ex) {
                throw new ConfigValidationException(List.of(ex.getMessage()));
            }
        }
        return newVersion;
    }

    /** 仅做静态校验不落库, 供后台"试校验/预览"接口使用。 */
    public List<String> dryValidate(PublishVersionRequest req) {
        return validator.validate(req);
    }
}
