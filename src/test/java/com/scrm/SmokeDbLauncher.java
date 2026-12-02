package com.scrm;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;

import java.sql.Connection;
import java.sql.Statement;

/**
 * 冒烟辅助(手动运行, 非单元测试): 启动一个真实嵌入式 PG 并创建应用库,
 * 打印 JDBC 连接信息后保持运行, 供 spring-boot:run / jar 连接做手工冒烟。
 */
public class SmokeDbLauncher {
    public static void main(String[] args) throws Exception {
        EmbeddedPostgres pg = EmbeddedPostgres.builder()
                .setServerConfig("timezone", "UTC")
                .start();
        try (Connection c = pg.getPostgresDatabase().getConnection();
             Statement st = c.createStatement()) {
            st.execute("DROP DATABASE IF EXISTS scrm_fsm");
            st.execute("CREATE DATABASE scrm_fsm");
        }
        String url = pg.getJdbcUrl("postgres", "postgres")
                .replaceAll("/postgres(?=[?;]|$)", "/scrm_fsm");
        System.out.println("SMOKE_DB_URL=" + url);
        System.out.println("SMOKE_DB_USER=postgres");
        System.out.println("SMOKE_DB_PASSWORD=postgres");
        System.out.println("SMOKE_DB_PORT=" + pg.getPort());
        // 保持 JVM 存活
        Thread.currentThread().join();
    }
}
