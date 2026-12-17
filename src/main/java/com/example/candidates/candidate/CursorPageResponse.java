package com.example.candidates.candidate;

import java.util.List;

public record CursorPageResponse<T>(
        List<T> content,
        int size,
        boolean hasMore,
        String nextCursor
) {
}
