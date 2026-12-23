package com.minhhai.amimate.service;

import com.minhhai.amimate.entity.AppUser;
import com.minhhai.amimate.exception.ApiException;
import com.minhhai.amimate.exception.TooManyAttemptsException;
import com.minhhai.amimate.mail.MailTemplates;
import com.minhhai.amimate.mail.Mailer;
import com.minhhai.amimate.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/** Hỏi lại mật khẩu trước thao tác quan trọng. Sai 3 lần thì khóa các thao tác này 1 ngày, theo tài khoản. */
@Service
public class PasswordGuard {
    private static final int MAX_WRONG = 3;
    private static final Duration LOCK = Duration.ofDays(1);

    /** error là null khi đúng mật khẩu; lockedEmail khác null khi lần này vừa gây khóa. */
    private record Result(ApiException error, String lockedEmail, int tokenVersion) {
        Result(ApiException error, String lockedEmail) {
            this(error, lockedEmail, 0);
        }
    }

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final Mailer mailer;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PasswordGuard(UserRepository users, PasswordEncoder encoder, Mailer mailer, TransactionTemplate tx, Clock clock) {
        this.users = users;
        this.encoder = encoder;
        this.mailer = mailer;
        this.tx = tx;
        this.clock = clock;
    }

    /**
     * Không ném lỗi nghĩa là đúng mật khẩu. Không trả 401, vì app tự đăng xuất khi nhận 401.
     * Không gọi từ bên trong một transaction khác: transaction ngoài sẽ hoàn tác số đếm.
     *
     * @return phiên bản phiên đăng nhập lúc kiểm tra; đổi nghĩa là mật khẩu vừa được đặt lại
     */
    public int check(long userId, String password) {
        Result result = tx.execute(s -> verify(userId, password));
        if (result.lockedEmail() != null) mailer.send(result.lockedEmail(), MailTemplates.passwordLocked());
        if (result.error() != null) throw result.error();
        return result.tokenVersion();
    }

    private Result verify(long userId, String password) {
        AppUser user = users.findByIdForUpdate(userId).orElse(null);
        if (user == null) {
            return new Result(accountGone(), null);
        }
        Instant now = clock.instant();
        Instant until = user.getPasswordLockedUntil();
        if (until != null && now.isBefore(until)) {
            return new Result(locked(Duration.between(now, until)), null);
        }
        if (encoder.matches(password, user.getPasswordHash())) {
            user.setWrongPasswordCount(0);
            user.setPasswordLockedUntil(null);
            return new Result(null, null, user.getTokenVersion());
        }
        int wrong = user.getWrongPasswordCount() + 1;
        if (wrong >= MAX_WRONG) {
            user.setWrongPasswordCount(0);
            user.setPasswordLockedUntil(now.plus(LOCK));
            return new Result(locked(LOCK), user.getEmail());
        }
        user.setWrongPasswordCount(wrong);
        return new Result(new ApiException(HttpStatus.BAD_REQUEST,
                "Mật khẩu không đúng. Bạn còn " + (MAX_WRONG - wrong) + " lần thử."), null);
    }

    /** 401 để app đăng xuất. */
    static ApiException accountGone() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "Tài khoản không còn tồn tại. Vui lòng đăng nhập lại.");
    }

    private static ApiException locked(Duration left) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Bạn đã nhập sai mật khẩu 3 lần. Vui lòng thử lại sau "
                + TooManyAttemptsException.readable(left) + ", hoặc đăng xuất rồi chọn “Quên mật khẩu”.");
    }
}
