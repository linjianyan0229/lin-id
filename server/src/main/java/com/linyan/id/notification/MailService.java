package com.linyan.id.notification;

import com.linyan.id.common.ApiException;
import com.linyan.id.settings.SystemSettingsService;
import com.linyan.id.settings.SystemSettingsService.MailSettings;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.*;
import org.springframework.stereotype.Service;

@Service
public class MailService {
  private final JavaMailSender defaultSender;
  private final String defaultFrom, origin;
  private final SystemSettingsService settings;

  public MailService(
      JavaMailSender sender,
      @Value("${id.mail-from}") String from,
      @Value("${id.origin}") String origin,
      SystemSettingsService settings) {
    this.defaultSender = sender;
    this.defaultFrom = from;
    this.origin = origin;
    this.settings = settings;
  }

  private JavaMailSender buildSender(MailSettings c) {
    if (!c.enabled()) return defaultSender;
    var sender = new JavaMailSenderImpl();
    sender.setHost(c.host());
    sender.setPort(c.port());
    sender.setDefaultEncoding("UTF-8");
    if (c.auth()) {
      sender.setUsername(c.username());
      sender.setPassword(c.password());
    }
    var p = sender.getJavaMailProperties();
    p.setProperty("mail.smtp.auth", String.valueOf(c.auth()));
    for (String key : new String[] {"connectiontimeout", "timeout", "writetimeout"})
      p.setProperty("mail.smtp." + key, "5000");
    p.setProperty("mail.smtp.starttls.enable", String.valueOf("STARTTLS".equals(c.encryption())));
    p.setProperty("mail.smtp.starttls.required", String.valueOf("STARTTLS".equals(c.encryption())));
    p.setProperty("mail.smtp.ssl.enable", String.valueOf("SSL_TLS".equals(c.encryption())));
    p.setProperty("mail.smtp.ssl.checkserveridentity", "true");
    return sender;
  }

  private void deliver(
      MailSettings c, String to, String purpose, String subject, String text, String code) {
    try {
      var sender = buildSender(c);
      var helper = new MimeMessageHelper(sender.createMimeMessage(), "UTF-8");
      String from =
          !c.enabled()
              ? defaultFrom
              : "VERIFY".equals(purpose) && !c.verifyFrom().isBlank()
                  ? c.verifyFrom()
                  : "RESET".equals(purpose) && !c.resetFrom().isBlank() ? c.resetFrom() : c.from();
      if (c.enabled() && !c.fromName().isEmpty()) helper.setFrom(from, c.fromName());
      else helper.setFrom(from);
      helper.setTo(to);
      helper.setSubject(subject);
      helper.setText(text, false);
      sender.send(helper.getMimeMessage());
    } catch (Exception e) {
      org.slf4j.LoggerFactory.getLogger(MailService.class)
          .warn("Mail delivery failed: purpose={}, type={}", purpose, e.getClass().getSimpleName());
      throw new ApiException(503, code);
    }
  }

  public void send(String email, String purpose, String token, String locale) {
    boolean zh = "zh-CN".equals(locale), verify = "VERIFY".equals(purpose);
    String link = origin + (verify ? "/verify-email?token=" : "/reset-password?token=") + token;
    String subject =
        zh
            ? (verify ? "验证你的林言 ID 邮箱" : "重置林言 ID 密码")
            : (verify ? "Verify your Linyan ID email" : "Reset your Linyan ID password");
    String text =
        (zh
                ? "请打开以下链接。链接限时有效且只能使用一次。如非本人操作，请忽略此邮件。\n\n"
                : "Open this link. It expires and can only be used once. Ignore this message if you"
                    + " did not request it.\n\n")
            + link;
    deliver(settings.mail(), email, purpose, subject, text, "MAIL_UNAVAILABLE");
  }

  public void sendTest(MailSettings c, String to, String locale) {
    boolean zh = "zh-CN".equals(locale);
    deliver(
        c,
        to,
        "TEST",
        zh ? "林言 ID 测试邮件" : "Linyan ID test email",
        (zh ? "邮件通道测试成功。发送时间：" : "Mail channel test succeeded. Sent at: ") + Instant.now(),
        "MAIL_TEST_FAILED");
  }
}
