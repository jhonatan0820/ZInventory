package com.dotacioneszambrano.inventorio.service;

import com.dotacioneszambrano.inventorio.security.AuthenticatedUser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Delegates ZInventory access-token operations to TokenService. */
@Service
public class TokenServiceClient {

    private static final Logger log = LoggerFactory.getLogger(TokenServiceClient.class);
    private static final String SERVICE_NAME = "ZInventory";

    private final RestClient client;
    private final CryptoService cryptoService;
    private final ObjectMapper objectMapper;
    private final String requestToken;
    private final Map<String, CachedRenewal> recentRenewals = new ConcurrentHashMap<>();
    private final Map<String, CachedValidation> activeValidations = new ConcurrentHashMap<>();

    public TokenServiceClient(CryptoService cryptoService,
                              ObjectMapper objectMapper,
                              @Value("${app.token-service.base-url:https://tokenservice.dotacioneszambrano.com}") String baseUrl,
                              @Value("${app.token-service.request-token:}") String requestToken) {
        this.cryptoService = cryptoService;
        this.objectMapper = objectMapper;
        this.requestToken = requestToken;

        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(8));
        this.client = RestClient.builder()
                .baseUrl(baseUrl.replaceAll("/+$", ""))
                .requestFactory(requestFactory)
                .build();
    }

    public String createUserAccessToken(AuthenticatedUser user) {
        ObjectNode claims = objectMapper.createObjectNode()
                .put("service", SERVICE_NAME)
                .put("scope", "user:session")
                .put("userId", user.idUsuario())
                .put("username", user.username());
        ArrayNode roles = claims.putArray("roleIds");
        user.roleIds().forEach(roles::add);
        return tokenFromEncryptedResponse(callTokenEndpoint("/tokenService/generate", claims), "generar");
    }

    public AccessTokenClaims validateOrRefreshUserToken(String jwt) {
        AccessTokenClaims claims = parseClaims(jwt);
        long now = System.currentTimeMillis() / 1000;
        final long pruneBefore = now;
        recentRenewals.entrySet().removeIf(entry -> entry.getValue().availableUntilEpochSeconds() < pruneBefore);
        final long pruneValidationsBefore = System.currentTimeMillis();
        activeValidations.entrySet().removeIf(entry -> entry.getValue().validUntilEpochMillis() < pruneValidationsBefore);
        CachedRenewal cached = recentRenewals.get(jwt);
        if (cached != null && cached.availableUntilEpochSeconds() >= now) {
            return parseClaims(cached.replacementToken()).withReplacementToken(cached.replacementToken());
        }
        long secondsRemaining = claims.expiresAtEpochSeconds() - now;
        if (secondsRemaining <= 0) throw new IllegalArgumentException("Token expirado");

        if (secondsRemaining <= 70) {
            activeValidations.remove(jwt);
            synchronized (recentRenewals) {
                now = System.currentTimeMillis() / 1000;
                cached = recentRenewals.get(jwt);
                if (cached != null && cached.availableUntilEpochSeconds() >= now) {
                    return parseClaims(cached.replacementToken()).withReplacementToken(cached.replacementToken());
                }
                JsonNode response = callTokenEndpoint("/tokenService/refresh", tokenInput(jwt));
                String replacement = tokenFromEncryptedResponse(response, "renovar");
                recentRenewals.put(jwt, new CachedRenewal(replacement, now + 3));
                return parseClaims(replacement).withReplacementToken(replacement);
            }
        }

        activeValidations.compute(jwt, (token, cachedValidation) -> {
            long checkedAt = System.currentTimeMillis();
            if (cachedValidation != null && cachedValidation.validUntilEpochMillis() >= checkedAt)
                return cachedValidation;
            JsonNode response = callTokenEndpoint("/tokenService/validate", tokenInput(token));
            JsonNode status = response == null ? null : response.path("data");
            if (status == null || !status.isTextual() || !"ACTIVO".equalsIgnoreCase(status.asText()))
                throw new IllegalArgumentException("Token vencido o desactivado");
            return new CachedValidation(System.currentTimeMillis() + 2_000);
        });
        return claims;
    }

    /** Requests a short-lived service JWT for MailService B2B calls. */
    public String createMailSessionToken() {
        ObjectNode claims = objectMapper.createObjectNode()
                .put("service", SERVICE_NAME)
                .put("scope", "mail:send");
        JsonNode response = callTokenEndpoint("/tokenService/generate", claims);
        JsonNode encryptedToken = response == null ? null : response.get("data");
        if (encryptedToken == null || !encryptedToken.isTextual() || encryptedToken.asText().isBlank()) {
            throw new IllegalStateException("TokenService no devolvió el sobre cifrado del token para MailService");
        }
        // MailService passes the Bearer directly to TokenService /validate, which expects this ciphertext.
        return encryptedToken.asText();
    }

    private ObjectNode tokenInput(String jwt) {
        return objectMapper.createObjectNode().put("text", jwt);
    }

    /** Calls TokenService with the required two-level encrypted data envelope. */
    private JsonNode callTokenEndpoint(String path, JsonNode payload) {
        requireConfiguredRequestToken();
        try {
            String encryptedPayload = cryptoService.encryptForService(payload);
            ObjectNode innerRequest = objectMapper.createObjectNode().put("data", encryptedPayload);
            String encryptedRequest = cryptoService.encryptForService(innerRequest);
            JsonNode response = client.post()
                    .uri(path)
                    .header("X-Encrypt-Token", requestToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("data", encryptedRequest))
                    .retrieve()
                    .body(JsonNode.class);

            JsonNode encryptedResponse = response == null ? null : response.get("data");
            if (encryptedResponse == null || !encryptedResponse.isTextual()) {
                throw new IllegalStateException("TokenService devolvió una respuesta cifrada inválida");
            }
            return cryptoService.decrypt(encryptedResponse);
        } catch (RestClientResponseException e) {
            log.error("TokenService rechazó {}: HTTP {}", path, e.getStatusCode().value());
            throw new IllegalArgumentException("TokenService rechazó la solicitud", e);
        } catch (RuntimeException e) {
            log.error("Error al llamar a TokenService {}: {}", path, e.getClass().getSimpleName());
            throw new IllegalStateException("No fue posible completar la operación con TokenService", e);
        }
    }

    private String tokenFromEncryptedResponse(JsonNode response, String operation) {
        JsonNode encryptedToken = response == null ? null : response.get("data");
        if (encryptedToken == null || !encryptedToken.isTextual()) {
            throw new IllegalStateException("TokenService no devolvió el token cifrado al " + operation);
        }
        JsonNode tokenPayload = cryptoService.decrypt(encryptedToken);
        JsonNode text = tokenPayload == null ? null : tokenPayload.get("text");
        if (text == null || !text.isTextual() || text.asText().isBlank()) {
            throw new IllegalStateException("TokenService devolvió un token inválido al " + operation);
        }
        return text.asText();
    }

    /** Reads claims for authorization only after TokenService has validated the signature and status. */
    private AccessTokenClaims parseClaims(String jwt) {
        if (jwt == null || jwt.isBlank()) throw new IllegalArgumentException("Token requerido");
        try {
            String[] parts = jwt.split("\\.");
            if (parts.length != 3) throw new IllegalArgumentException("Formato de token inválido");
            byte[] payloadBytes = java.util.Base64.getUrlDecoder().decode(parts[1]);
            JsonNode payload = objectMapper.readTree(payloadBytes);
            JsonNode data = payload == null ? null : payload.get("data");
            if (data == null || !SERVICE_NAME.equals(data.path("service").asText())
                    || !"user:session".equals(data.path("scope").asText())
                    || !data.path("userId").canConvertToLong()
                    || !data.path("username").isTextual()
                    || !data.path("roleIds").isArray()
                    || !payload.path("exp").canConvertToLong()) {
                throw new IllegalArgumentException("Claims del token inválidos");
            }
            List<Integer> roles = new ArrayList<>();
            data.path("roleIds").forEach(role -> {
                if (!role.canConvertToInt() || role.asInt() <= 0) throw new IllegalArgumentException("Rol inválido en token");
                roles.add(role.asInt());
            });
            return new AccessTokenClaims(data.path("userId").asLong(), data.path("username").asText(),
                    List.copyOf(roles), payload.path("exp").asLong(), null);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("No se pudieron leer los claims del token", e);
        }
    }

    private void requireConfiguredRequestToken() {
        if (requestToken == null || requestToken.isBlank() || requestToken.startsWith("REPLACE_WITH")) {
            throw new IllegalStateException("Configura app.token-service.request-token en application-secrets.yml");
        }
    }

    public record AccessTokenClaims(Long userId, String username, List<Integer> roleIds,
                                    long expiresAtEpochSeconds, String replacementToken) {
        public AccessTokenClaims withReplacementToken(String token) {
            return new AccessTokenClaims(userId, username, roleIds, expiresAtEpochSeconds, token);
        }
    }

    private record CachedRenewal(String replacementToken, long availableUntilEpochSeconds) { }
    private record CachedValidation(long validUntilEpochMillis) { }
}
