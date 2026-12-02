package com.scrm.fsm.repo;

import com.scrm.fsm.domain.FlowDefinition;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Optional;

/** 流程定义仓储。 */
@Repository
public class FlowDefinitionRepository {

    private final JdbcTemplate jdbc;

    public FlowDefinitionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<FlowDefinition> MAPPER = (rs, n) -> {
        FlowDefinition f = new FlowDefinition();
        f.setId(rs.getLong("id"));
        f.setFlowCode(rs.getString("flow_code"));
        f.setFlowName(rs.getString("flow_name"));
        f.setDescription(rs.getString("description"));
        return f;
    };

    public Optional<FlowDefinition> findByCode(String flowCode) {
        List<FlowDefinition> list = jdbc.query(
                "select * from flow_definition where flow_code = ?", MAPPER, flowCode);
        return list.stream().findFirst();
    }

    public List<FlowDefinition> findAll() {
        return jdbc.query("select * from flow_definition order by id", MAPPER);
    }

    public long insert(String flowCode, String flowName, String description) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "insert into flow_definition(flow_code, flow_name, description) values(?,?,?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, flowCode);
            ps.setString(2, flowName);
            ps.setString(3, description);
            return ps;
        }, kh);
        // PG 驱动会回传整行, 按键名取 id 而非 getKey()(后者在多键时抛异常)
        return ((Number) kh.getKeys().get("id")).longValue();
    }
}
