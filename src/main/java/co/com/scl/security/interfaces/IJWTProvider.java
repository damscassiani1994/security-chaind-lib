package co.com.scl.security.interfaces;

import org.springframework.security.core.Authentication;

import java.util.List;

public interface IJWTProvider {

    /** Short-lived access token. Carries the user's roles as a claim. */
    String tokenGenerate(Authentication authentication);

    /** Long-lived refresh token, used only to obtain a new access token. */
    String refreshTokenGenerate(Authentication authentication);

    /**
     * Issues a new access token from a valid, non-revoked refresh token.
     * Throws if the refresh token is invalid, expired, or revoked.
     */
    String refreshAccessToken(String refreshToken);

    /** Revokes a token (access or refresh) so it is rejected even before it expires, e.g. on logout. */
    void revokeToken(String token);

    String getUsername(String token);

    /** Roles embedded in the token at generation time. */
    List<String> getRoles(String token);

    boolean validateToken(String token);

    boolean validateRefreshToken(String token);
}
