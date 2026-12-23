package com.minhhai.amimate;

import com.minhhai.amimate.security.AttemptLimiter;
import com.minhhai.amimate.security.JwtService;
import com.minhhai.amimate.support.FakeMailer;
import com.minhhai.amimate.support.FakeXiaozhi;
import com.minhhai.amimate.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Chạy toàn bộ ứng dụng trên PostgreSQL thật. Một container và một context dùng chung cho mọi lớp test. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(PostgresTestBase.TestClock.class)
public abstract class PostgresTestBase {
    /** Trùng với application-test.properties. */
    protected static final String ADMIN_SECRET = "test-admin-secret-0123456789";

    @ServiceConnection
    protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine")
            .withUrlParam("reWriteBatchedInserts", "true");   // như URL kết nối trên AWS

    static {
        POSTGRES.start();
    }

    @TestConfiguration
    static class TestClock {
        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock();
        }

        @Bean
        @Primary
        FakeXiaozhi fakeXiaozhi(MutableClock clock) {
            return new FakeXiaozhi(clock);
        }

        @Bean
        @Primary
        FakeMailer fakeMailer() {
            return new FakeMailer();
        }
    }

    @Autowired protected MockMvc mvc;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected MutableClock clock;
    @Autowired protected FakeXiaozhi xiaozhi;
    @Autowired protected FakeMailer mailer;
    @Autowired protected JwtService jwtService;
    @Autowired private AttemptLimiter limiter;

    protected String bearer(long userId) {
        int version = jdbc.queryForList("select token_version from app_user where id = ?", Integer.class, userId)
                .stream().findFirst().orElse(0);
        return "Bearer " + jwtService.generate(userId, version);
    }

    @BeforeEach
    protected void clearDb() {
        clock.reset();
        xiaozhi.reset();
        mailer.reset();
        limiter.clearAll();
        String tables = String.join(", ", jdbc.queryForList(
                "select quote_ident(tablename) from pg_tables where schemaname = 'public'", String.class));
        // Không đặt lại ID: giới hạn đồng bộ nằm trong RAM theo ID, dùng lại ID sẽ lẫn giữa các test.
        jdbc.execute("truncate table " + tables + " cascade");
    }
}
