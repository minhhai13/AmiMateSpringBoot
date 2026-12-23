package com.minhhai.amimate.service;

import com.minhhai.amimate.dto.response.AuthResponse;
import com.minhhai.amimate.dto.request.LoginRequest;
import com.minhhai.amimate.dto.request.RegisterRequest;
import com.minhhai.amimate.entity.AppUser;
import com.minhhai.amimate.exception.ApiException;
import com.minhhai.amimate.repository.UserRepository;
import com.minhhai.amimate.security.JwtService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

@Service
public class AuthService {
    /** BCrypt chỉ nhận tối đa 72 byte; một chữ tiếng Việt có thể chiếm 3 byte. */
    private static final int MAX_PASSWORD_BYTES = 72;

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtService jwtService;

    public AuthService(UserRepository users, PasswordEncoder encoder, JwtService jwtService) {
        this.users = users;
        this.encoder = encoder;
        this.jwtService = jwtService;
    }

    public AuthResponse register(RegisterRequest req) {
        if (req.password().getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Mật khẩu quá dài");
        }
        String email = req.email().trim().toLowerCase();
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

    public AuthResponse login(LoginRequest req) {
        String email = req.email().trim().toLowerCase();
        AppUser user = users.findByEmail(email)
                .filter(u -> encoder.matches(req.password(), u.getPasswordHash()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Email hoặc mật khẩu không đúng"));
        return tokenFor(user);
    }

    private static ApiException emailTaken() {
        return new ApiException(HttpStatus.CONFLICT, "Email đã được đăng ký");
    }

    private AuthResponse tokenFor(AppUser user) {
        return new AuthResponse(jwtService.generate(user.getId()), jwtService.getExpirationSeconds());
    }
}