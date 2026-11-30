package app.trzosik.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.CookieSerializer.CookieValue;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * The session cookie has a Max-Age (a home-screen app on iOS drops cookies
 * without one when it is closed). Spring Session only writes the cookie when
 * the session id changes, so this re-sends it on every logged-in request:
 * the 30 days then count from the last use, like the session itself.
 */
@Configuration(proxyBeanMethods = false)
class SessionCookieRefresh {

    @Bean
    FilterRegistrationBean<OncePerRequestFilter> sessionCookieRefreshFilter(CookieSerializer cookies) {
        OncePerRequestFilter filter = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                    throws ServletException, IOException {
                HttpSession session = req.getSession(false);
                if (session != null && !session.isNew() && AuthSessions.currentStage() == AuthStage.AUTHENTICATED) {
                    cookies.writeCookieValue(new CookieValue(req, res, session.getId()));
                }
                chain.doFilter(req, res);
            }
        };
        FilterRegistrationBean<OncePerRequestFilter> reg = new FilterRegistrationBean<>(filter);
        reg.setOrder(0); // after Spring Session (very early) and Spring Security (-100)
        reg.addUrlPatterns("/api/*");
        return reg;
    }
}
