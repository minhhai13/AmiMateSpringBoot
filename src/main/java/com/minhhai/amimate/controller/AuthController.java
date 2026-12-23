package com.minhhai.amimate.controller;

import com.minhhai.amimate.dto.response.AuthResponse;
import com.minhhai.amimate.dto.request.EmailRequest;
import com.minhhai.amimate.dto.request.LoginRequest;
import com.minhhai.amimate.dto.request.ResetPasswordRequest;
import com.minhhai.amimate.dto.request.RegisterRequest;
import com.minhhai.amimate.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register/code")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void registerCode(@Valid @RequestBody EmailRequest req, HttpServletRequest http) {
        authService.sendRegisterCode(req.email(), http.getRemoteAddr());
    }

    @PostMapping("/password/code")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void resetCode(@Valid @RequestBody EmailRequest req, HttpServletRequest http) {
        authService.sendResetCode(req.email(), http.getRemoteAddr());
    }

    @PostMapping("/password/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@Valid @RequestBody ResetPasswordRequest req, HttpServletRequest http) {
        authService.resetPassword(req, http.getRemoteAddr());
    }

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest req, HttpServletRequest http) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(req, http.getRemoteAddr()));
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest req, HttpServletRequest http) {
        return authService.login(req, http.getRemoteAddr());
    }
}