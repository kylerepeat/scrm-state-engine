package com.scrm.fsm.repo;

import com.scrm.fsm.domain.StateInstance;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 状态实例仓储。
 *
 * <p>核心是 {@link #atomicTransit}: 用当前状态 + 乐观锁版本号 + 最近事件时间三个条件做
 * 单条原子 UPDATE。并发抢改或过期乱序都会让影响行数为 0, 由上层据此拒绝。
 */
@Repository
public class StateInstanceRepository {

    private final JdbcTemplate jdbc;

    public StateInstanceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<StateInstance> MAPPER = (rs, n) -> {
        StateInstance i = new StateInstance();
        i.setId(rs.getString("id"));
        i.setFlowId(rs.getLong("flow_id"));
        i.setFlowVersionId(rs.getLong("flow_version_id"));
        i.setBizType(rs.getString("biz_type"));
        i.setCurrentState(rs.getString("current_state"));
        i.setLockVersion(rs.getLong("lock_version"));
        java.sql.Timestamp let = rs.getTimestamp("last_event_time");
        i.setLastEventTime(let == null ? null : let.toLocalDateTime());
        i.setLastEventId(rs.getString("last_event_id"));
        i.setCreatedAt(rs.getTimestamp("created_at").toLocalDateTime());
        i.setUpdatedAt(rs.getTimestamp("updated_at").toLocalDateTime());
        return i;
    };

    public void insert(StateInstance instance) {
        jdbc.update("insert into state_instance(id, flow_id, flow_version_id, biz_type, current_state, "
                        + "lock_version, last_event_time, last_event_id) values(?,?,?,?,?,?,?,?)",
                instance.getId(), instance.getFlowId(), instance.getFlowVersionId(),
                instance.getBizType(), instance.getCurrentState(),
                instance.getLockVersion(), instance.getLastEventTime(), instance.getLastEventId());
    }

    public Optional<StateInstance> findById(String instanceId) {
        try {
            return Optional.of(jdbc.queryForObject(
                    "select * from state_instance where id = ?", MAPPER, instanceId));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    /**
     * 原子条件更新 —— 整个状态机并发/乱序安全的核心。
     *
     * <p>WHERE 同时要求:
     * <ol>
     *   <li>id 匹配</li>
     *   <li>current_state = 读到的旧状态(防止状态已被别的流转改变)</li>
     *   <li>lock_version = 读到的旧版本(乐观锁, 并发抢改时版本号对不上)</li>
     * </ol>
     * 事件时间的"过期乱序"判断在服务层先做(可读、可落明确原因码), 数据库这里再用
     * (last_event_time is null or ? >= last_event_time) 兜底, 双保险。
     *
     * @return 受影响行数; 1 表示更新成功, 0 表示条件不满足(并发冲突/乱序), 上层拒绝。
     */
    public int atomicTransit(String instanceId, String expectedCurrentState, long expectedLockVersion,
                             String targetState, LocalDateTime eventTime, String eventId) {
        return jdbc.update(
                "update state_instance set current_state = ?, lock_version = lock_version + 1, "
                        + "last_event_time = ?, last_event_id = ?, updated_at = now() "
                        + "where id = ? and current_state = ? and lock_version = ? "
                        + "and (last_event_time is null or ? >= last_event_time)",
                targetState, eventTime, eventId,
                instanceId, expectedCurrentState, expectedLockVersion, eventTime);
    }
}
