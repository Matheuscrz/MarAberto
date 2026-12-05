package com.maraberto.realtime.infra;

import com.fasterxml.jackson.databind.JsonNode;
import com.maraberto.realtime.domain.PushSubscription;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * Envio de notificações FCM para o app Android (app fechado).
 *
 * <p>Com `PUSH_FCM_CREDENTIALS_FILE` apontando para a service account do
 * Firebase, obtém o token OAuth e chama a API HTTP v1. Um `PUSH_FCM_ENDPOINT`
 * explícito continua suportado para relays internos. Quando desabilitado ou sem
 * credenciais, apenas ignora o envio sem impedir o boot nem o STOMP.
 */
@Component
public class FcmPushSender {

    private static final Logger log = LoggerFactory.getLogger(FcmPushSender.class);
    private static final String FCM_ENDPOINT_PREFIX = "fcm://";
    private static final String FCM_V1_ENDPOINT =
            "https://fcm.googleapis.com/v1/projects/%s/messages:send";
    /** Canal criado pelo app Android em `SosAlarmManager`. */
    private static final String SOS_CHANNEL_ID = "sos_alerts";

    private final PushProperties pushProperties;
    private final PushSubscriptionRepository repository;
    private final FcmAccessTokenProvider accessTokenProvider;
    private final RestClient restClient;

    public FcmPushSender(
            PushProperties pushProperties,
            PushSubscriptionRepository repository,
            FcmAccessTokenProvider accessTokenProvider) {
        this.pushProperties = pushProperties;
        this.repository = repository;
        this.accessTokenProvider = accessTokenProvider;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(10));
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    public void send(PushSubscription subscription, JsonNode payload) {
        var fcm = pushProperties.fcm();
        if (!fcm.isConfigured()) {
            return;
        }

        boolean directApi = fcm.endpoint() == null || fcm.endpoint().isBlank();
        String url = directApi
                ? String.format(FCM_V1_ENDPOINT, fcm.projectId())
                : fcm.endpoint();
        String accessToken = directApi ? accessTokenProvider.accessToken() : null;

        String token = subscription.endpoint().startsWith(FCM_ENDPOINT_PREFIX)
                ? subscription.endpoint().substring(FCM_ENDPOINT_PREFIX.length())
                : subscription.endpoint();
        String status = payload.path("status").asText("DISPATCHED");
        String title = "CANCELLED".equals(status) ? "SOS atendido" : "SOS MarAberto";
        String body = "CANCELLED".equals(status)
                ? "Chamado assumido por outro operador."
                : "Novo chamado de emergência aguardando atendimento.";

        Map<String, Object> androidNotification = new LinkedHashMap<>();
        androidNotification.put("channel_id", SOS_CHANNEL_ID);
        androidNotification.put("tag", SOS_CHANNEL_ID);
        androidNotification.put("notification_priority", "PRIORITY_MAX");
        androidNotification.put("visibility", "PUBLIC");
        androidNotification.put("default_sound", true);
        androidNotification.put("default_vibrate_timings", true);
        androidNotification.put("default_light_settings", true);

        Map<String, Object> message = Map.of(
                "message", Map.of(
                        "token", token,
                        "notification", Map.of("title", title, "body", body),
                        "data", Map.of(
                                "callId", payload.path("callId").asText(""),
                                "dispatchId", payload.path("dispatchId").asText(""),
                                "status", status,
                                "url", "/operador"),
                        "android", Map.of(
                                "priority", "high",
                                "notification", androidNotification)));

        try {
            var request = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON);
            if (accessToken != null && !accessToken.isBlank()) {
                request = request.header("Authorization", "Bearer " + accessToken);
            }
            request.body(message)
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException.NotFound | HttpClientErrorException.Gone expired) {
            log.info("Token FCM expirado (HTTP {}), removendo", expired.getStatusCode().value());
            repository.deleteByEndpoint(subscription.endpoint());
        } catch (Exception exception) {
            throw new IllegalStateException("Falha ao enviar push FCM", exception);
        }
    }
}
