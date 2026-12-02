package com.scrm.fsm.repo;

import com.scrm.fsm.domain.StateAuditLog;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;

/** 审计日志仓储: 只追加(append-only), 不提供修改/删除。 */
@Repository
public class AuditLogRepository {

    private final JdbcTemplate jdbc;

    public AuditLogRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<StateAuditLog> MAPPER = (rs, n) -> {
        StateAuditLog a = new StateAuditLog();
        a.setId(rs.getLong("id"));
        a.setInstanceId(rs.getString("instance_id"));
        long fv = rs.getLong("flow_version_id");
        a.setFlowVersionId(rs.wasNull() ? null : fv);
        a.setEventId(rs.getString("event_id"));
        a.setEventCode(rs.getString("event_code"));
        Timestamp et = rs.getTimestamp("event_time");
        a.setEventTime(et == null ? null : et.toLocalDateTime());
        a.setFromState(rs.getString("from_state"));
        a.setToState(rs.getString("to_state"));
        a.setActionResult(rs.getString("action_result"));
        a.setRejectReason(rs.getString("reject_reason"));
        a.setDetail(rs.getString("detail"));
        a.setCreatedAt(rs.getTimestamp("created_at").toLocalDateTime());
        return a;
    };

    public void insert(StateAuditLog a) {
        jdbc.update("insert into state_audit_log(instance_id, flow_version_id, event_id, event_code, event_time, "
                        + "from_state, to_state, action_result, reject_reason, detail) values(?,?,?,?,?,?,?,?,?,?)",
                a.getInstanceId(), a.getFlowVersionId(), a.getEventId(), a.getEventCode(),
                a.getEventTime() == null ? null : Timestamp.valueOf(a.getEventTime()),
                a.getFromState(), a.getToState(), a.getActionResult(),
                a.getRejectReason(), a.getDetail());
    }

    public List<StateAuditLog> findByInstance(String instanceId) {
        return jdbc.query("select * from state_audit_log where instance_id = ? order by id",
                MAPPER, instanceId);
    }
}
