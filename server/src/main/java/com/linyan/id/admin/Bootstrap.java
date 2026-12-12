package com.linyan.id.admin;

import com.linyan.id.account.Accounts;
import java.util.UUID;
import org.springframework.boot.*;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@Profile("bootstrap")
public class Bootstrap implements ApplicationRunner {
  private final JdbcTemplate db;
  private final PasswordEncoder passwords;
  private final Environment env;
  private final TransactionTemplate tx;
  private final ConfigurableApplicationContext context;

  public Bootstrap(
      JdbcTemplate db,
      PasswordEncoder p,
      Environment e,
      TransactionTemplate tx,
      ConfigurableApplicationContext c) {
    this.db = db;
    passwords = p;
    env = e;
    this.tx = tx;
    context = c;
  }

  public void run(ApplicationArguments args) {
    String email = Accounts.normalize(env.getRequiredProperty("ADMIN_EMAIL")),
        password = env.getRequiredProperty("ADMIN_PASSWORD");
    Accounts.password(password);
    tx.executeWithoutResult(
        s -> {
          if (Boolean.TRUE.equals(
              db.queryForObject(
                  "select exists(select 1 from id_user where role='ADMIN')", Boolean.class)))
            throw new IllegalStateException("Administrator already exists; bootstrap is one-shot");
          String id = UUID.randomUUID().toString();
          db.update(
              "insert into id_user(id,nickname,role) values(?,?,'ADMIN')", id, "Administrator");
          db.update(
              "insert into identity_email(user_id,normalized,verified) values(?,?,true)",
              id,
              email);
          db.update(
              "insert into password_credential(user_id,password_hash) values(?,?)",
              id,
              passwords.encode(password));
          db.update(
              "insert into audit_event(actor,target,action,result)"
                  + " values(?,?,'ADMIN_BOOTSTRAP','SUCCESS')",
              id,
              id);
        });
    System.out.println("Administrator initialized; remove ADMIN_PASSWORD from the environment.");
    SpringApplication.exit(context, () -> 0);
  }
}
