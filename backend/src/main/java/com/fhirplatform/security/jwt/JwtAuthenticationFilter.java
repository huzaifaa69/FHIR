package com.fhirplatform.security.jwt;

import com.fhirplatform.security.AuthCookieService;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Extracts the access JWT from the HttpOnly {@code access_token} cookie (falling back to
 * {@code Authorization: Bearer} if present), validates it, and populates the SecurityContext.
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);
    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtTokenProvider jwtTokenProvider;
    private final AuthCookieService authCookieService;

    public JwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider, AuthCookieService authCookieService) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.authCookieService = authCookieService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        String token = extractToken(request);

        if (token != null) {
            Optional<Claims> claimsOpt = jwtTokenProvider.validateToken(token);
            if (claimsOpt.isPresent()) {
                Claims claims = claimsOpt.get();

                // Only allow access tokens for API authentication
                String type = jwtTokenProvider.getTokenType(claims);
                if (!"access".equals(type)) {
                    log.debug("Non-access token used for API call — rejecting");
                    filterChain.doFilter(request, response);
                    return;
                }

                String email = claims.getSubject();
                List<String> roles = jwtTokenProvider.getRolesFromToken(claims);
                List<String> permissions = jwtTokenProvider.getPermissionsFromToken(claims);

                List<SimpleGrantedAuthority> authorities = new ArrayList<>();
                roles.forEach(r -> authorities.add(new SimpleGrantedAuthority("ROLE_" + r)));
                permissions.forEach(p -> authorities.add(new SimpleGrantedAuthority(p)));

                UsernamePasswordAuthenticationToken auth =
                        new UsernamePasswordAuthenticationToken(email, null, authorities);
                SecurityContextHolder.getContext().setAuthentication(auth);
            }
        }

        filterChain.doFilter(request, response);
    }

    private String extractToken(HttpServletRequest request) {
        String cookieToken = authCookieService.extractCookie(request, AuthCookieService.ACCESS_TOKEN_COOKIE);
        if (StringUtils.hasText(cookieToken)) {
            return cookieToken;
        }
        String header = request.getHeader(AUTHORIZATION_HEADER);
        if (StringUtils.hasText(header) && header.startsWith(BEARER_PREFIX)) {
            return header.substring(BEARER_PREFIX.length());
        }
        return null;
    }
}
