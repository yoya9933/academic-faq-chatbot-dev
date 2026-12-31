package edu.ncku.faqchatbot.config;

import edu.ncku.faqchatbot.service.Anonymizer;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;

/**
 * Anonymous demo mode: every page and API reply passes through Anonymizer on the
 * way out, including text written by the model. Off unless CHATBOT_ANONYMOUS=true.
 */
@Component
@ConditionalOnProperty(name = "chatbot.anonymous", havingValue = "true")
public class AnonymizeFilter implements Filter {

    private final Anonymizer anonymizer;

    public AnonymizeFilter(Anonymizer anonymizer) {
        this.anonymizer = anonymizer;
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletResponse original = (HttpServletResponse) response;
        BufferedResponse buffered = new BufferedResponse(original);
        chain.doFilter(new AliasedRequest((HttpServletRequest) request, anonymizer), buffered);

        byte[] body = buffered.body();
        if (body.length == 0) {
            return;
        }
        String type = original.getContentType() == null ? "" : original.getContentType();
        if (type.contains("json")) {
            body = anonymizer.json(new String(body, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
        } else if (type.startsWith("text/") || type.contains("javascript")) {
            body = anonymizer.text(new String(body, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
        }
        original.setHeader("Cache-Control", "no-store");
        original.setContentLength(body.length);
        original.getOutputStream().write(body);
    }

    /** Maps aliases back, and hides cache validators so a named copy is never reused via 304. */
    private static final class AliasedRequest extends HttpServletRequestWrapper {
        private final Anonymizer anonymizer;

        AliasedRequest(HttpServletRequest request, Anonymizer anonymizer) {
            super(request);
            this.anonymizer = anonymizer;
        }

        @Override
        public String getHeader(String name) {
            return isCacheValidator(name) ? null : super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            return isCacheValidator(name) ? Collections.emptyEnumeration() : super.getHeaders(name);
        }

        @Override
        public long getDateHeader(String name) {
            return isCacheValidator(name) ? -1 : super.getDateHeader(name);
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            String body = new String(super.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            ByteArrayInputStream input = new ByteArrayInputStream(
                    anonymizer.restoreAliases(body).getBytes(StandardCharsets.UTF_8));
            return new ServletInputStream() {
                @Override
                public int read() {
                    return input.read();
                }

                @Override
                public boolean isFinished() {
                    return input.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException();
                }
            };
        }

        @Override
        public BufferedReader getReader() throws IOException {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }

        private static boolean isCacheValidator(String name) {
            return "If-Modified-Since".equalsIgnoreCase(name) || "If-None-Match".equalsIgnoreCase(name);
        }
    }

    /** Holds the body back until it has been anonymized. */
    private static final class BufferedResponse extends HttpServletResponseWrapper {
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private final PrintWriter writer =
                new PrintWriter(new OutputStreamWriter(buffer, StandardCharsets.UTF_8));

        BufferedResponse(HttpServletResponse response) {
            super(response);
        }

        byte[] body() {
            writer.flush();
            return buffer.toByteArray();
        }

        @Override
        public ServletOutputStream getOutputStream() {
            return new ServletOutputStream() {
                @Override
                public void write(int value) {
                    buffer.write(value);
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setWriteListener(WriteListener listener) {
                    throw new UnsupportedOperationException();
                }
            };
        }

        @Override
        public PrintWriter getWriter() {
            return writer;
        }

        @Override
        public void flushBuffer() {
            // Committing now would send headers before the body length is known.
        }
    }
}
