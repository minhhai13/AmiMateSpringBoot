package com.minhhai.amimate.controller;

import com.minhhai.amimate.dto.request.ChangePasswordRequest;
import com.minhhai.amimate.dto.request.DeleteAccountRequest;
import com.minhhai.amimate.dto.response.AuthResponse;
import com.minhhai.amimate.dto.response.EraseResponse;
import com.minhhai.amimate.service.AccountService;
import com.minhhai.amimate.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/account")
public class AccountController {
    private final AccountService accounts;
    private final AuthService auth;

    public AccountController(AccountService accounts, AuthService auth) {
        this.accounts = accounts;
        this.auth = auth;
    }

    /** Trả JWT mới, vì JWT đang dùng cũng hết hiệu lực. */
    @PostMapping("/password")
    public AuthResponse changePassword(@AuthenticationPrincipal Long userId, @Valid @RequestBody ChangePasswordRequest req) {
        return auth.changePassword(userId, req);
    }

    /** POST thay vì DELETE, vì phải gửi kèm mật khẩu trong thân request. */
    @PostMapping("/delete")
    public EraseResponse delete(@AuthenticationPrincipal Long userId, @Valid @RequestBody DeleteAccountRequest req) {
        return accounts.delete(userId, req.password());
    }
}
