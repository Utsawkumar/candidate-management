package com.example.candidates.dto;

import java.util.List;

public record CursorPageResponse<T>(
        List<T> content,
        int size,
        boolean hasMore,
        String nextCursor
) {
}
