package com.minhhai.amimate.service;

import com.minhhai.amimate.dto.response.AuthResponse;
import com.minhhai.amimate.dto.request.ChangePasswordRequest;
import com.minhhai.amimate.dto.request.LoginRequest;
import com.minhhai.amimate.dto.request.RegisterRequest;
import com.minhhai.amimate.dto.request.ResetPasswordRequest;
import com.minhhai.amimate.entity.AppUser;
import com.minhhai.amimate.entity.EmailCode.Purpose;
import com.minhhai.amimate.exception.ApiException;
import com.minhhai.amimate.exception.TooManyAttemptsException;
import com.minhhai.amimate.exception.WrongCodeException;
import com.minhhai.amimate.mail.MailTemplates;
import com.minhhai.amimate.mail.Mailer;
import com.minhhai.amimate.repository.UserRepository;
import com.minhhai.amimate.security.AttemptLimiter;
import com.minhhai.amimate.security.AttemptLimiter.Limit;
import com.minhhai.amimate.security.JwtService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {
    /** BCrypt chỉ nhận tối đa 72 byte; một chữ tiếng Việt có thể chiếm 3 byte. */
    private static final int MAX_PASSWORD_BYTES = 72;
    /** Để dành cho thư báo khóa và đổi mật khẩu, kể cả khi có người cố xin mã hàng loạt. */
    private static final int MAILS_KEPT_FOR_SECURITY = 50;

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtService jwtService;
    private final AttemptLimiter limiter;
    private final EmailCodeService codes;
    private final Mailer mailer;
    /** So với hash này khi email không tồn tại, để thời gian trả lời không cho biết email nào có tài khoản. */
    private final String unusedHash;

    public AuthService(UserRepository users, PasswordEncoder encoder, JwtService jwtService, AttemptLimiter limiter,
                       EmailCodeService codes, Mailer mailer) {
        this.users = users;
        this.encoder = encoder;
        this.jwtService = jwtService;
        this.limiter = limiter;
        this.codes = codes;
        this.mailer = mailer;
        this.unusedHash = encoder.encode(UUID.randomUUID().toString());
    }

    /**
     * Trả lời và thời gian như nhau dù email đã có tài khoản hay chưa: luôn tạo mã, chỉ khác thư được gửi.
     */
    public void sendRegisterCode(String rawEmail, String ip) {
        String email = normalize(rawEmail);
        String code = newCode(email, Purpose.REGISTER, ip);
        mailer.send(email, users.existsByEmail(email) ? MailTemplates.alreadyRegistered() : MailTemplates.registerCode(code));
    }

    /** Tài khoản chỉ được tạo khi có mã đúng, nên email luôn thuộc về người đăng ký. */
    public AuthResponse register(RegisterRequest req, String ip) {
        requireShortEnough(req.password());
        String email = normalize(req.email());
        consumeCode(email, Purpose.REGISTER, req.code(), ip);
        AppUser user = new AppUser();
        user.setEmail(email);
        user.setPasswordHash(encoder.encode(req.password()));
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, "Email đã được đăng ký");
        }
        return tokenFor(user);
    }

    /** Trả lời như nhau dù email có tài khoản hay không. */
    public void sendResetCode(String rawEmail, String ip) {
        String email = normalize(rawEmail);
        String code = newCode(email, Purpose.RESET_PASSWORD, ip);
        if (users.existsByEmail(email)) mailer.send(email, MailTemplates.resetCode(code));
    }

    public void resetPassword(ResetPasswordRequest req, String ip) {
        requireShortEnough(req.newPassword());
        String email = normalize(req.email());
        consumeCode(email, Purpose.RESET_PASSWORD, req.code(), ip);
        if (users.resetPassword(email, encoder.encode(req.newPassword())) == 0) throw new WrongCodeException();
        limiter.clear(emailAndIpKey(email, ip));
        limiter.clear(emailKey(email));
        mailer.send(email, MailTemplates.passwordReset());
    }

    /** Thiết bị đang đổi nhận JWT mới; mọi thiết bị khác bị đăng xuất. Không trả 401 khi sai mật khẩu, vì app sẽ đăng xuất. */
    public AuthResponse changePassword(long userId, ChangePasswordRequest req) {
        requireShortEnough(req.newPassword());
        if (req.newPassword().equals(req.currentPassword())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Mật khẩu mới phải khác mật khẩu hiện tại");
        }
        String attempts = "change-password:" + userId;
        Duration wait = limiter.tryUse(List.of(new Limit(attempts, 5, Duration.ofMinutes(15))));
        if (!wait.isZero()) throw new TooManyAttemptsException(wait);

        AppUser user = users.findById(userId).orElseThrow(PasswordGuard::accountGone);
        if (!encoder.matches(req.currentPassword(), user.getPasswordHash())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Mật khẩu hiện tại không đúng");
        }
        int version = user.getTokenVersion();
        if (users.changePassword(userId, version, encoder.encode(req.newPassword())) == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "Mật khẩu vừa được đổi ở nơi khác. Vui lòng đăng nhập lại.");
        }
        limiter.clear(attempts);
        mailer.send(user.getEmail(), MailTemplates.passwordChanged());
        return tokenFor(userId, version + 1);
    }

    /**
     * Giới hạn chính tính theo email và IP, để người lạ xin mã bằng email của bạn không làm bạn hết lượt.
     * Hết lượt gửi thư thì báo lỗi cho mọi email như nhau.
     */
    private String newCode(String email, Purpose purpose, String ip) {
        if (mailer.remaining() <= MAILS_KEPT_FOR_SECURITY) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Máy chủ tạm thời chưa gửi được email. Vui lòng thử lại sau.");
        }
        Duration wait = limiter.tryUse(List.of(
                new Limit("code:resend:" + purpose + ":" + ip + ":" + email, 1, Duration.ofSeconds(60)),
                new Limit("code:mine:" + purpose + ":" + ip + ":" + email, 5, Duration.ofHours(1)),
                new Limit("code:email:" + purpose + ":" + email, 10, Duration.ofHours(1)),
                new Limit("code:ip:" + ip, 20, Duration.ofHours(1)),
                new Limit("code:ip-day:" + ip, 50, Duration.ofDays(1))));
        if (!wait.isZero()) throw new TooManyAttemptsException(wait);
        limiter.clear(guessKey(email, purpose, ip));
        return codes.create(email, purpose);
    }

    /** Mỗi nơi chỉ được sai ít hơn số lần làm hỏng mã, để một người lạ không phá được mã của bạn. */
    private void consumeCode(String email, Purpose purpose, String code, String ip) {
        String mine = guessKey(email, purpose, ip);
        String byIp = "guess:ip:" + ip;
        Duration wait = limiter.tryUse(List.of(
                new Limit(mine, 5, Duration.ofMinutes(15)), new Limit(byIp, 30, Duration.ofHours(1))));
        if (!wait.isZero()) throw new TooManyAttemptsException(wait);
        codes.consume(email, purpose, code);
        limiter.clear(mine);
        limiter.giveBack(byIp);
    }

    private static String guessKey(String email, Purpose purpose, String ip) {
        return "guess:" + purpose + ":" + ip + ":" + email;
    }

    private static void requireShortEnough(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Mật khẩu quá dài");
        }
    }

    private static String emailAndIpKey(String email, String ip) {
        return "login:" + ip + ":" + email;
    }

    private static String emailKey(String email) {
        return "login:email:" + email;
    }

    /** Chỉ lần sai mới bị tính vào giới hạn. */
    public AuthResponse login(LoginRequest req, String ip) {
        String email = normalize(req.email());
        String byEmailAndIp = emailAndIpKey(email, ip);
        String byEmail = emailKey(email);
        String byIp = "login:ip:" + ip;
        Duration wait = limiter.tryUse(List.of(
                new Limit(byEmailAndIp, 5, Duration.ofMinutes(15)),
                new Limit(byEmail, 30, Duration.ofHours(1)),
                new Limit(byIp, 50, Duration.ofMinutes(15))));   // rộng, vì nhiều người dùng 4G chung một IP
        if (!wait.isZero()) throw new TooManyAttemptsException(wait);

        AppUser user = users.findByEmail(email).orElse(null);
        boolean correct = encoder.matches(req.password(), user == null ? unusedHash : user.getPasswordHash());
        if (user == null || !correct) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Email hoặc mật khẩu không đúng");
        }
        limiter.clear(byEmailAndIp);
        limiter.giveBack(byEmail);
        limiter.giveBack(byIp);
        return tokenFor(user);
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private AuthResponse tokenFor(AppUser user) {
        return tokenFor(user.getId(), user.getTokenVersion());
    }

    private AuthResponse tokenFor(long userId, int tokenVersion) {
        return new AuthResponse(jwtService.generate(userId, tokenVersion), jwtService.getExpirationSeconds());
    }
}