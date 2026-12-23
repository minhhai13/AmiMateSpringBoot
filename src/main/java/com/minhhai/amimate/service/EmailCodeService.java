package com.minhhai.amimate.service;

import com.minhhai.amimate.entity.EmailCode.Purpose;
import com.minhhai.amimate.exception.WrongCodeException;
import io.jsonwebtoken.io.Decoders;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;

@Service
class EmailCodeService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Duration VALID_FOR = Duration.ofMinutes(10);
    private static final Duration KEEP_EXPIRED = Duration.ofDays(1);
    private static final int MAX_WRONG = 10;

    private record Stored(long id, String hash, Instant expiresAt, int wrongAttempts) {}

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final SecretKeySpec key;

    EmailCodeService(JdbcTemplate jdbc, Clock clock, @Value("${app.jwt.secret}") String secret) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.key = new SecretKeySpec(Decoders.BASE64.decode(secret), "HmacSHA256");
    }

    /** Mã mới thay mã cũ cùng mục đích. */
    @Transactional
    public String create(String email, Purpose purpose) {
        Instant now = clock.instant();
        jdbc.update("delete from email_code where expires_at < ?", utc(now.minus(KEEP_EXPIRED)));
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        jdbc.update("""
                        insert into email_code(email, purpose, code_hash, expires_at, wrong_attempts)
                        values (?, ?, ?, ?, 0)
                        on conflict (email, purpose) do update
                        set code_hash = excluded.code_hash, expires_at = excluded.expires_at, wrong_attempts = 0""",
                email, purpose.name(), hash(email, purpose, code), utc(now.plus(VALID_FOR)));
        return code;
    }

    /**
     * Mã đúng chỉ dùng được một lần. Khóa dòng để các lần đoán cùng lúc được đếm đủ.
     * Không gọi hàm này từ bên trong một transaction khác: transaction ngoài sẽ hoàn tác số đếm.
     */
    @Transactional(noRollbackFor = WrongCodeException.class)
    public void consume(String email, Purpose purpose, String code) {
        Stored stored = jdbc.query("""
                        select id, code_hash, expires_at, wrong_attempts from email_code
                        where email = ? and purpose = ? for update""",
                (rs, i) -> new Stored(rs.getLong(1), rs.getString(2),
                        rs.getObject(3, OffsetDateTime.class).toInstant(), rs.getInt(4)),
                email, purpose.name()).stream().findFirst().orElseThrow(WrongCodeException::new);
        if (stored.wrongAttempts() >= MAX_WRONG || !clock.instant().isBefore(stored.expiresAt())) {
            throw new WrongCodeException();
        }
        if (!MessageDigest.isEqual(stored.hash().getBytes(StandardCharsets.US_ASCII),
                hash(email, purpose, code).getBytes(StandardCharsets.US_ASCII))) {
            jdbc.update("update email_code set wrong_attempts = wrong_attempts + 1 where id = ?", stored.id());
            throw new WrongCodeException();
        }
        jdbc.update("delete from email_code where id = ?", stored.id());
    }

    /** Dùng khóa bí mật: mã chỉ có 6 số nên hash thường sẽ bị dò ra ngay nếu lộ database. */
    private String hash(String email, Purpose purpose, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(
                    ("email-code|" + purpose + "|" + code + "|" + email).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static OffsetDateTime utc(Instant at) {
        return at.atOffset(ZoneOffset.UTC);
    }
}
