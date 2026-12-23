package com.minhhai.amimate.service;

import com.minhhai.amimate.dto.request.ClaimDeviceRequest;
import com.minhhai.amimate.dto.response.DeviceProvisionedResponse;
import com.minhhai.amimate.dto.response.DeviceResponse;
import com.minhhai.amimate.dto.response.EraseResponse;
import com.minhhai.amimate.entity.AppUser;
import com.minhhai.amimate.entity.Device;
import com.minhhai.amimate.exception.ApiException;
import com.minhhai.amimate.exception.WrongPinException;
import com.minhhai.amimate.repository.DeviceRepository;
import com.minhhai.amimate.repository.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class DeviceService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int MAX_WRONG_PINS = 5;
    private static final Duration PIN_LOCK = Duration.ofMinutes(15);

    private final DeviceRepository devices;
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final PasswordGuard passwords;
    private final HistoryEraser eraser;
    private final ChatStore store;
    private final SyncState state;
    private final TransactionTemplate tx;
    private final Clock clock;

    DeviceService(DeviceRepository devices, UserRepository users, PasswordEncoder encoder,
                         PasswordGuard passwords, HistoryEraser eraser, ChatStore store, SyncState state,
                         TransactionTemplate tx, Clock clock) {
        this.devices = devices;
        this.users = users;
        this.encoder = encoder;
        this.passwords = passwords;
        this.eraser = eraser;
        this.store = store;
        this.state = state;
        this.tx = tx;
        this.clock = clock;
    }

    /**
     * Đăng ký robot đã được nạp firmware từ Xiaozhi. deviceId chính là agentId của Xiaozhi;
     * PIN do BE sinh và chỉ trả về một lần để in lên hộp.
     */
    public DeviceProvisionedResponse provision(String agentId, String name) {
        long id = Long.parseLong(agentId);
        if (devices.existsByAgentId(id)) {
            throw alreadyProvisioned();
        }

        String rawPin = String.format("%06d", RANDOM.nextInt(1_000_000));

        Device device = new Device();
        device.setAgentId(id);
        device.setName(name != null && !name.isBlank() ? name : Device.DEFAULT_NAME);
        device.setPinHash(encoder.encode(rawPin));
        try {
            devices.saveAndFlush(device);
        } catch (DataIntegrityViolationException e) {
            throw alreadyProvisioned();
        }

        return new DeviceProvisionedResponse(device.getAgentId().toString(), device.getName(), rawPin);
    }

    /**
     * Sai PIN vẫn phải lưu số lần sai, nên WrongPinException không được hoàn tác transaction.
     * Không gọi hàm này từ bên trong một transaction khác: transaction ngoài sẽ hoàn tác số đếm.
     */
    @Transactional(noRollbackFor = WrongPinException.class)
    public DeviceResponse claimDevice(long userId, ClaimDeviceRequest req) {
        // JWT còn hạn nhưng tài khoản đã bị xóa: 401 để app đăng xuất.
        // Khóa tài khoản trước robot, cùng thứ tự với khi xóa tài khoản.
        AppUser user = users.findByIdForUpdate(userId).orElseThrow(PasswordGuard::accountGone);
        Device device = devices.findByAgentIdForUpdate(Long.valueOf(req.deviceId()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy thiết bị này trong hệ thống"));
        if (device.getOwner() != null) {
            if (device.getOwner().getId() == userId) {
                return DeviceResponse.from(device);   // bấm lại sau khi mất mạng: lần trước đã thành công
            }
            throw new ApiException(HttpStatus.CONFLICT, "Robot này đã được liên kết với tài khoản khác");
        }

        Instant now = clock.instant();
        if (device.getPinLockedUntil() != null) {
            if (now.isBefore(device.getPinLockedUntil())) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                        "Nhập sai PIN quá nhiều lần. Vui lòng thử lại sau 15 phút.");
            }
            clearWrongPins(device);
        }

        if (!encoder.matches(req.pinCode(), device.getPinHash())) {
            device.setFailedPinAttempts(device.getFailedPinAttempts() + 1);
            if (device.getFailedPinAttempts() >= MAX_WRONG_PINS) {
                device.setPinLockedUntil(now.plus(PIN_LOCK));
            }
            throw new WrongPinException();
        }

        clearWrongPins(device);
        device.setOwner(user);
        device.setClaimedAt(now);
        return DeviceResponse.from(device);
    }

    /** Gỡ robot, giữ nguyên PIN và lịch sử chat. Người lạ nhận 404 và không làm tăng số lần sai mật khẩu. */
    public void unclaim(long userId, long agentId, String password) {
        requireOwned(userId, agentId);
        passwords.check(userId, password);
        tx.executeWithoutResult(s -> {
            Device device = lockOwned(userId, agentId);
            // Đang xóa dở từ điện thoại khác: gỡ lúc này thì chat cũ còn lại, và chủ mới có thể bị xóa nhầm.
            if (state.isErasing(device.getId())) throw HistoryEraser.busy();
            release(device);
        });
    }

    /** Như trên, nhưng xóa vĩnh viễn chat và trí nhớ. Chưa xóa xong thì robot vẫn thuộc về chủ hiện tại. */
    public EraseResponse eraseAndUnclaim(long userId, long agentId, String password) {
        var robot = new HistoryEraser.Robot(requireOwned(userId, agentId).getId(), agentId);
        passwords.check(userId, password);
        return eraser.eraseAll(List.of(robot), () -> requireStillOwned(userId, agentId),
                () -> tx.executeWithoutResult(s -> {
                    Device device = lockOwned(userId, agentId);
                    store.deleteHistory(device.getId());
                    device.setName(Device.DEFAULT_NAME);   // tên do chủ cũ đặt cũng là dữ liệu của họ
                    release(device);
                }));
    }

    /**
     * Gọi khi đang giữ robot để xóa. Khóa dòng để chờ một lần gỡ đang làm dở; sau đó mọi lần gỡ khác đều thấy
     * robot đang bị giữ, nên chủ không đổi được cho đến khi xóa xong.
     */
    void requireStillOwned(long userId, long agentId) {
        tx.executeWithoutResult(s -> lockOwned(userId, agentId));
    }

    private Device lockOwned(long userId, long agentId) {
        return devices.findByAgentIdForUpdate(agentId)
                .filter(d -> d.getOwner() != null && d.getOwner().getId() == userId)
                .orElseThrow(DeviceService::notFound);
    }

    private static void release(Device device) {
        device.setOwner(null);
        device.setClaimedAt(null);
    }

    public DeviceResponse rename(long userId, long agentId, String name) {
        return tx.execute(s -> {
            Device device = lockOwned(userId, agentId);
            device.setName(name.strip());
            return DeviceResponse.from(device);
        });
    }

    public List<DeviceResponse> listMine(long userId) {
        return devices.findByOwner_IdOrderByCreatedAtDesc(userId).stream()
                .map(DeviceResponse::from)
                .toList();
    }

    public Optional<Device> findOwned(long userId, long agentId) {
        return devices.findByAgentIdAndOwner_Id(agentId, userId);
    }

    /** Không tồn tại và không phải của mình đều trả 404, để không lộ robot nào có thật. */
    public Device requireOwned(long userId, long agentId) {
        return findOwned(userId, agentId).orElseThrow(DeviceService::notFound);
    }

    private static void clearWrongPins(Device device) {
        device.setFailedPinAttempts(0);
        device.setPinLockedUntil(null);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "Không tìm thấy thiết bị hoặc bạn không có quyền truy cập");
    }

    private static ApiException alreadyProvisioned() {
        return new ApiException(HttpStatus.CONFLICT, "Robot này đã được đăng ký");
    }
}
