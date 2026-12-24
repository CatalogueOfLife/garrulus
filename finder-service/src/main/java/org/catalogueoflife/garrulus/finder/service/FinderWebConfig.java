package org.catalogueoflife.garrulus.finder.service;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.ReadListener;
import org.catalogueoflife.garrulus.finder.api.FinderJson;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * The web side of the contract. The JSON mapper bean is {@link FinderJson#mapper()} itself, so Spring MVC (Jackson 3) writes
 * and reads exactly what the contract tests and {@code RemoteNameFinder} use: NON_NULL, camelCase, enums by name. Boot's
 * own mapper backs off because it is {@code @ConditionalOnMissingBean}.
 */
@Configuration
public class FinderWebConfig {
  /** The most bytes of a request body. */
  public static final long MAX_BODY = 20L * 1024 * 1024;

  @Bean
  JsonMapper jsonMapper() {
    return FinderJson.mapper();
  }

  @Bean
  ApiErrors apiErrors() {
    return new ApiErrors();
  }

  /**
   * The token callers have to send. Without one the service listens on a loopback address only: it would run the finder
   * for everyone who can reach it.
   */
  @Bean
  TokenFilter tokenFilter(@Value("${finder.token:}") String token, @Value("${server.address:}") String address)
      throws UnknownHostException {
    if (token.isBlank() && (address.isBlank() || !InetAddress.getByName(address).isLoopbackAddress())) {
      throw new IllegalStateException("FINDER_SERVICE_ADDRESS " + (address.isBlank() ? "is blank (all interfaces)" : address
          + " is no loopback address") + ": set FINDER_SERVICE_TOKEN, or listen on 127.0.0.1 and reach it through an SSH tunnel");
    }
    return new TokenFilter(token);
  }

  @Bean
  BodyLimitFilter bodyLimitFilter() {
    return new BodyLimitFilter();
  }

  /** Thrown by the body stream when more than {@link #MAX_BODY} bytes are read. */
  static final class BodyTooLargeException extends IOException {
    BodyTooLargeException() {
      super("Request body is larger than " + (MAX_BODY / 1024 / 1024) + " MB");
    }
  }

  /** Answers 401 to every request without the token, before its body is read; lets everything pass without a token. */
  static final class TokenFilter extends OncePerRequestFilter implements Ordered {
    private final byte[] expected;

    TokenFilter(String token) {
      this.expected = token.isBlank() ? null : ("Bearer " + token.strip()).getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public int getOrder() {
      return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse resp, FilterChain chain)
        throws ServletException, IOException {
      String sent = req.getHeader("Authorization");
      // isEqual takes the same time wherever the two differ
      if (expected != null && (sent == null || !MessageDigest.isEqual(expected, sent.getBytes(StandardCharsets.UTF_8)))) {
        resp.setHeader("WWW-Authenticate", "Bearer");
        ApiErrors.write(resp, 401, "Send the token of this service as Authorization: Bearer");
        return;
      }
      chain.doFilter(req, resp);
    }
  }

  /** Answers 413 for a declared Content-Length over the limit, and cuts off chunked bodies that exceed it. */
  static final class BodyLimitFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse resp, FilterChain chain)
        throws ServletException, IOException {
      if (req.getContentLengthLong() > MAX_BODY) {
        ApiErrors.write(resp, 413, new BodyTooLargeException().getMessage());
        return;
      }
      chain.doFilter(new HttpServletRequestWrapper(req) {
        @Override
        public ServletInputStream getInputStream() throws IOException {
          return new Limited(super.getInputStream());
        }
      }, resp);
    }
  }

  private static final class Limited extends ServletInputStream {
    private final ServletInputStream in;
    private long read;

    Limited(ServletInputStream in) {
      this.in = in;
    }

    private void count(long n) throws IOException {
      if (n > 0 && (read += n) > MAX_BODY) throw new BodyTooLargeException();
    }

    @Override
    public int read() throws IOException {
      int b = in.read();
      if (b >= 0) count(1);
      return b;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      int n = in.read(b, off, len);
      count(n);
      return n;
    }

    @Override
    public boolean isFinished() {
      return in.isFinished();
    }

    @Override
    public boolean isReady() {
      return in.isReady();
    }

    @Override
    public void setReadListener(ReadListener l) {
      in.setReadListener(l);
    }
  }
}
