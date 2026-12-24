package org.catalogueoflife.garrulus.web.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Refuses a request body over the limit with a 413, before the CSRF check and before a controller parses it: neither
 * Tomcat nor Spring limits a JSON body, and the admin token is checked only after the body has been read, so anyone
 * could fill the heap. The largest body the API takes is the 5000 ids of {@code bulk-collection}, at most 40 KB or so.
 */
final class BodyLimitFilter extends OncePerRequestFilter {

  static final int LIMIT = 64 * 1024;
  static final int ADMIN_LIMIT = 1024 * 1024;

  private static final RequestMatcher ADMIN = PathPatternRequestMatcher.withDefaults().matcher("/api/admin/**");

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    int limit = ADMIN.matches(request) ? ADMIN_LIMIT : LIMIT;
    if (request.getContentLengthLong() > limit) {
      refuse(response, limit);
      return;
    }
    // a chunked body does not tell its length: read it here. Not a form's: Tomcat parses that itself, up to 2 MB
    if (request.getHeader(HttpHeaders.TRANSFER_ENCODING) != null && !isForm(request)) {
      byte[] body = request.getInputStream().readNBytes(limit + 1);
      if (body.length > limit) {
        refuse(response, limit);
        return;
      }
      chain.doFilter(new ReadRequest(request, body), response);
      return;
    }
    chain.doFilter(request, response);
  }

  private static boolean isForm(HttpServletRequest request) {
    String type = request.getContentType();
    return type != null && type.toLowerCase(java.util.Locale.ROOT)
        .startsWith(MediaType.APPLICATION_FORM_URLENCODED_VALUE);
  }

  private static void refuse(HttpServletResponse response, int limit) throws IOException {
    EmailLinkLoginHandler.write(response, HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE,
        "{\"status\":413,\"error\":\"the request is larger than " + limit + " bytes\"}");
  }

  /** The request with the body that was read already. */
  private static final class ReadRequest extends HttpServletRequestWrapper {

    private final ByteArrayInputStream body;

    ReadRequest(HttpServletRequest request, byte[] body) {
      super(request);
      this.body = new ByteArrayInputStream(body);
    }

    @Override
    public ServletInputStream getInputStream() {
      return new ServletInputStream() {
        @Override
        public int read() {
          return body.read();
        }

        @Override
        public int read(byte[] b, int off, int len) {
          return body.read(b, off, len);
        }

        @Override
        public boolean isFinished() {
          return body.available() == 0;
        }

        @Override
        public boolean isReady() {
          return true;
        }

        @Override
        public void setReadListener(ReadListener listener) {
          throw new UnsupportedOperationException("the body is read already");
        }
      };
    }

    @Override
    public BufferedReader getReader() {
      String encoding = getCharacterEncoding();
      return new BufferedReader(new InputStreamReader(getInputStream(),
          encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding)));
    }
  }
}
