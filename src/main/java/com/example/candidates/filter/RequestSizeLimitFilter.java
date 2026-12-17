package com.example.candidates.filter;

import com.example.candidates.exception.PayloadTooLargeException;
import com.example.candidates.exception.ProblemDetailWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Guards against oversized JSON payloads (both Content-Length and chunked transfer encoding).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class RequestSizeLimitFilter extends OncePerRequestFilter {

    private final long maxBodyBytes;
    private final ProblemDetailWriter problemDetailWriter;

    public RequestSizeLimitFilter(
            @Value("${app.request-limits.max-body-bytes:65536}") long maxBodyBytes,
            ProblemDetailWriter problemDetailWriter) {
        this.maxBodyBytes = maxBodyBytes;
        this.problemDetailWriter = problemDetailWriter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        long contentLength = request.getContentLengthLong();
        if (contentLength > maxBodyBytes) {
            problemDetailWriter.write(request, response, HttpStatus.PAYLOAD_TOO_LARGE,
                    "Request payload exceeds the maximum allowed size of " + maxBodyBytes + " bytes.");
            return;
        }

        HttpServletRequest wrapped = new BoundedBodyRequestWrapper(request, maxBodyBytes);
        filterChain.doFilter(wrapped, response);
    }

    private static final class BoundedBodyRequestWrapper extends HttpServletRequestWrapper {
        private final long maxBytes;

        BoundedBodyRequestWrapper(HttpServletRequest request, long maxBytes) {
            super(request);
            this.maxBytes = maxBytes;
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            ServletInputStream delegate = super.getInputStream();
            return new ServletInputStream() {
                private long bytesRead = 0;

                @Override
                public int read() throws IOException {
                    int b = delegate.read();
                    if (b != -1) {
                        incrementAndCheck(1);
                    }
                    return b;
                }

                @Override
                public int read(byte[] b, int off, int len) throws IOException {
                    int count = delegate.read(b, off, len);
                    if (count > 0) {
                        incrementAndCheck(count);
                    }
                    return count;
                }

                private void incrementAndCheck(int delta) {
                    bytesRead += delta;
                    if (bytesRead > maxBytes) {
                        throw new PayloadTooLargeException(
                                "Request payload exceeds the maximum allowed size of " + maxBytes + " bytes.");
                    }
                }

                @Override
                public boolean isFinished() { return delegate.isFinished(); }

                @Override
                public boolean isReady() { return delegate.isReady(); }

                @Override
                public void setReadListener(ReadListener readListener) {
                    delegate.setReadListener(readListener);
                }
            };
        }
    }
}
