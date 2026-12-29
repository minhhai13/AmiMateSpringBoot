package com.minhhai.amimate.config;

import com.minhhai.amimate.repository.UserRepository;
import com.minhhai.amimate.security.CustomAuthEntryPoint;
import com.minhhai.amimate.security.JwtAuthFilter;
import com.minhhai.amimate.security.JwtService;
import com.minhhai.amimate.security.RobotApiSecret;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
public class SecurityConfig {
    /** Chỉ máy chủ robot được gọi, bằng bí mật riêng; JWT của người dùng không có tác dụng ở đây. */
    @Bean
    @Order(1)
    SecurityFilterChain robotChain(HttpSecurity http, RobotApiSecret secret, CustomAuthEntryPoint entryPoint) throws Exception {
        http
                .securityMatcher("/internal/**")
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().access((user, context) ->
                        new AuthorizationDecision(secret.matches(context.getRequest().getHeader("Authorization")))))
                .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint));
        return http.build();
    }

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http,
                                    JwtService jwtService, UserRepository users, CustomAuthEntryPoint customAuthEntryPoint) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/health").permitAll()
                        .requestMatchers("/api/v1/auth/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/devices/provision").permitAll()
                        .requestMatchers(HttpMethod.PUT, "/api/v1/devices/{deviceId}/hardware").permitAll()
                        .requestMatchers(HttpMethod.POST, "/robot/ota", "/robot/ota/").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e.authenticationEntryPoint(customAuthEntryPoint))
                .addFilterBefore(new JwtAuthFilter(jwtService, users), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}