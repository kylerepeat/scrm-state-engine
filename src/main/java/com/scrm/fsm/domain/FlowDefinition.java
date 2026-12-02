package com.scrm.fsm.domain;

/** 流程定义表 flow_definition 对应实体。 */
public class FlowDefinition {
    private Long id;
    private String flowCode;
    private String flowName;
    private String description;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getFlowCode() { return flowCode; }
    public void setFlowCode(String flowCode) { this.flowCode = flowCode; }
    public String getFlowName() { return flowName; }
    public void setFlowName(String flowName) { this.flowName = flowName; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
}
