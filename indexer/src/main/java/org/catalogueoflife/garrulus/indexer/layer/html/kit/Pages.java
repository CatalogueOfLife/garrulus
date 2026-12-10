package org.catalogueoflife.garrulus.indexer.layer.html.kit;

import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jspecify.annotations.Nullable;

/** Parses a fetched page into a jsoup document, deciding the character set the way the toolkit promises. */
public final class Pages {

  private static final Pattern HEADER_CHARSET = Pattern.compile("(?i)charset\\s*=\\s*[\"']?([A-Za-z0-9_.:-]+)");
  private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");

  private Pages() {}

  /**
   * Character set order: {@code forced}; else the {@code Content-Type} header's charset (when the JVM knows it); else
   * UTF-8 when the bytes are valid UTF-8, else windows-1252. A {@code <meta>} charset is never consulted, since sites
   * that declare one often lie. A leading byte order mark is dropped; {@code base} lets {@code absUrl} resolve links.
   */
  public static Document parse(byte[] body, @Nullable String contentType, URI base, @Nullable Charset forced) {
    int start = hasUtf8Bom(body) ? 3 : 0;
    Charset cs = forced != null ? forced : headerCharset(contentType);
    if (cs == null) {
      cs = validUtf8(body, start) ? StandardCharsets.UTF_8 : WINDOWS_1252;
    }
    String html = new String(body, start, body.length - start, cs);
    if (!html.isEmpty() && html.charAt(0) == '﻿') {
      html = html.substring(1);
    }
    return Jsoup.parse(html, base.toString());
  }

  private static boolean hasUtf8Bom(byte[] b) {
    return b.length >= 3 && b[0] == (byte) 0xEF && b[1] == (byte) 0xBB && b[2] == (byte) 0xBF;
  }

  private static @Nullable Charset headerCharset(@Nullable String contentType) {
    if (contentType == null) {
      return null;
    }
    var m = HEADER_CHARSET.matcher(contentType);
    if (!m.find()) {
      return null;
    }
    try {
      return Charset.forName(m.group(1));
    } catch (IllegalArgumentException e) { // unknown or illegal name
      return null;
    }
  }

  private static boolean validUtf8(byte[] b, int from) {
    try {
      StandardCharsets.UTF_8.newDecoder()
          .onMalformedInput(CodingErrorAction.REPORT)
          .onUnmappableCharacter(CodingErrorAction.REPORT)
          .decode(ByteBuffer.wrap(b, from, b.length - from));
      return true;
    } catch (CharacterCodingException e) {
      return false;
    }
  }
}
