package com.scrm.fsm.repo;

import com.scrm.fsm.domain.FlowState;
import com.scrm.fsm.domain.FlowTransition;
import com.scrm.fsm.domain.FlowVersion;
import com.scrm.fsm.domain.StateType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Optional;

/**
 * 流程版本 / 状态节点 / 流转规则仓储(配置侧)。
 * 版本只增不改, 因此这里只有 insert 与各种只读查询, 不提供 update/delete 出边的方法。
 */
@Repository
public class FlowConfigRepository {

    private final JdbcTemplate jdbc;

    public FlowConfigRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<FlowVersion> VERSION_MAPPER = (rs, n) -> {
        FlowVersion v = new FlowVersion();
        v.setId(rs.getLong("id"));
        v.setFlowId(rs.getLong("flow_id"));
        v.setVersion(rs.getInt("version"));
        v.setStatus(rs.getString("status"));
        v.setPublishedAt(rs.getTimestamp("published_at").toLocalDateTime());
        v.setPublishedBy(rs.getString("published_by"));
        v.setRemark(rs.getString("remark"));
        return v;
    };

    private static final RowMapper<FlowState> STATE_MAPPER = (rs, n) -> {
        FlowState s = new FlowState();
        s.setId(rs.getLong("id"));
        s.setFlowVersionId(rs.getLong("flow_version_id"));
        s.setStateCode(rs.getString("state_code"));
        s.setStateName(rs.getString("state_name"));
        s.setStateType(StateType.valueOf(rs.getString("state_type")));
        s.setDescription(rs.getString("description"));
        return s;
    };

    private static final RowMapper<FlowTransition> TRANSITION_MAPPER = (rs, n) -> {
        FlowTransition t = new FlowTransition();
        t.setId(rs.getLong("id"));
        t.setFlowVersionId(rs.getLong("flow_version_id"));
        t.setSourceState(rs.getString("source_state"));
        t.setEventCode(rs.getString("event_code"));
        t.setTargetState(rs.getString("target_state"));
        t.setConditionExpr(rs.getString("condition_expr"));
        t.setDescription(rs.getString("description"));
        return t;
    };

    // ---- 版本 ----

    /** 该流程当前最大版本号; 尚无版本时返回 0。 */
    public int maxVersion(long flowId) {
        Integer max = jdbc.queryForObject(
                "select coalesce(max(version),0) from flow_version where flow_id = ?",
                Integer.class, flowId);
        return max == null ? 0 : max;
    }

    public long insertVersion(long flowId, int version, String status, String publishedBy, String remark) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "insert into flow_version(flow_id, version, status, published_by, remark) values(?,?,?,?,?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, flowId);
            ps.setInt(2, version);
            ps.setString(3, status);
            ps.setString(4, publishedBy);
            ps.setString(5, remark);
            return ps;
        }, kh);
        return ((Number) kh.getKeys().get("id")).longValue();
    }

    public Optional<FlowVersion> findVersion(long flowId, int version) {
        return jdbc.query(
                        "select * from flow_version where flow_id = ? and version = ?",
                        VERSION_MAPPER, flowId, version).stream()
                .findFirst();
    }

    public Optional<FlowVersion> findLatestPublished(long flowId) {
        return jdbc.query(
                        "select * from flow_version where flow_id = ? and status = 'PUBLISHED' "
                                + "order by version desc limit 1",
                        VERSION_MAPPER, flowId).stream()
                .findFirst();
    }

    public List<FlowVersion> findVersions(long flowId) {
        return jdbc.query(
                "select * from flow_version where flow_id = ? order by version", VERSION_MAPPER, flowId);
    }

    // ---- 状态节点 ----

    public void insertState(long flowVersionId, String code, String name, StateType type, String desc) {
        jdbc.update("insert into flow_state(flow_version_id, state_code, state_name, state_type, description) "
                        + "values(?,?,?,?,?)",
                flowVersionId, code, name, type.name(), desc);
    }

    public List<FlowState> findStates(long flowVersionId) {
        return jdbc.query("select * from flow_state where flow_version_id = ? order by id",
                STATE_MAPPER, flowVersionId);
    }

    // ---- 流转规则 ----

    public void insertTransition(long flowVersionId, FlowTransition t) {
        jdbc.update("insert into flow_transition(flow_version_id, source_state, event_code, target_state, "
                        + "condition_expr, description) values(?,?,?,?,?,?)",
                flowVersionId, t.getSourceState(), t.getEventCode(), t.getTargetState(),
                t.getConditionExpr(), t.getDescription());
    }

    public List<FlowTransition> findTransitions(long flowVersionId) {
        return jdbc.query("select * from flow_transition where flow_version_id = ? order by id",
                TRANSITION_MAPPER, flowVersionId);
    }
}
