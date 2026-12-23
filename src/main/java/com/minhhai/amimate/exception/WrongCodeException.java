package com.minhhai.amimate.exception;

import org.springframework.http.HttpStatus;

/** Tách riêng để lần nhập sai không hoàn tác transaction, nhờ đó số lần sai được lưu. */
public class WrongCodeException extends ApiException {
    public WrongCodeException() {
        super(HttpStatus.BAD_REQUEST, "Mã không đúng hoặc đã hết hạn");
    }
}
