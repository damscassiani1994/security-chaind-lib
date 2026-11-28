package co.com.scl.security.jwt;

import co.com.scl.config.SecurityProperties;
import co.com.scl.security.interfaces.IJWTProvider;
import co.com.scl.security.interfaces.ITokenRevocationStore;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

import javax.crypto.SecretKey;
import java.util.Date;
import java.util.List;
import java.util.UUID;

public class JWTTokenProvider implements IJWTProvider {

    private static final String CLAIM_ROLES = "roles";
    private static final String CLAIM_TYPE = "type";
    private static final String TOKEN_TYPE_ACCESS = "access";
    private static final String TOKEN_TYPE_REFRESH = "refresh";

    private final SecurityProperties properties;
    private final ITokenRevocationStore revocationStore;

    public JWTTokenProvider(SecurityProperties properties, ITokenRevocationStore revocationStore) {
        this.properties = properties;
        this.revocationStore = revocationStore;
    }

    @Override
    public String tokenGenerate(Authentication authentication) {
        return buildToken(authentication.getName(), roleNames(authentication),
            properties.getJwt().getExpiration(), TOKEN_TYPE_ACCESS);
    }

    @Override
    public String refreshTokenGenerate(Authentication authentication) {
        return buildToken(authentication.getName(), roleNames(authentication),
            properties.getJwt().getRefreshExpiration(), TOKEN_TYPE_REFRESH);
    }

    @Override
    @SuppressWarnings("unchecked")
    public String refreshAccessToken(String refreshToken) {
        Claims claims;
        try {
            claims = parseClaims(refreshToken);
        } catch (JwtException | IllegalArgumentException ex) {
            throw new JwtException("Invalid or expired refresh token", ex);
        }
        if (!TOKEN_TYPE_REFRESH.equals(claims.get(CLAIM_TYPE, String.class))
            || revocationStore.isRevoked(claims.getId())) {
            throw new JwtException("Invalid or expired refresh token");
        }
        List<String> roles = claims.get(CLAIM_ROLES, List.class);
        return buildToken(claims.getSubject(), roles, properties.getJwt().getExpiration(), TOKEN_TYPE_ACCESS);
    }

    @Override
    public void revokeToken(String token) {
        try {
            Claims claims = parseClaims(token);
            revocationStore.revoke(claims.getId(), claims.getExpiration().toInstant());
        } catch (JwtException | IllegalArgumentException ignored) {
            // Already invalid or expired: nothing left to revoke.
        }
    }

    @Override
    public String getUsername(String token) {
        return parseClaims(token).getSubject();
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<String> getRoles(String token) {
        List<String> roles = parseClaims(token).get(CLAIM_ROLES, List.class);
        return roles != null ? roles : List.of();
    }

    @Override
    public boolean validateToken(String token) {
        return isValid(token, TOKEN_TYPE_ACCESS);
    }

    @Override
    public boolean validateRefreshToken(String token) {
        return isValid(token, TOKEN_TYPE_REFRESH);
    }

    private boolean isValid(String token, String expectedType) {
        try {
            Claims claims = parseClaims(token);
            return expectedType.equals(claims.get(CLAIM_TYPE, String.class))
                && !revocationStore.isRevoked(claims.getId());
        } catch (Exception ex) {
            return false;
        }
    }

    private String buildToken(String subject, List<String> roles, long expirationMillis, String type) {
        Date now = new Date();
        Date expiry = new Date(now.getTime() + expirationMillis);

        return Jwts.builder()
            .id(UUID.randomUUID().toString())
            .subject(subject)
            .claim(CLAIM_TYPE, type)
            .claim(CLAIM_ROLES, roles)
            .issuedAt(now)
            .expiration(expiry)
            .signWith(getKey())
            .compact();
    }

    private List<String> roleNames(Authentication authentication) {
        return authentication.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .toList();
    }

    private Claims parseClaims(String token) {
        return Jwts.parser()
            .verifyWith(getKey())
            .build()
            .parseSignedClaims(token)
            .getPayload();
    }

    private SecretKey getKey() {
        return Keys.hmacShaKeyFor(Decoders.BASE64.decode(properties.getJwt().getSecretKey()));
    }
}
