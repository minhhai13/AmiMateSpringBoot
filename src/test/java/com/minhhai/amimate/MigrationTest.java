package com.minhhai.amimate;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Chạy script chuyển đổi thật trên cấu trúc của bản đang ở server. */
class MigrationTest extends PostgresTestBase {
    private static final String COLUMNS = """
            select table_name, column_name, data_type, character_maximum_length, is_nullable, column_default
            from information_schema.columns where table_schema = 'public' order by 1, 2""";
    /** Bỏ qua CHECK: PostgreSQL viết lại điều kiện theo cách khác khi nạp từ file, dù cùng ý nghĩa. */
    private static final String CONSTRAINTS = """
            select conname, conrelid::regclass::text as "table", pg_get_constraintdef(oid) as definition from pg_constraint
            where connamespace = 'public'::regnamespace and contype <> 'c' order by 1""";
    private static final String INDEXES = "select indexname, indexdef from pg_indexes where schemaname = 'public' order by 1";

    private JdbcTemplate migrated(String name) throws Exception {
        jdbc.execute("create database " + name);
        var old = new JdbcTemplate(new DriverManagerDataSource(
                url(name), POSTGRES.getUsername(), POSTGRES.getPassword()));
        old.execute(Files.readString(Path.of("src/test/resources/schema-before-robot-server.sql")));
        old.execute("""
                insert into app_user(email, password_hash, created_at) values ('a@example.com', 'hash', now());
                insert into device(agent_id, name, pin_hash, owner_id, created_at) values (2496934, 'Mimi', 'pin', 1, now());
                insert into chat_session(device_id, xiaozhi_chat_id, remote_created_at) values (1, 9, now());
                insert into chat_message(session_id, xiaozhi_message_id, role, content, created_at) values (1, 5, 'USER', 'cũ', now())""");
        old.execute(Files.readString(Path.of("deploy/db/001-robot-server.sql")));
        return old;
    }

    private static String url(String name) {
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + name;
    }

    @Test
    void migration_keeps_accounts_and_robots() throws Exception {
        var db = migrated("migration_data");
        assertEquals("hash", db.queryForObject("select password_hash from app_user", String.class));
        Map<String, Object> device = db.queryForMap("select agent_id, name, pin_hash, owner_id from device");
        assertEquals(Map.of("agent_id", 2496934L, "name", "Mimi", "pin_hash", "pin", "owner_id", 1L), device);
        assertEquals(0, db.queryForObject("select count(*) from chat_session", Integer.class));
        assertEquals(0, db.queryForObject("select count(*) from chat_message", Integer.class));
    }

    @Test
    void migrated_schema_is_the_same_as_a_new_one() throws Exception {
        var db = migrated("migration_schema");
        for (String query : List.of(COLUMNS, CONSTRAINTS, INDEXES)) {
            assertEquals(lines(jdbc, query), lines(db, query));
        }
        assertDoesNotThrow(() -> new SpringApplicationBuilder(AmiMateApplication.class).profiles("test")
                .run("--spring.jpa.hibernate.ddl-auto=validate", "--server.port=0", "--spring.datasource.url=" + url("migration_schema"),
                        "--spring.datasource.username=" + POSTGRES.getUsername(),
                        "--spring.datasource.password=" + POSTGRES.getPassword())
                .close());
    }

    private static String lines(JdbcTemplate db, String query) {
        return String.join("\n", db.queryForList(query).stream().map(Object::toString).toList());
    }
}
