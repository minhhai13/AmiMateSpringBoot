package com.minhhai.amimate.service;

import com.minhhai.amimate.dto.response.AuthResponse;
import com.minhhai.amimate.dto.request.LoginRequest;
import com.minhhai.amimate.dto.request.RegisterRequest;
import com.minhhai.amimate.entity.AppUser;
import com.minhhai.amimate.exception.ApiException;
import com.minhhai.amimate.exception.TooManyAttemptsException;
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

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtService jwtService;
    private final AttemptLimiter limiter;
    /** So với hash này khi email không tồn tại, để thời gian trả lời không cho biết email nào có tài khoản. */
    private final String unusedHash;

    public AuthService(UserRepository users, PasswordEncoder encoder, JwtService jwtService, AttemptLimiter limiter) {
        this.users = users;
        this.encoder = encoder;
        this.jwtService = jwtService;
        this.limiter = limiter;
        this.unusedHash = encoder.encode(UUID.randomUUID().toString());
    }

    public AuthResponse register(RegisterRequest req) {
        if (req.password().getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Mật khẩu quá dài");
        }
        String email = normalize(req.email());
        if (users.existsByEmail(email)) {
            throw emailTaken();
        }
        AppUser user = new AppUser();
        user.setEmail(email);
        user.setPasswordHash(encoder.encode(req.password()));
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // Hai người đăng ký cùng email cùng lúc: ràng buộc UNIQUE trong database quyết định.
            throw emailTaken();
        }
        return tokenFor(user);
    }

    /** Chỉ lần sai mới bị tính vào giới hạn. */
    public AuthResponse login(LoginRequest req, String ip) {
        String email = normalize(req.email());
        String byEmailAndIp = "login:" + ip + ":" + email;
        String byEmail = "login:email:" + email;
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

    private static ApiException emailTaken() {
        return new ApiException(HttpStatus.CONFLICT, "Email đã được đăng ký");
    }

    private AuthResponse tokenFor(AppUser user) {
        return new AuthResponse(jwtService.generate(user.getId(), user.getTokenVersion()), jwtService.getExpirationSeconds());
    }
}