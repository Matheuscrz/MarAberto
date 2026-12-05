package com.maraberto.realtime.infra;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Obtém e renova o access token OAuth 2.0 da service account do Firebase para
 * chamar a API HTTP v1 do FCM (`https://fcm.googleapis.com/v1/...`).
 *
 * <p>A credencial fica fora do repositório (`PUSH_FCM_CREDENTIALS_FILE`).
 * Sem o arquivo, o envio FCM permanece desativado e o boot não é afetado.
 */
@Component
public class FcmAccessTokenProvider {

    private static final Logger log = LoggerFactory.getLogger(FcmAccessTokenProvider.class);
    private static final String SCOPE =
            "https://www.googleapis.com/auth/firebase.messaging";
    private static final String DEFAULT_TOKEN_URI =
            "https://oauth2.googleapis.com/token";

    private static final Duration HTTP_CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration HTTP_REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private final PushProperties pushProperties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(HTTP_CONNECT_TIMEOUT)
            .build();
    private final AtomicReference<CachedToken> cache =
            new AtomicReference<>(new CachedToken(null, Instant.EPOCH));
    private final ReentrantLock refreshLock = new ReentrantLock();

    public FcmAccessTokenProvider(PushProperties pushProperties, ObjectMapper objectMapper) {
        this.pushProperties = pushProperties;
        this.objectMapper = objectMapper;
    }

    /** Access token válido, renovando quando faltam menos de 60 s. */
    public String accessToken() {
        CachedToken current = cache.get();
        if (current.value() != null && Instant.now().isBefore(current.expiresAt().minusSeconds(60))) {
            return current.value();
        }
        refreshLock.lock();
        try {
            current = cache.get();
            if (current.value() != null && Instant.now().isBefore(current.expiresAt().minusSeconds(60))) {
                return current.value();
            }
            CachedToken refreshed = fetch();
            cache.set(refreshed);
            return refreshed.value();
        } finally {
            refreshLock.unlock();
        }
    }

    private CachedToken fetch() {
        PushProperties.Fcm fcm = pushProperties.fcm();
        ServiceAccount account = readServiceAccount(fcm.credentialsFile());
        String assertion = buildAssertion(account);
        try {
            String body = "grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer"
                    + "&assertion=" + assertion;
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(account.tokenUri()))
                    .timeout(HTTP_REQUEST_TIMEOUT)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response =
                    httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                throw new IllegalStateException(
                        "Falha ao obter token FCM (HTTP " + response.statusCode() + ")");
            }
            JsonNode json = objectMapper.readTree(response.body());
            String token = json.path("access_token").asText(null);
            long expiresIn = json.path("expires_in").asLong(3600);
            if (token == null || token.isBlank()) {
                throw new IllegalStateException("Resposta de token FCM sem access_token");
            }
            return new CachedToken(token, Instant.now().plusSeconds(expiresIn));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrompido ao obter token FCM", interrupted);
        } catch (IllegalStateException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("Falha ao obter token FCM", failure);
        }
    }

    private ServiceAccount readServiceAccount(String credentialsFile) {
        if (credentialsFile == null || credentialsFile.isBlank()) {
            throw new IllegalStateException("PUSH_FCM_CREDENTIALS_FILE não configurado");
        }
        try {
            JsonNode json = objectMapper.readTree(Files.readString(Path.of(credentialsFile)));
            String clientEmail = json.path("client_email").asText();
            String privateKey = json.path("private_key").asText();
            String tokenUri = json.path("token_uri").asText(DEFAULT_TOKEN_URI);
            if (clientEmail.isBlank() || privateKey.isBlank()) {
                throw new IllegalStateException("Service account FCM sem client_email/private_key");
            }
            return new ServiceAccount(clientEmail, privateKey, tokenUri);
        } catch (IllegalStateException failure) {
            throw failure;
        } catch (Exception failure) {
            log.warn("Credencial FCM ilegível em {}: {}", credentialsFile, failure.getMessage());
            throw new IllegalStateException("Credencial FCM ilegível", failure);
        }
    }

    private String buildAssertion(ServiceAccount account) {
        try {
            long now = Instant.now().getEpochSecond();
            String header = base64Url("{\"alg\":\"RS256\",\"typ\":\"JWT\"}");
            String claims = objectMapper.writeValueAsString(Map.of(
                    "iss", account.clientEmail(),
                    "scope", SCOPE,
                    "aud", account.tokenUri(),
                    "iat", now,
                    "exp", now + 3600));
            String payload = base64Url(claims);
            String unsigned = header + "." + payload;

            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(privateKey(account.privateKey()));
            signature.update(unsigned.getBytes(StandardCharsets.US_ASCII));
            return unsigned + "." + Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(signature.sign());
        } catch (Exception failure) {
            throw new IllegalStateException("Falha ao assinar a assertiva JWT do FCM", failure);
        }
    }

    private static PrivateKey privateKey(String pem) throws Exception {
        String normalized = pem
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s", "");
        byte[] der = Base64.getDecoder().decode(normalized);
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
    }

    private static String base64Url(String value) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private record ServiceAccount(String clientEmail, String privateKey, String tokenUri) {
    }

    private record CachedToken(String value, Instant expiresAt) {
    }
}
