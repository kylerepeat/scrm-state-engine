package com.scrm.fsm.domain;

/** 状态节点表 flow_state。 */
public class FlowState {
    private Long id;
    private Long flowVersionId;
    private String stateCode;
    private String stateName;
    private StateType stateType;
    private String description;

    public FlowState() {}

    public FlowState(String stateCode, String stateName, StateType stateType) {
        this.stateCode = stateCode;
        this.stateName = stateName;
        this.stateType = stateType;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getFlowVersionId() { return flowVersionId; }
    public void setFlowVersionId(Long flowVersionId) { this.flowVersionId = flowVersionId; }
    public String getStateCode() { return stateCode; }
    public void setStateCode(String stateCode) { this.stateCode = stateCode; }
    public String getStateName() { return stateName; }
    public void setStateName(String stateName) { this.stateName = stateName; }
    public StateType getStateType() { return stateType; }
    public void setStateType(StateType stateType) { this.stateType = stateType; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
}
