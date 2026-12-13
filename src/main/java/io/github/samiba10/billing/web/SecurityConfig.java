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
 * {@code /v1/events/**} is open here; Task 5 puts the seller API key filter in front of it.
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
