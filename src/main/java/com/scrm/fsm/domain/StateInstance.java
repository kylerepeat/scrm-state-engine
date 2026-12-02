package com.scrm.fsm.domain;

import java.time.LocalDateTime;

/** 业务状态实例表 state_instance。flowVersionId 在创建时快照, 终身不变 -> 版本隔离。 */
public class StateInstance {
    private String id;
    private Long flowId;
    private Long flowVersionId;
    private String bizType;
    private String currentState;
    private long lockVersion;
    private LocalDateTime lastEventTime;
    private String lastEventId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public Long getFlowId() { return flowId; }
    public void setFlowId(Long flowId) { this.flowId = flowId; }
    public Long getFlowVersionId() { return flowVersionId; }
    public void setFlowVersionId(Long flowVersionId) { this.flowVersionId = flowVersionId; }
    public String getBizType() { return bizType; }
    public void setBizType(String bizType) { this.bizType = bizType; }
    public String getCurrentState() { return currentState; }
    public void setCurrentState(String currentState) { this.currentState = currentState; }
    public long getLockVersion() { return lockVersion; }
    public void setLockVersion(long lockVersion) { this.lockVersion = lockVersion; }
    public LocalDateTime getLastEventTime() { return lastEventTime; }
    public void setLastEventTime(LocalDateTime lastEventTime) { this.lastEventTime = lastEventTime; }
    public String getLastEventId() { return lastEventId; }
    public void setLastEventId(String lastEventId) { this.lastEventId = lastEventId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
