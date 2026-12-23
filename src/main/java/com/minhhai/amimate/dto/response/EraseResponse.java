package com.minhhai.amimate.dto.response;

/** done = false: chưa xóa kịp trong một lượt, chưa có gì thay đổi ở tài khoản và robot; gọi lại để xóa tiếp. */
public record EraseResponse(boolean done, int remaining) {
}
