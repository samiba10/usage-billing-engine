package io.github.samiba10.billing.web;

import static org.springframework.security.config.Customizer.withDefaults;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

/**
 * HTTP Basic for the dashboard API: GET needs VIEWER or ADMIN, every other call ADMIN.
 * {@code /v1/events/**} is open here; the seller API key filter guards it.
 *
 * <p>The dashboard itself (index.html, assets, client-side routes) is public: it holds no data and
 * asks {@code /v1/me} to sign in. Calls marked {@code X-Requested-With: XMLHttpRequest} get a plain
 * 401 without {@code WWW-Authenticate} (Spring Security's {@code httpBasic()} default, pinned by
 * {@code MeControllerTest}), so the browser never shows its own login box; curl still gets the challenge.
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

  @Bean
  SecurityFilterChain api(HttpSecurity http) throws Exception {
    return http.csrf(csrf -> csrf.disable())
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(auth -> auth
            .requestMatchers("/actuator/health", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html", "/error")
            .permitAll()
            .requestMatchers("/v1/events/**").permitAll()
            .requestMatchers(HttpMethod.GET, "/v1/**").hasAnyRole("VIEWER", "ADMIN")
            .requestMatchers("/v1/**").hasRole("ADMIN")
            .requestMatchers("/actuator/**").authenticated()
            // The SPA: index.html, /assets/** and every client-side route (SpaForwardingController).
            .requestMatchers(HttpMethod.GET, "/**").permitAll()
            .anyRequest().authenticated())
        .httpBasic(withDefaults())
        .build();
  }

  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }

  @Bean
  UserDetailsService users(BillingUsers config) {
    return new InMemoryUserDetailsManager(
        config.users().stream()
            .map(u -> User.withUsername(u.username()).password(u.passwordHash()).roles(u.role()).build())
            .toList());
  }
}
