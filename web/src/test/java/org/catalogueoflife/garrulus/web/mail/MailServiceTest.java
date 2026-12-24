package org.catalogueoflife.garrulus.web.mail;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.mail.internet.MimeMessage;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import org.catalogueoflife.garrulus.web.auth.CapturingMailSender;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

@ExtendWith(OutputCaptureExtension.class)
class MailServiceTest {

  @Test
  void withoutMailHostNothingIsSentAndTheAddressIsNotLogged(CapturedOutput output) {
    MailService mail = new MailService(
        new StaticListableBeanFactory().getBeanProvider(JavaMailSender.class), "Garrulus <noreply@localhost>");

    assertThat(mail.sendSignInLink("secret.person@example.org", 42L, "http://localhost:5173/signin/verify?token=t1"))
        .isFalse();
    assertThat(mail.sendSignInLink("other.person@example.org", null, "http://localhost:5173/signin/verify?token=t2"))
        .isFalse();

    assertThat(output.getOut()).contains("mail suppressed").contains("user 42").contains("new address")
        .doesNotContain("example.org").doesNotContain("token=");
  }

  /** What JavaMail really throws: a mail host that ends the dialogue at different points. */
  @Test
  void onlyALostAnswerIsUnknown() throws Exception {
    assertThat(deliverTo(null, "250 ok")).isEqualTo(MailService.Outcome.SENT);
    assertThat(deliverTo(null, "554 no")).isEqualTo(MailService.Outcome.FAILED);
    assertThat(deliverTo("550 no such user", "250 ok")).isEqualTo(MailService.Outcome.FAILED);
    assertThat(deliverTo(null, "SILENT")).isEqualTo(MailService.Outcome.UNKNOWN);
    assertThat(deliverTo(null, "CLOSE")).isEqualTo(MailService.Outcome.UNKNOWN);
    assertThat(deliverOn(1)).as("nothing listens").isEqualTo(MailService.Outcome.FAILED);
  }

  /** One dialogue with a mail host that answers RCPT and the end of the message like this. */
  static MailService.Outcome deliverTo(@Nullable String toRecipient, String toMessage) throws Exception {
    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      Thread host = Thread.ofVirtual().start(() -> {
        try (Socket s = server.accept();
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), US_ASCII))) {
          OutputStream out = s.getOutputStream();
          out.write("220 test\r\n".getBytes(US_ASCII));
          boolean data = false;
          for (String line; (line = in.readLine()) != null;) {
            if (data && !line.equals(".")) continue;
            String answer = "250 ok";
            if (data) answer = toMessage;
            else if (line.equals("DATA")) answer = "354 go on";
            else if (line.startsWith("RCPT") && toRecipient != null) answer = toRecipient;
            data = line.equals("DATA");
            if (answer.equals("CLOSE")) return;
            if (!answer.equals("SILENT")) out.write((answer + "\r\n").getBytes(US_ASCII));
          }
        } catch (IOException e) {
          // the client hung up
        }
      });
      try {
        return deliverOn(server.getLocalPort());
      } finally {
        host.join(5000);
      }
    }
  }

  static MailService.Outcome deliverOn(int port) {
    JavaMailSenderImpl sender = new JavaMailSenderImpl();
    sender.setHost("127.0.0.1");
    sender.setPort(port);
    sender.getJavaMailProperties().put("mail.smtp.timeout", "1000");
    StaticListableBeanFactory beans = new StaticListableBeanFactory();
    beans.addBean("sender", sender);
    return new MailService(beans.getBeanProvider(JavaMailSender.class), "Garrulus <noreply@localhost>")
        .deliver("someone@example.org", 7L, "Subject", "text", "<p>html</p>", Map.of());
  }

  @Test
  void deliverSetsExtraHeadersAndReportsTheOutcome(CapturedOutput output) throws Exception {
    CapturingMailSender sender = new CapturingMailSender();
    StaticListableBeanFactory beans = new StaticListableBeanFactory();
    beans.addBean("sender", sender);
    MailService mail = new MailService(beans.getBeanProvider(JavaMailSender.class), "Garrulus <noreply@localhost>");
    assertThat(mail.configured()).isTrue();

    assertThat(mail.deliver("secret.person@example.org", 7L, "Subject", "text", "<p>html</p>",
        Map.of("List-Unsubscribe", "<https://g.example/api/unsubscribe?t=7.x>",
            "List-Unsubscribe-Post", "List-Unsubscribe=One-Click"))).isEqualTo(MailService.Outcome.SENT);
    MimeMessage m = sender.sent().getFirst();
    assertThat(m.getHeader("List-Unsubscribe", null)).isEqualTo("<https://g.example/api/unsubscribe?t=7.x>");
    assertThat(m.getHeader("List-Unsubscribe-Post", null)).isEqualTo("List-Unsubscribe=One-Click");

    sender.failing(true);
    assertThat(mail.deliver("secret.person@example.org", 7L, "Subject", "text", "<p>html</p>", Map.of()))
        .isEqualTo(MailService.Outcome.FAILED);
    assertThat(output.getOut()).contains("user 7").doesNotContain("secret.person");

    // the message went out and the answer did not come back
    sender.failing(false);
    sender.losingAnswers(true);
    assertThat(mail.deliver("secret.person@example.org", 7L, "Subject", "text", "<p>html</p>", Map.of()))
        .isEqualTo(MailService.Outcome.UNKNOWN);

    MailService off = new MailService(
        new StaticListableBeanFactory().getBeanProvider(JavaMailSender.class), "Garrulus <noreply@localhost>");
    assertThat(off.configured()).isFalse();
    assertThat(off.deliver("secret.person@example.org", 7L, "Subject", "text", "<p>html</p>", Map.of()))
        .isEqualTo(MailService.Outcome.SUPPRESSED);
  }
}
