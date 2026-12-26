package com.medkg.web.controller.portal;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;

/** 单独处理公众账号请求，保留后台原有 JWT 过滤链。 */
@Configuration
public class PortalAccountSecurity {
    /** 限定公开路由，个人资料由业务层校验独立 Redis 会话。 */
    @Bean
    @Order(1)
    public SecurityFilterChain portalAccountChain(HttpSecurity http) throws Exception {
        CookieCsrfTokenRepository csrf = new CookieCsrfTokenRepository();
        csrf.setCookieName("MEDKG_PORTAL_CSRF");
        csrf.setCookieCustomizer(cookie -> cookie.path("/").sameSite("Lax").httpOnly(true));
        return http.securityMatcher("/portal/auth/**", "/portal/me", "/portal/me/**")
                .exceptionHandling(errors -> errors.accessDeniedHandler((request, response, denied) -> response.setStatus(403)))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(config -> config.csrfTokenRepository(csrf))
                .authorizeHttpRequests(auth -> auth.requestMatchers("/portal/auth/**", "/portal/me", "/portal/me/password", "/portal/me/chat/**").permitAll()
                        .anyRequest().denyAll())
                .build();
    }
}
