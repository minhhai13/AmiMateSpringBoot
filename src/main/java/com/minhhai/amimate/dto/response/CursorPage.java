package com.minhhai.amimate.dto.response;

import java.util.List;
import java.util.function.Function;

/** Mới nhất trước; hasMore là còn dữ liệu cũ hơn, lấy tiếp bằng before = ID cuối cùng. */
public record CursorPage<T>(List<T> items, boolean hasMore) {
    /** rows được đọc dư một dòng so với size, để biết còn nữa hay không mà không phải đếm. */
    public static <R, T> CursorPage<T> of(List<R> rows, int size, Function<R, T> mapper) {
        return new CursorPage<>(rows.stream().limit(size).map(mapper).toList(), rows.size() > size);
    }
}
