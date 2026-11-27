package com.dotacioneszambrano.inventorio.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

/** Routes all application email delivery through the shared MailService. */
@Service
public class MailService {

    private static final Logger log = LoggerFactory.getLogger(MailService.class);

    private final RestClient restClient;
    private final String endpoint;
    private final Environment env;
    private final TokenServiceClient tokenServiceClient;

    public MailService(Environment env,
                       TokenServiceClient tokenServiceClient,
                       @Value("${app.mail-service.base-url:https://mailservice.dotacioneszambrano.com}") String baseUrl) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(8));
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .build();
        this.env = env;
        this.endpoint = baseUrl.replaceAll("/+$", "") + "/api/send-backend";
        this.tokenServiceClient = tokenServiceClient;
    }

    public void enviarCorreoRecuperacion(String email, String token) {
        String baseUrl = env.getProperty("app.reset-base-url", "https://zinventory-dev.dotacioneszambrano.com");
        String link = baseUrl + "/reset.html#token=" + token;
        String text = "Recupera tu contraseña en este enlace: " + link + " (expira en 5 minutos).";
        send(email, "Recuperar contraseña Inventario Dotaciones Zambrano", text);
    }

    public void enviarCorreoActivacionCuenta(String email, String token) {
        String baseUrl = env.getProperty("app.reset-base-url", "https://zinventory-dev.dotacioneszambrano.com");
        String link = baseUrl + "/reset.html#token=" + token;
        String text = "Activa tu cuenta y define tu contraseña desde este enlace: " + link
                + " (vence en 30 minutos). Si no esperabas este correo, puedes ignorarlo.";
        send(email, "Activa tu cuenta de Inventorio Dotaciones Zambrano", text);
    }

    private void send(String email, String subject, String text) {
        Map<String, Object> payload = Map.of("to", email, "subject", subject, "text", text);
        try {
            String sessionToken = tokenServiceClient.createMailSessionToken();
            restClient.post()
                    .uri(endpoint)
                    .header("Authorization", "Bearer " + sessionToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            log.error("MailService rejected an email request: HTTP {}", e.getStatusCode().value());
            throw new RuntimeException("Error enviando correo", e);
        } catch (Exception e) {
            log.error("MailService request failed: {}", e.getClass().getSimpleName());
            throw new RuntimeException("Error enviando correo", e);
        }
    }
}
