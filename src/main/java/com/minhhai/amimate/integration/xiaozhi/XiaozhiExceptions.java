package com.minhhai.amimate.integration.xiaozhi;

import com.minhhai.amimate.exception.ApiException;
import org.springframework.http.HttpStatus;

/** Không lỗi nào dùng mã 401, vì app tự đăng xuất khi nhận 401. */
public final class XiaozhiExceptions {
    private static final String RETRY_LATER = "Không thể tải dữ liệu từ Xiaozhi. Vui lòng thử lại sau.";

    private XiaozhiExceptions() {}

    /** Mất mạng, quá giờ hoặc Xiaozhi đang lỗi: lần sau có thể được. */
    public static class Unavailable extends ApiException {
        public Unavailable() {
            super(HttpStatus.BAD_GATEWAY, RETRY_LATER);
        }
    }

    /** Xiaozhi đã trả lời, nhưng dữ liệu không dùng được. */
    public static class BadData extends ApiException {
        public BadData() {
            super(HttpStatus.BAD_GATEWAY, RETRY_LATER);
        }
    }

    /** Token thiếu, hết hạn hoặc bị từ chối: phải thay token trên máy chủ. */
    public static class TokenRejected extends ApiException {
        public TokenRejected() {
            super(HttpStatus.SERVICE_UNAVAILABLE,
                    "Máy chủ chưa kết nối được với Xiaozhi. Vui lòng liên hệ quản trị viên.");
        }
    }

    /** Hết thời gian của cả lượt nên không gọi nữa. */
    public static class DeadlineReached extends ApiException {
        public DeadlineReached() {
            super(HttpStatus.BAD_GATEWAY, RETRY_LATER);
        }
    }
}
