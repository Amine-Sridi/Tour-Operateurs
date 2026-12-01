package tn.enit.touroperateur.hotel.exception;

import org.springframework.test.web.servlet.ResultMatcher;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** T26: every error body has timestamp, status, error, code, message, path (+ details). */
final class ErrorBodyMatchers {

    private ErrorBodyMatchers() {
    }

    static ResultMatcher errorBody(int httpStatus, String code, String path) {
        return ResultMatcher.matchAll(
                status().is(httpStatus),
                jsonPath("$.timestamp").isNotEmpty(),
                jsonPath("$.status").value(httpStatus),
                jsonPath("$.error").isNotEmpty(),
                jsonPath("$.code").value(code),
                jsonPath("$.message").isNotEmpty(),
                jsonPath("$.path").value(path),
                jsonPath("$.details").isArray());
    }
}
