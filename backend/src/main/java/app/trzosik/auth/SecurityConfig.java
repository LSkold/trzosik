package app.trzosik.auth;

import java.util.function.Supplier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.CsrfTokenRequestHandler;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.util.StringUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Session cookie + CSRF (double-submit cookie XSRF-TOKEN, which Angular's
 * HttpClient sends back as X-XSRF-TOKEN). Everything under /api needs a full
 * login except the few public endpoints listed here.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

    static final String TOTP_REQUIRED = AuthStage.TOTP_REQUIRED.name();
    static final String TOTP_SETUP_REQUIRED = AuthStage.TOTP_SETUP_REQUIRED.name();
    static final String AUTHENTICATED = AuthStage.AUTHENTICATED.name();

    @Bean
    SecurityFilterChain api(HttpSecurity http, SecurityContextRepository contexts) throws Exception {
        CookieCsrfTokenRepository csrfCookies = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrfCookies.setCookieCustomizer(c -> c.secure(true).sameSite("Strict").path("/"));

        http
            .csrf(csrf -> csrf.csrfTokenRepository(csrfCookies).csrfTokenRequestHandler(new SpaCsrfHandler()))
            .securityContext(sc -> sc.securityContextRepository(contexts))
            .httpBasic(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .requestCache(AbstractHttpConfigurer::disable)
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/error", "/actuator/health", "/actuator/health/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/status", "/api/auth/state", "/api/invites/*").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/setup", "/api/invites/accept").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/totp").hasAuthority(TOTP_REQUIRED)
                .requestMatchers(HttpMethod.POST, "/api/auth/totp/setup", "/api/auth/totp/confirm").hasAuthority(TOTP_SETUP_REQUIRED)
                .requestMatchers(HttpMethod.POST, "/api/auth/logout").authenticated()
                .requestMatchers("/api/**").hasAuthority(AUTHENTICATED)
                .anyRequest().denyAll())
            .exceptionHandling(e -> e
                .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                .accessDeniedHandler((req, res, ex) -> res.sendError(HttpStatus.FORBIDDEN.value())))
            .logout(l -> l
                .logoutUrl("/api/auth/logout")
                .deleteCookies("TRZOSIK_SESSION")
                .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)));
        return http.build();
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    /** BCrypt by default, with an {id} prefix so the algorithm can change later. */
    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    /**
     * CSRF for a single-page app (Spring Security reference, "JavaScript
     * Applications"): the raw cookie value is accepted in the header, and the
     * token is loaded on every request so the cookie is always set.
     */
    static final class SpaCsrfHandler implements CsrfTokenRequestHandler {
        private final CsrfTokenRequestHandler plain = new CsrfTokenRequestAttributeHandler();
        private final CsrfTokenRequestHandler xor = new XorCsrfTokenRequestAttributeHandler();

        @Override
        public void handle(HttpServletRequest request, HttpServletResponse response, Supplier<CsrfToken> token) {
            xor.handle(request, response, token);
            token.get();
        }

        @Override
        public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken token) {
            String header = request.getHeader(token.getHeaderName());
            return (StringUtils.hasText(header) ? plain : xor).resolveCsrfTokenValue(request, token);
        }
    }
}
