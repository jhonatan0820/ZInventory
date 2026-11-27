package com.dotacioneszambrano.inventorio.service;

import com.dotacioneszambrano.inventorio.exception.ApiException;
import com.dotacioneszambrano.inventorio.security.RoleIds;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

@Service
public class DemoAccessService {

    private static final Pattern USERNAME = Pattern.compile("^[\\p{L}\\p{N}._-]{3,50}$");
    private static final Duration REQUEST_COOLDOWN = Duration.ofMinutes(1);
    private final JdbcTemplate jdbc;
    private final PasswordHashService passwordHashService;
    private final boolean enabled;
    private final ConcurrentHashMap<String, Instant> lastRequestByIp = new ConcurrentHashMap<>();

    public DemoAccessService(JdbcTemplate jdbc,
                             PasswordHashService passwordHashService,
                             @Value("${app.demo-access.enabled:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.passwordHashService = passwordHashService;
        this.enabled = enabled;
    }

    public boolean isEnabled() {
        return enabled;
    }

    @Transactional
    public Map<String, Object> create(DemoAccessRequest request, String remoteAddress) {
        if (!enabled) {
            throw new ApiException(HttpStatus.NOT_FOUND, "El acceso demo no está disponible");
        }
        String username = request == null || request.usuario() == null ? "" : request.usuario().trim();
        String password = request == null || request.password() == null ? "" : request.password();
        if (!USERNAME.matcher(username).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "El usuario debe tener entre 3 y 50 caracteres (letras, números, punto, guion o guion bajo)");
        }
        if (password.length() < 12 || password.length() > 128) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "La contraseña debe tener entre 12 y 128 caracteres");
        }

        enforceRateLimit(remoteAddress);
        boolean userExists = Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM usuarios WHERE LOWER(Usuario) = LOWER(?))",
                Boolean.class, username));
        if (userExists) {
            throw new ApiException(HttpStatus.CONFLICT, "Ese nombre de usuario ya existe");
        }
        Integer adminRoleActive = jdbc.queryForObject(
                "SELECT COUNT(*) FROM `role` WHERE idrole = ? AND idEstado = 1",
                Integer.class, RoleIds.ADMIN);
        if (adminRoleActive == null || adminRoleActive == 0) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "El perfil administrador no está disponible en este entorno");
        }

        String demoEmail = "demo+" + UUID.randomUUID() + "@example.invalid";
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO usuarios (Usuario, password, email, id_estado) VALUES (?, ?, ?, 1)",
                    Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, username);
            statement.setString(2, passwordHashService.encode(password));
            statement.setString(3, demoEmail);
            return statement;
        }, keys);
        Number generatedId = keys.getKey();
        if (generatedId == null) {
            throw new IllegalStateException("La base de datos no devolvió el ID del usuario demo");
        }
        jdbc.update("INSERT INTO userbyrole (iduser, idrole, idEstado) VALUES (?, ?, 1)",
                generatedId.longValue(), RoleIds.ADMIN);
        return Map.of("ok", true, "message", "Acceso demo creado");
    }

    private void enforceRateLimit(String remoteAddress) {
        String key = remoteAddress == null || remoteAddress.isBlank() ? "unknown" : remoteAddress;
        Instant now = Instant.now();
        AtomicBoolean accepted = new AtomicBoolean();
        lastRequestByIp.compute(key, (address, previous) -> {
            if (previous == null || previous.plus(REQUEST_COOLDOWN).isBefore(now)) {
                accepted.set(true);
                return now;
            }
            return previous;
        });
        if (!accepted.get()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "Espera un minuto antes de solicitar otra cuenta demo");
        }
        if (lastRequestByIp.size() > 10_000) {
            Instant expiredBefore = now.minus(Duration.ofHours(1));
            lastRequestByIp.entrySet().removeIf(entry -> entry.getValue().isBefore(expiredBefore));
        }
    }

    public record DemoAccessRequest(String usuario, String password) {}
}
