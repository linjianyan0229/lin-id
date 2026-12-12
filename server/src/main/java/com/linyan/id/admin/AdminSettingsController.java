package com.linyan.id.admin;

import com.linyan.id.account.Accounts;
import com.linyan.id.audit.AuditService;
import com.linyan.id.authentication.RateLimits;
import com.linyan.id.common.ApiException;
import com.linyan.id.notification.MailService;
import com.linyan.id.settings.SystemSettingsService;
import java.security.Principal;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/settings")
public class AdminSettingsController {
  private final SystemSettingsService settings;
  private final MailService mail;
  private final RateLimits limits;
  private final AuditService audit;
  private final Accounts accounts;

  public AdminSettingsController(
      SystemSettingsService settings,
      MailService mail,
      RateLimits limits,
      AuditService audit,
      Accounts accounts) {
    this.settings = settings;
    this.mail = mail;
    this.limits = limits;
    this.audit = audit;
    this.accounts = accounts;
  }

  public record Registration(
      boolean registrationOpen,
      boolean allowUserAppCreation,
      int maxAppsPerUser,
      boolean confirmed) {}

  public record TestMail(
      String to,
      Boolean useSaved,
      Boolean enabled,
      String host,
      Integer port,
      String encryption,
      Boolean auth,
      String username,
      String password,
      Boolean clearPassword,
      String from,
      String fromName) {}

  private void confirm(boolean value) {
    if (!value) throw new ApiException(400, "VALIDATION_ERROR");
  }

  @GetMapping
  public Object get() {
    return settings.snapshot();
  }

  @PutMapping("/registration")
  public Object registration(Principal p, @RequestBody Registration r) {
    confirm(r.confirmed());
    var saved =
        settings.saveRegistration(
            p.getName(),
            new SystemSettingsService.RegistrationSettings(
                r.registrationOpen(), r.allowUserAppCreation(), r.maxAppsPerUser()));
    audit.record(p.getName(), "registration", "SETTINGS_REGISTRATION_UPDATED", "SUCCESS");
    return saved;
  }

  @PutMapping("/mail")
  public Object mail(Principal p, @RequestBody SystemSettingsService.MailInput r) {
    confirm(r.confirmed());
    settings.saveMail(p.getName(), r);
    audit.record(p.getName(), "mail", "SETTINGS_MAIL_UPDATED", "SUCCESS");
    return settings.mailView();
  }

  @PostMapping("/mail/test")
  public Object testMail(Principal p, @RequestBody TestMail r) {
    limits.hit("mail-test:" + p.getName(), 10, 600);
    var saved = settings.mail();
    var input =
        new SystemSettingsService.MailInput(
            true,
            r.host() == null ? saved.host() : r.host(),
            r.port() == null ? saved.port() : r.port(),
            r.encryption() == null ? saved.encryption() : r.encryption(),
            r.auth() == null ? saved.auth() : r.auth(),
            r.username() == null ? saved.username() : r.username(),
            r.password(),
            r.clearPassword(),
            r.from() == null ? saved.from() : r.from(),
            r.fromName() == null ? saved.fromName() : r.fromName(),
            "",
            "",
            false);
    var draft = !Boolean.FALSE.equals(r.useSaved()) ? saved : settings.mailDraft(input);
    if (r.to() == null || !r.to().matches("[^\\s@]+@[^\\s@]+[.][^\\s@]+") || r.to().length() > 254)
      throw new ApiException(400, "VALIDATION_ERROR");
    mail.sendTest(draft, r.to(), String.valueOf(accounts.get(p.getName()).get("locale")));
    audit.record(p.getName(), r.to(), "SETTINGS_MAIL_TESTED", "SUCCESS");
    return Map.of("delivered", true);
  }

  @PutMapping("/turnstile")
  public Object turnstile(Principal p, @RequestBody SystemSettingsService.TurnstileInput r) {
    confirm(r.confirmed());
    settings.saveTurnstile(p.getName(), r);
    audit.record(p.getName(), "turnstile", "SETTINGS_TURNSTILE_UPDATED", "SUCCESS");
    return settings.turnstileView();
  }
}
