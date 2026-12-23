package com.minhhai.amimate.controller;

import com.minhhai.amimate.dto.request.DeleteAccountRequest;
import com.minhhai.amimate.dto.response.EraseResponse;
import com.minhhai.amimate.service.AccountService;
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

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    /** POST thay vì DELETE, vì phải gửi kèm mật khẩu trong thân request. */
    @PostMapping("/delete")
    public EraseResponse delete(@AuthenticationPrincipal Long userId, @Valid @RequestBody DeleteAccountRequest req) {
        return accounts.delete(userId, req.password());
    }
}
