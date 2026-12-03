package com.aiinterview.platform.common;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Sinh {@code requestId} cho mọi request và gắn vào MDC + request attribute + header.
 *
 * <p>Giá trị <b>luôn</b> do server sinh ({@link UUID#randomUUID()}), không lấy từ
 * client, nên client không thể ghi đè hay làm nhiễu log (AC-IDEMP-01/Q-k). MDC được
 * xoá trong {@code finally} để thread pool không mang requestId cũ sang request khác.</p>
 *
 * <p>Thứ tự filter: đăng ký trước {@code SecurityContextHolderFilter} trong chuỗi của
 * {@code JwtSecurityConfig}, tức là chạy trước {@code JwtFilter} nên log của cả bước
 * xác thực đều có requestId; thứ tự các filter xác thực khác không đổi.</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

    /** Khoá MDC để mọi dòng log JSON đều có {@code requestId}. */
    public static final String MDC_KEY = "requestId";

    /** Tên request attribute cho controller/service đọc lại khi cần. */
    public static final String ATTRIBUTE = "aiinterview.requestId";

    /** Header trả về client để hỗ trợ tra cứu khiếu nại. */
    public static final String HEADER = "X-Request-Id";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String requestId = UUID.randomUUID().toString();
        MDC.put(MDC_KEY, requestId);
        request.setAttribute(ATTRIBUTE, requestId);
        response.setHeader(HEADER, requestId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    /** requestId của request đang chạy, hoặc null nếu ngoài HTTP request. */
    public static String currentRequestId() {
        return MDC.get(MDC_KEY);
    }
}
