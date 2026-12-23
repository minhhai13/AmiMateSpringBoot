package com.minhhai.amimate.service;

import com.minhhai.amimate.dto.response.EraseResponse;
import com.minhhai.amimate.entity.AppUser;
import com.minhhai.amimate.entity.Device;
import com.minhhai.amimate.exception.ApiException;
import com.minhhai.amimate.mail.MailTemplates;
import com.minhhai.amimate.mail.Mailer;
import com.minhhai.amimate.repository.DeviceRepository;
import com.minhhai.amimate.repository.UserRepository;
import com.minhhai.amimate.service.HistoryEraser.Robot;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class AccountService {
    private final PasswordGuard passwords;
    private final HistoryEraser eraser;
    private final ChatStore store;
    private final UserRepository users;
    private final DeviceRepository devices;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Mailer mailer;

    AccountService(PasswordGuard passwords, HistoryEraser eraser, ChatStore store, UserRepository users,
                   DeviceRepository devices, JdbcTemplate jdbc, TransactionTemplate tx, Mailer mailer) {
        this.passwords = passwords;
        this.eraser = eraser;
        this.store = store;
        this.users = users;
        this.devices = devices;
        this.jdbc = jdbc;
        this.tx = tx;
        this.mailer = mailer;
    }

    /** Xóa tài khoản cùng chat và trí nhớ của mọi robot. Robot và PIN còn lại để người khác liên kết. */
    public EraseResponse delete(long userId, String password) {
        passwords.check(userId, password);
        List<Robot> robots = devices.findByOwner_IdOrderById(userId).stream().map(AccountService::robot).toList();
        var email = new AtomicReference<String>();
        EraseResponse result = eraser.eraseAll(robots, () -> email.set(tx.execute(s -> deleteLocally(userId, robots))));
        if (result.done()) mailer.send(email.get(), MailTemplates.accountDeleted());
        return result;
    }

    /** Khóa tài khoản trước, robot sau, cùng thứ tự với khi liên kết robot, để hai bên không chờ nhau mãi. */
    private String deleteLocally(long userId, List<Robot> erased) {
        AppUser user = users.findByIdForUpdate(userId).orElseThrow(PasswordGuard::accountGone);
        List<Device> owned = devices.findOwnedForUpdate(userId);
        if (!erased.containsAll(owned.stream().map(AccountService::robot).toList())) {
            // Vừa liên kết thêm robot từ điện thoại khác: robot đó chưa được xóa bên Xiaozhi.
            throw new ApiException(HttpStatus.CONFLICT, "Danh sách robot vừa thay đổi. Vui lòng thử lại.");
        }
        for (Device device : owned) {
            store.deleteHistory(device.getId());
            device.setOwner(null);
            device.setClaimedAt(null);
        }
        devices.flush();
        String email = user.getEmail();
        jdbc.update("delete from email_code where email = ?", email);
        users.delete(user);
        return email;
    }

    private static Robot robot(Device device) {
        return new Robot(device.getId(), device.getAgentId());
    }
}
