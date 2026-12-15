package io.github.samiba10.billing.web;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * In the {@code prod} profile, refuses to start unless every secret is set: the database, the two dashboard
 * password hashes (BCrypt, never a plain password) and an ingestion key other than the dev one. It runs as a
 * {@link BeanFactoryPostProcessor}, before any bean is created, so the error names the variables instead of
 * surfacing later as a database or login failure.
 */
@Component
@Profile("prod")
class ProdSettingsCheck implements BeanFactoryPostProcessor {

  static final List<String> REQUIRED = List.of(
      "DB_URL", "DB_USER", "DB_PASSWORD", "ADMIN_PASSWORD_HASH", "VIEWER_PASSWORD_HASH", "INGESTION_API_KEY");
  static final String DEV_INGESTION_KEY = "dev-ingestion-key";
  private static final Pattern BCRYPT = Pattern.compile("^\\$2[aby]?\\$\\d{2}\\$[./A-Za-z0-9]{53}$");

  @Override
  public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
    problems(beanFactory.getBean(Environment.class)).stream()
        .reduce((a, b) -> a + "; " + b)
        .ifPresent(message -> {
          throw new IllegalStateException("The prod profile cannot start: " + message);
        });
  }

  static List<String> problems(Environment env) {
    List<String> problems = new ArrayList<>();
    List<String> missing = REQUIRED.stream().filter(name -> isBlank(env.getProperty(name))).toList();
    if (!missing.isEmpty()) {
      problems.add("missing " + String.join(", ", missing));
    }
    for (String name : List.of("ADMIN_PASSWORD_HASH", "VIEWER_PASSWORD_HASH")) {
      String hash = env.getProperty(name);
      if (!isBlank(hash) && !BCRYPT.matcher(hash).matches()) {
        problems.add(name + " must be a BCrypt hash ($2a$10$...), not a password");
      }
    }
    if (DEV_INGESTION_KEY.equals(env.getProperty("INGESTION_API_KEY"))) {
      problems.add("INGESTION_API_KEY must not be the dev key");
    }
    return problems;
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }
}
