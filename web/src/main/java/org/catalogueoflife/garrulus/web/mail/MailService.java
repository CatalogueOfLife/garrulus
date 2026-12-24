package org.catalogueoflife.garrulus.web.mail;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.io.IOException;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

/**
 * Best-effort outgoing mail (adapted from Blixa's EmailService), multipart text and HTML. Sends only when a
 * JavaMailSender is configured ({@code spring.mail.host}); otherwise it logs "mail suppressed". Logs name the
 * recipient by account id ("new address" before there is one), never by address, and never throw.
 */
@Service
public class MailService {

  private static final Logger LOG = LoggerFactory.getLogger(MailService.class);

  /** What a request whose mail did not go out answers (503). */
  public static final String NOT_SENT = "the mail could not be sent, try again later";

  private final ObjectProvider<JavaMailSender> sender;
  private final String from;

  public MailService(ObjectProvider<JavaMailSender> sender, @Value("${garrulus.mail.from}") String from) {
    this.sender = sender;
    this.from = from;
  }

  /** What became of a message. */
  public enum Outcome {
    /** Handed to the mail host. */
    SENT,
    /** Not sent: no mail host is configured ({@code spring.mail.host}). */
    SUPPRESSED,
    /** The mail host refused it or could not be reached. */
    FAILED,
    /** The connection broke or timed out while the message was sent: the mail host may have taken it. */
    UNKNOWN
  }

  /** True when a mail host is configured, so mails can go out at all. */
  public boolean configured() {
    return sender.getIfAvailable() != null;
  }

  /** True if the message was handed to the mail host. */
  public boolean send(String to, @Nullable Long userId, String subject, String text, String html) {
    return deliver(to, userId, subject, text, html, Map.of()) == Outcome.SENT;
  }

  /** Sends a multipart text and HTML message with extra headers (e.g. List-Unsubscribe); never throws. */
  public Outcome deliver(String to, @Nullable Long userId, String subject, String text, String html,
      Map<String, String> headers) {
    String recipient = userId == null ? "new address" : "user " + userId;
    JavaMailSender s = sender.getIfAvailable();
    if (s == null) {
      LOG.info("mail suppressed (no spring.mail.host): \"{}\" to {}", subject, recipient);
      return Outcome.SUPPRESSED;
    }
    try {
      MimeMessage message = s.createMimeMessage();
      MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
      helper.setFrom(from);
      helper.setTo(to);
      helper.setSubject(subject);
      helper.setText(text, html);
      for (Map.Entry<String, String> h : headers.entrySet()) {
        message.setHeader(h.getKey(), h.getValue());
      }
      s.send(message);
      LOG.info("mail \"{}\" sent to {}", subject, recipient);
      return Outcome.SENT;
    } catch (MessagingException | MailException e) {
      // the exception message may quote the address: log its type only
      Outcome outcome = maybeSent(e) ? Outcome.UNKNOWN : Outcome.FAILED;
      LOG.warn("mail \"{}\" to {} failed ({}): {}", subject, recipient, outcome, e.getClass().getSimpleName());
      return outcome;
    }
  }

  /**
   * True unless the mail host certainly did not take the message: JavaMail does not tell whether the connection was lost
   * before the message or after it, while the answer was awaited.
   */
  private static boolean maybeSent(Exception e) {
    if (!(e instanceof MailSendException send)) {
      return false; // no login, or no valid message
    }
    Exception[] ofMessage = send.getMessageExceptions();
    if (ofMessage.length == 0) {
      return send.getCause() != null; // only closing the connection failed
    }
    if (ofMessage[0] == send.getCause()) {
      return false; // never connected
    }
    return ofMessage[0].getCause() instanceof IOException
        // what JavaMail reports as the answer when the host closed the connection instead
        || "[EOF]".equals(ofMessage[0].getMessage());
  }

  /** The email sign-in link: works once, for 15 minutes. */
  public boolean sendSignInLink(String to, @Nullable Long userId, String link) {
    String text = """
        Hello,

        use this link to sign in to Garrulus. It works once and expires in 15 minutes:

        %s

        If you did not ask to sign in, you can ignore this email.

        Garrulus, the name-literature index of the Catalogue of Life
        """.formatted(link);
    String href = HtmlUtils.htmlEscape(link);
    String html = """
        <!doctype html>
        <html><body style="font-family: sans-serif; line-height: 1.5">
        <p>Hello,</p>
        <p>use this link to sign in to Garrulus. It works once and expires in 15 minutes:</p>
        <p><a href="%s">Sign in to Garrulus</a></p>
        <p>If you did not ask to sign in, you can ignore this email.</p>
        <p>Garrulus, the name-literature index of the Catalogue of Life</p>
        </body></html>
        """.formatted(href);
    return send(to, userId, "Your Garrulus sign-in link", text, html);
  }

  /** The link that confirms a new address of an account: goes to the new address, expires in 24 hours. */
  public boolean sendVerifyEmail(String to, long userId, String link) {
    String text = """
        Hello,

        use this link to confirm this address for your Garrulus account. It expires in 24 hours:

        %s

        Open it in the browser you are signed in with. If you did not ask for this, you can ignore this email.

        Garrulus, the name-literature index of the Catalogue of Life
        """.formatted(link);
    String href = HtmlUtils.htmlEscape(link);
    String html = """
        <!doctype html>
        <html><body style="font-family: sans-serif; line-height: 1.5">
        <p>Hello,</p>
        <p>use this link to confirm this address for your Garrulus account. It expires in 24 hours:</p>
        <p><a href="%s">Confirm my address</a></p>
        <p>Open it in the browser you are signed in with. If you did not ask for this, you can ignore this email.</p>
        <p>Garrulus, the name-literature index of the Catalogue of Life</p>
        </body></html>
        """.formatted(href);
    return send(to, userId, "Confirm your address for Garrulus", text, html);
  }

  /**
   * The one mail about a registered journal: an admin accepted it ({@code accepted}: it is now harvested) or declined
   * it. The title (from the journal services) and the input (typed by the user) are escaped in the html part and kept
   * to one line in the subject.
   */
  public Outcome sendRegistrationDecision(String to, long userId, @Nullable String title, String input,
      boolean accepted, String link) {
    String name = oneLine(title == null || title.isBlank() ? input : title, 150);
    String subject = "Your registered journal " + name + (accepted ? " is now harvested" : " will not be harvested");
    String what = accepted
        ? "is now harvested: Garrulus names and indexes its new papers, and you can follow it."
        : "will not be harvested: the editors decided against it for now. Thank you for the suggestion.";
    String text = """
        Hello,

        the journal you registered, %s (%s), %s

        %s

        Garrulus, the name-literature index of the Catalogue of Life
        """.formatted(name, oneLine(input, 2000), what, link);
    String html = """
        <!doctype html>
        <html><body style="font-family: sans-serif; line-height: 1.5">
        <p>Hello,</p>
        <p>the journal you registered, %s (%s), %s</p>
        <p><a href="%s">%s</a></p>
        <p>Garrulus, the name-literature index of the Catalogue of Life</p>
        </body></html>
        """.formatted(HtmlUtils.htmlEscape(name), HtmlUtils.htmlEscape(oneLine(input, 2000)), what,
        HtmlUtils.htmlEscape(link), HtmlUtils.htmlEscape(name));
    return deliver(to, userId, subject, text, html, Map.of());
  }

  /** Control characters (line breaks included) as spaces, whitespace collapsed, at most {@code max} code points. */
  static String oneLine(String s, int max) {
    String t = s.replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
    return t.codePointCount(0, t.length()) <= max ? t : t.substring(0, t.offsetByCodePoints(0, max - 1)) + "\u2026";
  }

  /** A notice for the admins (plain text; the html part repeats it); the body's line breaks are kept. */
  public Outcome sendAdminNotice(String to, long userId, String subject, String body) {
    String html = "<!doctype html>\n<html><body style=\"font-family: sans-serif; line-height: 1.5\">\n<p>"
        + HtmlUtils.htmlEscape(body).replace("\n\n", "</p>\n<p>").replace("\n", "<br>") + "</p>\n</body></html>\n";
    return deliver(to, userId, subject, body, html, Map.of());
  }
}
