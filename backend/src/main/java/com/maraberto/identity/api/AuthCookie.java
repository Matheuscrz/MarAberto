package com.maraberto.identity.api;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import org.springframework.http.ResponseCookie;

/**
 * Cookie do refresh token (ADR-009).
 *
 * <p>Em HTTPS o nome leva {@code __Secure-}: o prefixo impede que um site em
 * HTTP sobrescreva o cookie. Quando {@code maraberto.security.cookie.secure}
 * está desligado (só desenvolvimento em HTTP) o prefixo sai de cena, porque o
 * navegador rejeitaria um cookie {@code __Secure-} sem o atributo
 * {@code Secure}. {@code SameSite=Strict} e {@code Path=/api/v1/auth} valem
 * nos dois casos; o JavaScript nunca lê o valor ({@code HttpOnly}).
 */
public final class AuthCookie {

    /** Nome usado em HTTPS. */
    public static final String NAME = "__Secure-maraberto_rt";

    /** Nome usado quando o Secure está desligado (dev em HTTP). */
    public static final String INSECURE_NAME = "maraberto_rt";

    /** Cookie do dispositivo confiável (pula desafio MFA por prazo limitado). */
    public static final String TRUSTED_DEVICE_NAME = "__Secure-maraberto_td";
    public static final String TRUSTED_DEVICE_INSECURE_NAME = "maraberto_td";

    public static final String PATH = "/api/v1/auth";

    private AuthCookie() {
    }

    public static String name(boolean secure) {
        return secure ? NAME : INSECURE_NAME;
    }

    public static String trustedDeviceName(boolean secure) {
        return secure ? TRUSTED_DEVICE_NAME : TRUSTED_DEVICE_INSECURE_NAME;
    }

    public static ResponseCookie create(String value, Duration maxAge, boolean secure) {
        return buildCookie(name(secure), value, maxAge, secure);
    }

    public static ResponseCookie clear(boolean secure) {
        return buildCookie(name(secure), "", Duration.ZERO, secure);
    }

    public static ResponseCookie createTrustedDevice(String value, Duration maxAge, boolean secure) {
        return buildCookie(trustedDeviceName(secure), value, maxAge, secure);
    }

    public static ResponseCookie clearTrustedDevice(boolean secure) {
        return buildCookie(trustedDeviceName(secure), "", Duration.ZERO, secure);
    }

    private static ResponseCookie buildCookie(String cookieName, String value, Duration maxAge, boolean secure) {
        return ResponseCookie.from(cookieName, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Strict")
                .path(PATH)
                .maxAge(maxAge)
                .build();
    }

    /**
     * Lê o refresh token do cookie com o nome do ambiente corrente.
     *
     * <p>Só o nome configurado é aceito. Aceitar os dois nomes deixaria um
     * {@code maraberto_rt} plantado por outro host sombrear o cookie
     * {@code __Secure-} (o navegador envia os dois e a ordem não é confiável).
     */
    public static String read(HttpServletRequest request, boolean secure) {
        return readCookie(request, name(secure));
    }

    public static String readTrustedDevice(HttpServletRequest request, boolean secure) {
        return readCookie(request, trustedDeviceName(secure));
    }

    private static String readCookie(HttpServletRequest request, String expected) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (expected.equals(cookie.getName())) {
                String value = cookie.getValue();
                return value == null || value.isBlank() ? null : value;
            }
        }
        return null;
    }
}
