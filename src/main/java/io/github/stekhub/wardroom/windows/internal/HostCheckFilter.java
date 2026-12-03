package io.github.stekhub.wardroom.windows.internal;

import io.github.stekhub.wardroom.platform.LogSafe;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.filter.OncePerRequestFilter;

/** Refuses requests with another {@code Host} with {@code 421}, before Spring Security (ADR 0036). */
@Slf4j
class HostCheckFilter extends OncePerRequestFilter {

    static final int MISDIRECTED_REQUEST = 421;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String host = request.getHeader("Host");
        if (!HostCheck.isAllowed(host, request.getLocalPort())) {
            log.debug("Refused a request for the host {}", LogSafe.escape(String.valueOf(host)));
            response.setStatus(MISDIRECTED_REQUEST);
            return;
        }
        filterChain.doFilter(request, response);
    }
}
