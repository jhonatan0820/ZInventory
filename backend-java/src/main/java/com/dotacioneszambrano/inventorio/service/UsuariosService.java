package com.dotacioneszambrano.inventorio.service;

import com.dotacioneszambrano.inventorio.entity.PasswordReset;
import com.dotacioneszambrano.inventorio.entity.Usuario;
import com.dotacioneszambrano.inventorio.exception.ApiException;
import com.dotacioneszambrano.inventorio.repository.PasswordResetRepository;
import com.dotacioneszambrano.inventorio.repository.UsuarioRepository;
import org.springframework.http.HttpStatus;
import com.dotacioneszambrano.inventorio.security.RoleIds;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class UsuariosService {

    private static final long PROTECTED_OWNER_USER_ID = 1L;
    private static final Map<Integer, String> ROLE_NAMES = Map.of(
            1, "ADMINISTRADOR", 2, "CONSULTA", 3, "INGRESOS", 4, "VENTAS", 5, "JEFE STOCK");
    private static final Pattern USERNAME = Pattern.compile("^[\\p{L}\\p{N}._-]{3,50}$");
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final UsuarioRepository usuarioRepository;
    private final PasswordResetRepository passwordResetRepository;
    private final PasswordHashService passwordHashService;
    private final MailService mailService;

    public UsuariosService(JdbcTemplate jdbc, UsuarioRepository usuarioRepository,
                           PasswordResetRepository passwordResetRepository,
                           PasswordHashService passwordHashService, MailService mailService) {
        this.jdbc = jdbc;
        this.usuarioRepository = usuarioRepository;
        this.passwordResetRepository = passwordResetRepository;
        this.passwordHashService = passwordHashService;
        this.mailService = mailService;
    }

    public List<Map<String, Object>> list() {
        return jdbc.query("""
                SELECT u.idUsuario AS id, u.Usuario AS usuario, u.email AS email,
                       u.id_estado AS estado,
                       COALESCE(GROUP_CONCAT(DISTINCT CASE WHEN ubr.idEstado = 1 AND r.idEstado = 1
                           THEN r.idrole END ORDER BY r.idrole SEPARATOR ','), '') AS roleIds
                FROM usuarios u
                LEFT JOIN userbyrole ubr ON ubr.iduser = u.idUsuario
                LEFT JOIN `role` r ON r.idrole = ubr.idrole
                WHERE u.id_estado = 1
                  AND u.idUsuario <> ?
                GROUP BY u.idUsuario, u.Usuario, u.email, u.id_estado
                ORDER BY u.idUsuario DESC
                """, (rs, row) -> {
            List<Integer> roleIds = Arrays.stream(rs.getString("roleIds").split(","))
                    .filter(value -> !value.isBlank()).map(Integer::valueOf).toList();
            return Map.<String, Object>of(
                    "id", rs.getLong("id"),
                    "usuario", java.util.Objects.toString(rs.getString("usuario"), ""),
                    "email", java.util.Objects.toString(rs.getString("email"), ""),
                    "activo", rs.getInt("estado") == 1,
                    "roleIds", roleIds,
                    "roles", roleIds.stream().map(ROLE_NAMES::get).filter(name -> name != null).toList());
        }, PROTECTED_OWNER_USER_ID);
    }

    @Transactional
    public Map<String, Object> create(CreateUserRequest request) {
        String username = request == null || request.usuario() == null ? "" : request.usuario().trim();
        String email = request == null || request.email() == null ? "" : request.email().trim().toLowerCase();
        List<Integer> roles = request == null || request.roleIds() == null ? List.of() : request.roleIds().stream()
                .filter(id -> id != null).distinct().toList();
        validate(username, email, roles);

        List<AccountMatch> emailMatches = jdbc.query(
                "SELECT idUsuario, id_estado FROM usuarios WHERE LOWER(email) = LOWER(?) ORDER BY idUsuario",
                (rs, row) -> new AccountMatch(rs.getLong("idUsuario"), rs.getInt("id_estado")), email);
        if (emailMatches.stream().anyMatch(match -> match.id() == PROTECTED_OWNER_USER_ID)) {
            throw new ApiException(HttpStatus.CONFLICT, "Ese correo pertenece a la cuenta principal protegida");
        }
        if (emailMatches.stream().anyMatch(match -> match.state() == 1)) {
            throw new ApiException(HttpStatus.CONFLICT, "Ese correo ya está asociado a un usuario activo");
        }
        if (emailMatches.size() > 1 || emailMatches.stream().anyMatch(match -> match.state() != 2)) {
            throw new ApiException(HttpStatus.CONFLICT, "No se puede reutilizar ese correo porque tiene cuentas duplicadas");
        }
        Long reusableAccountId = emailMatches.isEmpty() ? null : emailMatches.get(0).id();
        String usernameConflictSql = reusableAccountId == null
                ? "SELECT EXISTS(SELECT 1 FROM usuarios WHERE LOWER(Usuario) = LOWER(?))"
                : "SELECT EXISTS(SELECT 1 FROM usuarios WHERE LOWER(Usuario) = LOWER(?) AND idUsuario <> ?)";
        Object[] usernameArgs = reusableAccountId == null
                ? new Object[]{username} : new Object[]{username, reusableAccountId};
        if (Boolean.TRUE.equals(jdbc.queryForObject(usernameConflictSql, Boolean.class, usernameArgs))) {
            throw new ApiException(HttpStatus.CONFLICT, "Ese nombre de usuario ya está registrado");
        }

        String temporaryPassword = UUID.randomUUID() + Long.toHexString(RANDOM.nextLong());
        String passwordHash = passwordHashService.encode(temporaryPassword);
        long userId;
        if (reusableAccountId != null) {
            int updated = jdbc.update("""
                    UPDATE usuarios
                    SET Usuario = ?, password = ?, email = ?, id_estado = 2
                    WHERE idUsuario = ? AND id_estado = 2
                    """, username, passwordHash, email, reusableAccountId);
            if (updated == 0) throw new ApiException(HttpStatus.CONFLICT, "La cuenta cambió mientras se procesaba la solicitud");
            userId = reusableAccountId;
        } else {
            KeyHolder keys = new GeneratedKeyHolder();
            jdbc.update(connection -> {
                PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO usuarios (Usuario, password, email, id_estado) VALUES (?, ?, ?, 2)",
                        Statement.RETURN_GENERATED_KEYS);
                statement.setString(1, username);
                statement.setString(2, passwordHash);
                statement.setString(3, email);
                return statement;
            }, keys);
            Number generatedId = keys.getKey();
            if (generatedId == null) throw new IllegalStateException("La base de datos no devolvió el ID del usuario");
            userId = generatedId.longValue();
        }
        for (Integer roleId : roles) {
            int restored = reusableAccountId == null ? 0 : jdbc.update(
                    "UPDATE userbyrole SET idEstado = 1 WHERE iduser = ? AND idrole = ? AND idEstado <> 1",
                    userId, roleId);
            if (restored == 0 && (reusableAccountId == null || !Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM userbyrole WHERE iduser = ? AND idrole = ? AND idEstado = 1)",
                    Boolean.class, userId, roleId)))) {
                jdbc.update("INSERT INTO userbyrole (iduser, idrole, idEstado) VALUES (?, ?, 1)", userId, roleId);
            }
        }
        boolean invitationSent = sendInvitation(userId, email);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("id", userId);
        result.put("usuario", username);
        result.put("invitationSent", invitationSent);
        if (!invitationSent) result.put("message", "La cuenta quedó pendiente de activación. Corrige el servicio de correo y usa el botón para reintentar el envío.");
        return result;
    }

    @Transactional
    public Map<String, Object> resendInvitation(Long userId) {
        Usuario account = usuarioRepository.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "No se encontró el usuario"));
        if (account.getIdEstado() == null || account.getIdEstado() != 2) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "La cuenta ya está activa o no está pendiente de activación");
        }
        boolean sent = sendInvitation(userId, account.getEmail());
        return Map.of("ok", sent, "invitationSent", sent,
                "message", sent ? "Enlace de activación enviado" : "No se pudo enviar el correo. Inténtalo de nuevo.");
    }

    @Transactional
    public Map<String, Object> deactivate(Long userId, Long actingUserId) {
        if (userId != null && userId == PROTECTED_OWNER_USER_ID) {
            throw new ApiException(HttpStatus.FORBIDDEN, "La cuenta principal del propietario está protegida");
        }
        if (userId == null || userId.equals(actingUserId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "No puedes desactivar tu propia cuenta desde esta pantalla");
        }

        List<Integer> states = jdbc.query(
                "SELECT id_estado FROM usuarios WHERE idUsuario = ?",
                (rs, row) -> rs.getInt("id_estado"), userId);
        if (states.isEmpty() || states.get(0) != 1) {
            throw new ApiException(HttpStatus.NOT_FOUND, "No se encontró un usuario activo con ese ID");
        }

        List<Long> activeAdmins = jdbc.query("""
                SELECT u.idUsuario
                FROM usuarios u
                WHERE u.id_estado = 1
                  AND EXISTS (
                      SELECT 1 FROM userbyrole ubr
                      WHERE ubr.iduser = u.idUsuario
                        AND ubr.idrole = ?
                        AND ubr.idEstado = 1
                  )
                ORDER BY u.idUsuario
                FOR UPDATE
                """, (rs, row) -> rs.getLong("idUsuario"), RoleIds.ADMIN);
        if (activeAdmins.contains(userId) && activeAdmins.size() <= 1) {
            throw new ApiException(HttpStatus.CONFLICT, "No puedes desactivar al último administrador activo");
        }

        int changed = jdbc.update("UPDATE usuarios SET id_estado = 2 WHERE idUsuario = ? AND id_estado = 1", userId);
        if (changed == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "La cuenta ya fue desactivada");
        }
        jdbc.update("UPDATE userbyrole SET idEstado = 2 WHERE iduser = ? AND idEstado = 1", userId);
        return Map.of("ok", true, "message", "Usuario eliminado correctamente");
    }

    private boolean sendInvitation(Long userId, String email) {
        String token = "ACT-" + UUID.randomUUID();
        LocalDateTime expires = LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30);
        PasswordReset reset = passwordResetRepository.findFirstByIdUsuario(userId)
                .orElseGet(() -> new PasswordReset(userId, token, expires, 4));
        reset.setToken(token);
        reset.setExpira(expires);
        reset.setIdEstado(4);
        passwordResetRepository.save(reset);
        try {
            mailService.enviarCorreoActivacionCuenta(email, token);
            return true;
        } catch (RuntimeException mailError) {
            return false;
        }
    }

    private void validate(String username, String email, List<Integer> roles) {
        if (!USERNAME.matcher(username).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "El usuario debe tener entre 3 y 50 caracteres (letras, números, punto, guion o guion bajo)");
        }
        if (email.length() > 190 || !EMAIL.matcher(email).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Escribe un correo electrónico válido");
        }
        if (roles.isEmpty() || roles.stream().anyMatch(role -> !ROLE_NAMES.containsKey(role))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Selecciona al menos un rol válido");
        }
        for (Integer role : roles) {
            Integer active = jdbc.queryForObject("SELECT COUNT(*) FROM `role` WHERE idrole = ? AND idEstado = 1", Integer.class, role);
            if (active == null || active == 0) throw new ApiException(HttpStatus.BAD_REQUEST, "Uno de los roles seleccionados no está activo");
        }
    }

    public record CreateUserRequest(String usuario, String email, List<Integer> roleIds) {}
    private record AccountMatch(long id, int state) {}
}
