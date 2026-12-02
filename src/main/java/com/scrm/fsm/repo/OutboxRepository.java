package com.scrm.fsm.repo;

import com.scrm.fsm.domain.StateOutbox;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;

/** Outbox 仓储: 状态变更时与业务同事务落库, 由异步投递器/外部 CDC 消费。 */
@Repository
public class OutboxRepository {

    private final JdbcTemplate jdbc;

    public OutboxRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<StateOutbox> MAPPER = (rs, n) -> {
        StateOutbox o = new StateOutbox();
        o.setId(rs.getLong("id"));
        o.setInstanceId(rs.getString("instance_id"));
        o.setFlowVersionId(rs.getLong("flow_version_id"));
        o.setEventId(rs.getString("event_id"));
        o.setEventCode(rs.getString("event_code"));
        o.setFromState(rs.getString("from_state"));
        o.setToState(rs.getString("to_state"));
        o.setPayload(rs.getString("payload"));
        o.setProcessed(rs.getBoolean("processed"));
        Timestamp pt = rs.getTimestamp("processed_at");
        o.setProcessedAt(pt == null ? null : pt.toLocalDateTime());
        o.setCreatedAt(rs.getTimestamp("created_at").toLocalDateTime());
        return o;
    };

    public void insert(StateOutbox o) {
        jdbc.update("insert into state_outbox(instance_id, flow_version_id, event_id, event_code, "
                        + "from_state, to_state, payload) values(?,?,?,?,?,?,?)",
                o.getInstanceId(), o.getFlowVersionId(), o.getEventId(), o.getEventCode(),
                o.getFromState(), o.getToState(), o.getPayload());
    }

    /** 待投递记录, 供轮询型投递器取用。 */
    public List<StateOutbox> findPending(int limit) {
        return jdbc.query("select * from state_outbox where processed = false order by id limit ?",
                MAPPER, limit);
    }

    public List<StateOutbox> findByInstance(String instanceId) {
        return jdbc.query("select * from state_outbox where instance_id = ? order by id",
                MAPPER, instanceId);
    }

    public int markProcessed(long id) {
        return jdbc.update("update state_outbox set processed = true, processed_at = now() where id = ?", id);
    }
}
