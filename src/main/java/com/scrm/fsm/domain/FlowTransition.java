package com.scrm.fsm.domain;

/** 流转规则(白名单出边)表 flow_transition。(sourceState, eventCode) 在一个版本内唯一。 */
public class FlowTransition {
    private Long id;
    private Long flowVersionId;
    private String sourceState;
    private String eventCode;
    private String targetState;
    /** 可选 SpEL 条件; null/空白表示无条件出边 */
    private String conditionExpr;
    private String description;

    public FlowTransition() {}

    public FlowTransition(String sourceState, String eventCode, String targetState, String conditionExpr) {
        this.sourceState = sourceState;
        this.eventCode = eventCode;
        this.targetState = targetState;
        this.conditionExpr = conditionExpr;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getFlowVersionId() { return flowVersionId; }
    public void setFlowVersionId(Long flowVersionId) { this.flowVersionId = flowVersionId; }
    public String getSourceState() { return sourceState; }
    public void setSourceState(String sourceState) { this.sourceState = sourceState; }
    public String getEventCode() { return eventCode; }
    public void setEventCode(String eventCode) { this.eventCode = eventCode; }
    public String getTargetState() { return targetState; }
    public void setTargetState(String targetState) { this.targetState = targetState; }
    public String getConditionExpr() { return conditionExpr; }
    public void setConditionExpr(String conditionExpr) { this.conditionExpr = conditionExpr; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
}
