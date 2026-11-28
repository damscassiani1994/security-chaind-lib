package co.com.scl.security.jwt;

import co.com.scl.config.SecurityProperties;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import javax.crypto.SecretKey;
import java.util.Base64;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JWTTokenProviderTest {

    private static final String SECRET_KEY =
        Base64.getEncoder().encodeToString("01234567890123456789012345678901".getBytes());

    private SecurityProperties properties;
    private InMemoryTokenRevocationStore revocationStore;
    private JWTTokenProvider tokenProvider;

    @BeforeEach
    void setUp() {
        properties = new SecurityProperties();
        properties.getJwt().setSecretKey(SECRET_KEY);
        properties.getJwt().setExpiration(60_000L);
        properties.getJwt().setRefreshExpiration(120_000L);
        revocationStore = new InMemoryTokenRevocationStore();
        tokenProvider = new JWTTokenProvider(properties, revocationStore);
    }

    private Authentication authenticationFor(String username, String... roles) {
        List<SimpleGrantedAuthority> authorities = List.of(roles).stream()
            .map(SimpleGrantedAuthority::new)
            .toList();
        return new UsernamePasswordAuthenticationToken(username, null, authorities);
    }

    @Test
    void tokenGenerateProducesAWellFormedJwt() {
        String token = tokenProvider.tokenGenerate(authenticationFor("john.doe"));

        assertThat(token).isNotBlank();
        assertThat(token.split("\\.")).hasSize(3);
    }

    @Test
    void getUsernameReturnsTheSubjectEncodedInTheToken() {
        String token = tokenProvider.tokenGenerate(authenticationFor("jane.doe"));

        assertThat(tokenProvider.getUsername(token)).isEqualTo("jane.doe");
    }

    @Test
    void getRolesReturnsTheAuthoritiesEmbeddedAtGenerationTime() {
        String token = tokenProvider.tokenGenerate(authenticationFor("john.doe", "ROLE_ADMIN", "ROLE_USER"));

        assertThat(tokenProvider.getRoles(token)).containsExactly("ROLE_ADMIN", "ROLE_USER");
    }

    @Test
    void validateTokenReturnsTrueForAFreshlyGeneratedAccessToken() {
        String token = tokenProvider.tokenGenerate(authenticationFor("john.doe"));

        assertThat(tokenProvider.validateToken(token)).isTrue();
    }

    @Test
    void validateTokenReturnsFalseForAMalformedToken() {
        assertThat(tokenProvider.validateToken("not-a-valid-jwt")).isFalse();
    }

    @Test
    void validateTokenReturnsFalseForAnExpiredToken() {
        SecretKey key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET_KEY));
        Date past = new Date(System.currentTimeMillis() - 10_000L);
        String expiredToken = Jwts.builder()
            .subject("john.doe")
            .claim("type", "access")
            .issuedAt(new Date(past.getTime() - 1_000L))
            .expiration(past)
            .signWith(key)
            .compact();

        assertThat(tokenProvider.validateToken(expiredToken)).isFalse();
    }

    @Test
    void validateTokenReturnsFalseWhenSignedWithADifferentKey() {
        SecretKey otherKey = Keys.hmacShaKeyFor("98765432109876543210987654321098".getBytes());
        String token = Jwts.builder()
            .subject("john.doe")
            .claim("type", "access")
            .issuedAt(new Date())
            .expiration(new Date(System.currentTimeMillis() + 60_000L))
            .signWith(otherKey)
            .compact();

        assertThat(tokenProvider.validateToken(token)).isFalse();
    }

    @Test
    void validateTokenReturnsFalseForARefreshToken() {
        String refreshToken = tokenProvider.refreshTokenGenerate(authenticationFor("john.doe"));

        assertThat(tokenProvider.validateToken(refreshToken)).isFalse();
    }

    @Test
    void validateRefreshTokenReturnsTrueForAFreshlyGeneratedRefreshToken() {
        String refreshToken = tokenProvider.refreshTokenGenerate(authenticationFor("john.doe"));

        assertThat(tokenProvider.validateRefreshToken(refreshToken)).isTrue();
    }

    @Test
    void validateRefreshTokenReturnsFalseForAnAccessToken() {
        String accessToken = tokenProvider.tokenGenerate(authenticationFor("john.doe"));

        assertThat(tokenProvider.validateRefreshToken(accessToken)).isFalse();
    }

    @Test
    void refreshAccessTokenIssuesAUsableAccessTokenCarryingTheSameRoles() {
        String refreshToken = tokenProvider.refreshTokenGenerate(authenticationFor("john.doe", "ROLE_ADMIN"));

        String newAccessToken = tokenProvider.refreshAccessToken(refreshToken);

        assertThat(tokenProvider.validateToken(newAccessToken)).isTrue();
        assertThat(tokenProvider.getUsername(newAccessToken)).isEqualTo("john.doe");
        assertThat(tokenProvider.getRoles(newAccessToken)).containsExactly("ROLE_ADMIN");
    }

    @Test
    void refreshAccessTokenRejectsAnAccessTokenUsedInPlaceOfARefreshToken() {
        String accessToken = tokenProvider.tokenGenerate(authenticationFor("john.doe"));

        assertThatThrownBy(() -> tokenProvider.refreshAccessToken(accessToken))
            .isInstanceOf(JwtException.class);
    }

    @Test
    void revokeTokenMakesAValidAccessTokenFailValidation() {
        String token = tokenProvider.tokenGenerate(authenticationFor("john.doe"));
        assertThat(tokenProvider.validateToken(token)).isTrue();

        tokenProvider.revokeToken(token);

        assertThat(tokenProvider.validateToken(token)).isFalse();
    }

    @Test
    void revokeTokenMakesARefreshTokenUnusableForFurtherRefreshes() {
        String refreshToken = tokenProvider.refreshTokenGenerate(authenticationFor("john.doe"));

        tokenProvider.revokeToken(refreshToken);

        assertThatThrownBy(() -> tokenProvider.refreshAccessToken(refreshToken))
            .isInstanceOf(JwtException.class);
    }

    @Test
    void revokeTokenOnAnAlreadyInvalidTokenDoesNotThrow() {
        assertThat(tokenProvider).isNotNull();
        tokenProvider.revokeToken("not-a-valid-jwt");
    }
}
