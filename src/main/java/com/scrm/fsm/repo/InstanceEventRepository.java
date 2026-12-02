package com.scrm.fsm.repo;

import com.scrm.fsm.domain.InstanceEvent;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.Optional;

/**
 * 实例事件(幂等)仓储。(instance_id, event_id) 上有唯一约束,
 * 重复回调要么被 {@link #findByIdempotentKey} 提前命中, 要么 insert 撞唯一键, 二者必居其一。
 */
@Repository
public class InstanceEventRepository {

    private final JdbcTemplate jdbc;

    public InstanceEventRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<InstanceEvent> MAPPER = (rs, n) -> {
        InstanceEvent e = new InstanceEvent();
        e.setId(rs.getLong("id"));
        e.setInstanceId(rs.getString("instance_id"));
        e.setEventId(rs.getString("event_id"));
        e.setEventCode(rs.getString("event_code"));
        e.setEventTime(rs.getTimestamp("event_time").toLocalDateTime());
        e.setPayload(rs.getString("payload"));
        e.setAccepted(rs.getBoolean("accepted"));
        e.setResultStatus(rs.getString("result_status"));
        e.setRejectReason(rs.getString("reject_reason"));
        e.setFromState(rs.getString("from_state"));
        e.setToState(rs.getString("to_state"));
        return e;
    };

    public Optional<InstanceEvent> findByIdempotentKey(String instanceId, String eventId) {
        try {
            return Optional.of(jdbc.queryForObject(
                    "select * from instance_event where instance_id = ? and event_id = ?",
                    MAPPER, instanceId, eventId));
        } catch (EmptyResultDataAccessException ex) {
            return Optional.empty();
        }
    }

    /**
     * 登记事件(占位 PROCESSING)。若已存在同名幂等键:
     * <ul>
     *   <li>仍是 PROCESSING(上次处理事务回滚留下的僵尸行) -> 复活重置, 允许本次重试</li>
     *   <li>已是 ACCEPTED/REJECTED 终态 -> 不动, 返回 0, 调用方据此判重</li>
     * </ul>
     * 靠 (instance_id,event_id) 唯一约束保证并发下只有一个插入成功。
     *
     * @return 1=本次获得处理权(首次或复活); 0=已是终态的重复投递
     */
    public int registerProcessing(InstanceEvent e) {
        return jdbc.update(
                "insert into instance_event(instance_id, event_id, event_code, event_time, payload, "
                        + "accepted, result_status, reject_reason, from_state, to_state) "
                        + "values(?,?,?,?,?,false,'PROCESSING',null,null,null) "
                        + "on conflict (instance_id, event_id) do update set "
                        + "event_code = excluded.event_code, event_time = excluded.event_time, "
                        + "payload = excluded.payload, accepted = false, result_status = 'PROCESSING', "
                        + "reject_reason = null, from_state = null, to_state = null "
                        + "where instance_event.result_status = 'PROCESSING'",
                e.getInstanceId(), e.getEventId(), e.getEventCode(),
                Timestamp.valueOf(e.getEventTime()), e.getPayload());
    }

    public void insert(InstanceEvent e) {
        jdbc.update("insert into instance_event(instance_id, event_id, event_code, event_time, payload, "
                        + "accepted, result_status, reject_reason, from_state, to_state) "
                        + "values(?,?,?,?,?,?,?,?,?,?)",
                e.getInstanceId(), e.getEventId(), e.getEventCode(),
                Timestamp.valueOf(e.getEventTime()), e.getPayload(),
                e.isAccepted(), e.getResultStatus(), e.getRejectReason(),
                e.getFromState(), e.getToState());
    }

    /** 首次登记(PROCESSING 占位)后, 在主事务内回填最终结论。按幂等键定位唯一行。 */
    public int updateOutcome(String instanceId, String eventId, boolean accepted, String resultStatus,
                             String rejectReason, String fromState, String toState) {
        return jdbc.update("update instance_event set accepted = ?, result_status = ?, reject_reason = ?, "
                        + "from_state = ?, to_state = ? where instance_id = ? and event_id = ?",
                accepted, resultStatus, rejectReason, fromState, toState, instanceId, eventId);
    }
}
