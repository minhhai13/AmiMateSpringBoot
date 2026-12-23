package com.minhhai.amimate.exception;

import org.springframework.http.HttpStatus;

import java.time.Duration;

public class TooManyAttemptsException extends ApiException {
    public TooManyAttemptsException(Duration wait) {
        super(HttpStatus.TOO_MANY_REQUESTS, "Bạn đã thử quá nhiều lần. Vui lòng thử lại sau " + readable(wait) + ".");
    }

    /** Làm tròn lên, để thử lại đúng lúc là được. */
    public static String readable(Duration wait) {
        long seconds = Math.max(1, wait.plusMillis(999).toSeconds());
        if (seconds <= 60) return seconds + " giây";
        long minutes = (seconds + 59) / 60;
        return minutes <= 60 ? minutes + " phút" : (minutes + 59) / 60 + " giờ";
    }
}
