package com.bbatdaeri.backend.error;

import com.bbatdaeri.backend.web.RequestTraceFilter;
import jakarta.servlet.http.HttpServletRequest;

public record ApiError(String code, String message, String traceId) {

    public static ApiError of(HttpServletRequest request, String code, String message) {
        return new ApiError(code, message, (String) request.getAttribute(RequestTraceFilter.TRACE_ID));
    }
}
