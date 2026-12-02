package com.scrm.fsm;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;

/**
 * 测试基类: 用 embedded-postgres 启动一个<b>真实的 PostgreSQL 进程</b>(非 H2/内存模拟),
 * 在其中建库建表后驱动整个 Spring 容器。无需 Docker, 二进制本机已缓存可离线运行。
 *
 * <p>也支持通过系统属性切换到外部真实库(CI / docker-compose 场景):
 * <pre>
 *   -Dfsm.test.external-db=true
 *   -Dspring.datasource.url=jdbc:postgresql://localhost:5432/scrm_fsm
 *   -Dspring.datasource.username=scrm -Dspring.datasource.password=scrm_pwd
 * </pre>
 */
@SpringBootTest
public abstract class AbstractPgIntegrationTest {

    private static EmbeddedPostgres pg;
    private static String jdbcUrl;

    /** 业务表(清表用), CASCADE 一并处理外键。 */
    private static final List<String> TABLES = List.of(
            "state_outbox",
            "state_audit_log",
            "instance_event",
            "state_instance",
            "flow_transition",
            "flow_state",
            "flow_version",
            "flow_definition"
    );

    @DynamicPropertySource
    static void registerDataSource(DynamicPropertyRegistry registry) {
        if (Boolean.getBoolean("fsm.test.external-db")) {
            registry.add("spring.datasource.url", () -> System.getProperty("spring.datasource.url"));
            registry.add("spring.datasource.username", () -> System.getProperty("spring.datasource.username"));
            registry.add("spring.datasource.password", () -> System.getProperty("spring.datasource.password"));
            registry.add("spring.sql.init.mode", () -> "always");
            return;
        }
        startEmbedded();
        registry.add("spring.datasource.url", () -> jdbcUrl);
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "postgres");
        // 基类已手动建表, 关闭容器自动初始化避免重复执行
        registry.add("spring.sql.init.mode", () -> "never");
        // 测试默认提交后同步通知, 保证断言确定性
        registry.add("fsm.notify.async", () -> "false");
    }

    private static synchronized void startEmbedded() {
        if (pg != null) {
            return;
        }
        try {
            pg = EmbeddedPostgres.builder()
                    .setServerConfig("timezone", "UTC")
                    .start();
            try (Connection c = pg.getPostgresDatabase().getConnection();
                 Statement st = c.createStatement()) {
                st.execute("DROP DATABASE IF EXISTS scrm_fsm_test");
                st.execute("CREATE DATABASE scrm_fsm_test");
            }
            // getJdbcUrl 返回形如 jdbc:postgresql://host:port/postgres, 替换为测试库
            String baseUrl = pg.getJdbcUrl("postgres", "postgres");
            jdbcUrl = baseUrl.replaceAll("/postgres(?=[?;]|$)", "/scrm_fsm_test");

            DataSource testDs = pg.getDatabase("postgres", "scrm_fsm_test");
            JdbcTemplate jdbc = new JdbcTemplate(testDs);
            String schema = new String(
                    AbstractPgIntegrationTest.class.getResourceAsStream("/db/schema.sql").readAllBytes(),
                    StandardCharsets.UTF_8);
            jdbc.execute(schema);
        } catch (IOException e) {
            throw new IllegalStateException("启动嵌入式 PostgreSQL 失败", e);
        } catch (Exception e) {
            throw new IllegalStateException("初始化测试库/建表失败", e);
        }
    }

    /** 注入容器内(指向测试库)的 JdbcTemplate, 供清表与断言直接查表。 */
    @org.springframework.beans.factory.annotation.Autowired
    protected JdbcTemplate jdbc;

    /** 每个用例前清空业务表(建表在静态阶段只执行一次)。 */
    protected void truncateAll() {
        jdbc.execute("TRUNCATE TABLE " + String.join(", ", TABLES) + " RESTART IDENTITY CASCADE");
    }
}
