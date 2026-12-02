package com.scrm.fsm.web;

import com.scrm.fsm.domain.FlowDefinition;
import com.scrm.fsm.domain.FlowState;
import com.scrm.fsm.domain.FlowTransition;
import com.scrm.fsm.domain.FlowVersion;
import com.scrm.fsm.repo.FlowConfigRepository;
import com.scrm.fsm.repo.FlowDefinitionRepository;
import com.scrm.fsm.service.FlowConfigService;
import com.scrm.fsm.web.dto.CreateFlowRequest;
import com.scrm.fsm.web.dto.PublishVersionRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 流程配置侧接口: 登记流程、发布新版本、静态试校验、查看版本/状态/出边。 */
@RestController
@RequestMapping("/api/flows")
public class FlowConfigController {

    private final FlowConfigService configService;
    private final FlowDefinitionRepository flowRepo;
    private final FlowConfigRepository configRepo;

    public FlowConfigController(FlowConfigService configService,
                                FlowDefinitionRepository flowRepo,
                                FlowConfigRepository configRepo) {
        this.configService = configService;
        this.flowRepo = flowRepo;
        this.configRepo = configRepo;
    }

    /** 登记流程(已存在则幂等返回既有ID)。 */
    @PostMapping
    public ApiResponse<Map<String, Object>> register(@Valid @RequestBody CreateFlowRequest req) {
        long id = configService.registerFlow(req.flowCode(), req.flowName(), req.description());
        return ApiResponse.ok(Map.of("flowId", id, "flowCode", req.flowCode()));
    }

    @GetMapping
    public ApiResponse<List<FlowDefinition>> list() {
        return ApiResponse.ok(flowRepo.findAll());
    }

    /**
     * 发布新版本: 先静态校验, 通过才生成 max(version)+1。脏配置整体拒绝(422), 不留半成品。
     */
    @PostMapping("/versions")
    public ApiResponse<Map<String, Object>> publish(@Valid @RequestBody PublishVersionRequest req) {
        int version = configService.publishNewVersion(req);
        return ApiResponse.ok(Map.of(
                "flowCode", req.flowCode(),
                "version", version,
                "status", "PUBLISHED"));
    }

    /** 只校验不落库, 供后台编辑时实时预检。 */
    @PostMapping("/validate")
    public ApiResponse<Map<String, Object>> dryValidate(@Valid @RequestBody PublishVersionRequest req) {
        List<String> errors = configService.dryValidate(req);
        return ApiResponse.ok(Map.of(
                "valid", errors.isEmpty(),
                "errors", errors));
    }

    /** 查看某流程的所有版本(旧版本原样保留, 可追溯)。 */
    @GetMapping("/{flowCode}/versions")
    public ApiResponse<List<FlowVersion>> versions(@PathVariable String flowCode) {
        FlowDefinition flow = flowRepo.findByCode(flowCode)
                .orElseThrow(() -> new IllegalArgumentException("流程不存在: " + flowCode));
        return ApiResponse.ok(configRepo.findVersions(flow.getId()));
    }

    /** 查看某版本的完整状态机(状态节点 + 白名单出边)。 */
    @GetMapping("/{flowCode}/versions/{version}")
    public ApiResponse<Map<String, Object>> versionDetail(@PathVariable String flowCode,
                                                          @PathVariable int version) {
        FlowDefinition flow = flowRepo.findByCode(flowCode)
                .orElseThrow(() -> new IllegalArgumentException("流程不存在: " + flowCode));
        FlowVersion v = configRepo.findVersion(flow.getId(), version)
                .orElseThrow(() -> new IllegalArgumentException("版本不存在: v" + version));
        List<FlowState> states = configRepo.findStates(v.getId());
        List<FlowTransition> transitions = configRepo.findTransitions(v.getId());
        return ApiResponse.ok(Map.of(
                "version", v,
                "states", states,
                "transitions", transitions));
    }
}
