package com.yourorg.mailagent;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 本地 MySQL 集成测试：需先手动创建 mail_agent_test 数据库。
 * CREATE DATABASE mail_agent_test CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
 */
@SpringBootTest
@ActiveProfiles("local-test")
class LocalStartupTest {

    @Autowired
    private DataSource dataSource;

    @Test
    void contextLoads() {
        assertThat(dataSource).isNotNull();
    }

    @Test
    void flywayMigrationsApplied() throws Exception {
        try (Connection conn = dataSource.getConnection()) {
            String[] tables = {
                "emails", "workflow_instances", "approval_tasks",
                "drafts", "classifications", "reviews",
                "memory_preferences", "outbox_events", "idempotency_keys"
            };
            for (String table : tables) {
                ResultSet rs = conn.getMetaData().getTables(null, null, table, new String[]{"TABLE"});
                assertThat(rs.next()).as(table + " table should exist").isTrue();
            }
        }
    }
}
