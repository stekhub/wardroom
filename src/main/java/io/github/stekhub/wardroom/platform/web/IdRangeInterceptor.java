package io.github.stekhub.wardroom.platform.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Answers a request whose address names an ID that no row can have with {@code 404}.
 *
 * <p>The IDs of the database are 32-bit numbers. An ID from an address is read as a 64-bit number and narrowed
 * where the database is asked; without this check, {@code /api/groups/4294967297} would be answered as
 * {@code /api/groups/1}. An ID in a query parameter or in a request body is checked by the code that reads it.
 */
class IdRangeInterceptor implements HandlerInterceptor {

    private static final Pattern WHOLE_NUMBER = Pattern.compile("-?\\d+");
    private static final String ID_SUFFIX = "Id";
    /** An ID in the range has at most ten digits, and a sign. */
    private static final int MAX_LENGTH = 11;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Object pathVariables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        if (pathVariables instanceof Map<?, ?> variables) {
            variables.forEach((name, value) -> requireInRange(String.valueOf(name), String.valueOf(value)));
        }
        return true;
    }

    private static void requireInRange(String name, String value) {
        if (!name.endsWith(ID_SUFFIX) || !WHOLE_NUMBER.matcher(value).matches()) {
            // Not an ID, or not a number: the handler says what is wrong with it.
            return;
        }
        if (value.length() > MAX_LENGTH || Long.parseLong(value) != (int) Long.parseLong(value)) {
            throw new ErrorResponseException(HttpStatus.NOT_FOUND,
                    ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Nothing has this ID."), null);
        }
    }
}
