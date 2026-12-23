package com.minhhai.amimate.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UnclaimDeviceRequest(@NotBlank @Size(max = 200) String password, Boolean deleteHistory) {
    /** App cũ không gửi trường này: giữ dữ liệu. */
    public boolean wantsDeletion() {
        return Boolean.TRUE.equals(deleteHistory);
    }
}
