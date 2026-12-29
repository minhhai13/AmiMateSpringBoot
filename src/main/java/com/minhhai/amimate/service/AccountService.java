package com.minhhai.amimate.service;

import com.minhhai.amimate.dto.response.EraseResponse;
import com.minhhai.amimate.entity.AppUser;
import com.minhhai.amimate.exception.ApiException;
import com.minhhai.amimate.mail.MailTemplates;
import com.minhhai.amimate.mail.Mailer;
import com.minhhai.amimate.repository.DeviceRepository;
import com.minhhai.amimate.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AccountService {
    private final PasswordGuard passwords;
    private final DeviceService deviceService;
    private final UserRepository users;
    private final DeviceRepository devices;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Mailer mailer;

    AccountService(PasswordGuard passwords, DeviceService deviceService, UserRepository users,
                   DeviceRepository devices, JdbcTemplate jdbc, TransactionTemplate tx, Mailer mailer) {
        this.passwords = passwords;
        this.deviceService = deviceService;
        this.users = users;
        this.devices = devices;
        this.jdbc = jdbc;
        this.tx = tx;
        this.mailer = mailer;
    }

    /** Xóa tài khoản cùng chat của mọi robot. Robot và PIN còn lại để người khác liên kết. */
    public EraseResponse delete(long userId, String password) {
        int tokenVersion = passwords.check(userId, password);
        mailer.send(tx.execute(s -> deleteAll(userId, tokenVersion)), MailTemplates.accountDeleted());
        return new EraseResponse(true, 0);
    }

    /** Khóa tài khoản trước, robot sau, cùng thứ tự với khi liên kết robot, để hai bên không chờ nhau mãi. */
    private String deleteAll(long userId, int tokenVersion) {
        AppUser user = users.findByIdForUpdate(userId).orElseThrow(PasswordGuard::accountGone);
        if (user.getTokenVersion() != tokenVersion) {
            // Chủ thật vừa đặt lại mật khẩu, có thể vì người đang xóa không phải là mình.
            throw new ApiException(HttpStatus.CONFLICT, "Mật khẩu vừa được đổi. Vui lòng đăng nhập lại.");
        }
        devices.findOwnedForUpdate(userId).forEach(deviceService::eraseAndRelease);
        devices.flush();
        String email = user.getEmail();
        jdbc.update("delete from email_code where email = ?", email);
        users.delete(user);
        return email;
    }
}
