package com.dotacioneszambrano.inventorio.service;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
@Service
public class CryptoService {
    private static final String ENCRYPT_SERVICE_URL = "https://encryptservice.dotacioneszambrano.com";
    private final RestClient client;

    public CryptoService() {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(8));
        client = RestClient.builder()
                .baseUrl(ENCRYPT_SERVICE_URL)
                .requestFactory(requestFactory)
                .build();
    }

    CryptoService(RestClient client) {
        this.client = client;
    }

    public JsonNode decrypt(JsonNode envelope) {
        if (envelope == null || !envelope.isTextual() || envelope.asText().isBlank())
            throw new IllegalArgumentException("El sobre cifrado debe ser una cadena Base64");
        return decrypt(envelope.asText());
    }

    public JsonNode decrypt(String encryptedData) {
        JsonNode response = client.post().uri("/api/crypto/decrypt")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("data", encryptedData))
                .retrieve().body(JsonNode.class);
        JsonNode data = response == null ? null : response.get("data");
        if (data == null || data.isNull()) throw new IllegalStateException("Respuesta decrypt inválida");
        return data;
    }

    /** Encrypts data with the global EncryptService envelope. */
    public String encryptForService(JsonNode data) {
        JsonNode response = client.post().uri("/api/crypto/encrypt")
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("data", data))
                .retrieve().body(JsonNode.class);
        JsonNode encrypted = response == null ? null : response.get("data");
        if (encrypted == null || !encrypted.isTextual()) throw new IllegalStateException("Respuesta encrypt inválida");
        return encrypted.asText();
    }

    public String publicKeyBase64() {
        JsonNode response = client.get().uri("/api/crypto/public-key")
                .retrieve().body(JsonNode.class);
        JsonNode key = response == null ? null : response.get("publicKeyBase64");
        if (key == null || !key.isTextual()) throw new IllegalStateException("EncryptService no entregó su llave pública de servicio");
        return key.asText();
    }
}
