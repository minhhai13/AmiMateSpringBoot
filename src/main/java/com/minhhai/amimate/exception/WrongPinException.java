package com.minhhai.amimate.exception;

import org.springframework.http.HttpStatus;

/** Tách riêng khỏi ApiException để chỉ trường hợp sai PIN không hoàn tác transaction, nhờ đó số lần sai được lưu. */
public class WrongPinException extends ApiException {
    public WrongPinException() {
        super(HttpStatus.BAD_REQUEST, "Mã PIN xác thực không chính xác");
    }
}
