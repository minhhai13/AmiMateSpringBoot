package com.minhhai.amimate;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

/** Kiểm tra bảng thật do Hibernate tạo, theo mục 7 của TARGET_ARCHITECTURE.md. */
class SchemaTest extends PostgresTestBase {
    private Set<String> strings(String sql) {
        return new TreeSet<>(jdbc.queryForList(sql, String.class));
    }

    @Test
    void only_the_planned_tables_exist() {
        assertEquals(Set.of("app_user", "email_code", "device", "chat_session", "chat_message", "erased_session"),
                strings("select tablename from pg_tables where schemaname = 'public'"));
    }

    @Test
    void every_time_column_is_timestamptz() {
        assertEquals(Set.of("app_user.created_at", "app_user.password_locked_until", "email_code.expires_at", "device.claimed_at", "device.pin_locked_until", "device.created_at",
                        "chat_session.started_at", "chat_message.created_at", "erased_session.erased_at"),
                strings("""
                        select table_name || '.' || column_name from information_schema.columns
                        where table_schema = 'public' and data_type = 'timestamp with time zone'"""));
        assertEquals(Set.of(), strings("""
                select table_name || '.' || column_name from information_schema.columns
                where table_schema = 'public' and data_type = 'timestamp without time zone'"""));
    }

    @Test
    void unique_constraints_exist() {
        assertEquals(Set.of("app_user UNIQUE (email)", "email_code UNIQUE (email, purpose)", "device UNIQUE (agent_id)",
                        "device UNIQUE (mac)", "chat_session UNIQUE (session_key)"),
                strings("""
                        select conrelid::regclass::text || ' ' || pg_get_constraintdef(oid) from pg_constraint
                        where contype = 'u' and connamespace = 'public'::regnamespace"""));
    }

    @Test
    void lists_are_read_by_index() {
        assertEquals(Set.of("(device_id, id)", "(session_id, id)"), strings("""
                select substring(indexdef from '\\(.*\\)') from pg_indexes
                where indexname in ('ix_chat_session_device', 'ix_chat_message_session')"""));
    }

    @Test
    void owner_id_has_index_and_foreign_keys_exist() {
        assertEquals(1, strings("""
                select indexname from pg_indexes
                where schemaname = 'public' and tablename = 'device' and indexdef like '%(owner_id)'""").size());
        assertEquals(Set.of("device FOREIGN KEY (owner_id) REFERENCES app_user(id)",
                        "chat_session FOREIGN KEY (device_id) REFERENCES device(id)",
                        "chat_message FOREIGN KEY (session_id) REFERENCES chat_session(id)"),
                strings("""
                        select conrelid::regclass::text || ' ' || pg_get_constraintdef(oid) from pg_constraint
                        where contype = 'f' and connamespace = 'public'::regnamespace"""));
    }

    @Test
    void message_content_is_text() {
        assertEquals(List.of("text"), jdbc.queryForList("""
                select data_type from information_schema.columns
                where table_name = 'chat_message' and column_name = 'content'""", String.class));
    }

    @Test
    void only_the_planned_columns_may_be_null() {
        assertEquals(Set.of("app_user.password_locked_until", "device.owner_id", "device.claimed_at", "device.pin_locked_until",
                        "device.mac", "device.client_id", "chat_session.title"),
                strings("""
                        select table_name || '.' || column_name from information_schema.columns
                        where table_schema = 'public' and is_nullable = 'YES'"""));
    }

    @Test
    void validate_mode_accepts_schema_created_by_update() {
        assertDoesNotThrow(() -> new SpringApplicationBuilder(AmiMateApplication.class)
                .profiles("test")
                .run("--spring.jpa.hibernate.ddl-auto=validate", "--server.port=0",
                        "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                        "--spring.datasource.username=" + POSTGRES.getUsername(),
                        "--spring.datasource.password=" + POSTGRES.getPassword())
                .close());
    }
}
