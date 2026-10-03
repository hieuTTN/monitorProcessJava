package com.app.monitorprocess.dto;

import java.util.List;

public record PageResult<T>(
        List<T> items,
        long totalItems,
        int pageIndex,
        int pageSize
) {
}
