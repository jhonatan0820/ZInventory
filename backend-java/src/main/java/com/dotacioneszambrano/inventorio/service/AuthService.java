package com.dotacioneszambrano.inventorio.service;

import com.dotacioneszambrano.inventorio.entity.PasswordReset;
import com.dotacioneszambrano.inventorio.entity.Usuario;
import com.dotacioneszambrano.inventorio.exception.ApiException;
import com.dotacioneszambrano.inventorio.repository.PasswordResetRepository;
import com.dotacioneszambrano.inventorio.repository.UsuarioRepository;
import com.dotacioneszambrano.inventorio.repository.UserRoleRepository;
import com.dotacioneszambrano.inventorio.security.AuthenticatedUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    private final UsuarioRepository usuarioRepository;
    private final PasswordResetRepository passwordResetRepository;
    private final UserRoleRepository userRoleRepository;
    private final PasswordHashService passwordHashService;
    private final MailService mailService;

    public AuthService(UsuarioRepository usuarioRepository,
                       PasswordResetRepository passwordResetRepository,
                       UserRoleRepository userRoleRepository,
                       PasswordHashService passwordHashService,
                       MailService mailService) {
        this.usuarioRepository = usuarioRepository;
        this.passwordResetRepository = passwordResetRepository;
        this.userRoleRepository = userRoleRepository;
        this.passwordHashService = passwordHashService;
        this.mailService = mailService;
    }

    @Transactional
    public AuthenticatedUser login(String usuario, String password) {
        if (usuario == null || usuario.isBlank() || password == null || password.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Completa todos los campos");
        }
        Usuario account = usuarioRepository.findByUsuarioAndIdEstado(usuario, 1)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Credenciales inválidas"));
        if (!passwordHashService.matches(password, account.getPassword())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Credenciales inválidas");
        }
        List<Integer> roleIds = userRoleRepository.findActiveRoleIds(account.getIdUsuario()).stream()
                .distinct().sorted().toList();
        if (roleIds.isEmpty()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "El usuario no tiene roles activos asignados");
        }
        return new AuthenticatedUser(account.getIdUsuario(), account.getUsuario(), roleIds);
    }

    @Transactional
    public void solicitarReset(String email) {
        if (email == null || email.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Email requerido");
        }
        Usuario account = usuarioRepository.findByEmailAndIdEstado(email, 1).orElse(null);
        if (account == null) return;

        String token = UUID.randomUUID().toString();
        LocalDateTime expiresAt = LocalDateTime.now(ZoneOffset.UTC).plusMinutes(5);
        PasswordReset reset = passwordResetRepository.findFirstByIdUsuario(account.getIdUsuario())
                .orElseGet(() -> new PasswordReset(account.getIdUsuario(), token, expiresAt, 4));
        reset.setToken(token);
        reset.setExpira(expiresAt);
        reset.setIdEstado(4);
        passwordResetRepository.save(reset);

        try {
            mailService.enviarCorreoRecuperacion(email, token);
        } catch (Exception mailError) {
            log.error("ERROR enviando correo: {}", mailError.getMessage());
        }
    }

    @Transactional
    public boolean resetPassword(String token, String password) {
        if (token == null || token.isBlank() || password == null || password.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Datos incompletos");
        }
        PasswordReset reset = passwordResetRepository.findValidToken(token)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.BAD_REQUEST, "Token inválido o expirado"));
        Usuario account = usuarioRepository.findById(reset.getIdUsuario())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.BAD_REQUEST, "Token inválido o expirado"));
        boolean activationToken = token.startsWith("ACT-");
        if (activationToken && account.getIdEstado() != null && account.getIdEstado() == 2) {
            account.setIdEstado(1);
        }
        account.setPassword(passwordHashService.encode(password));
        usuarioRepository.save(account);
        reset.setIdEstado(3);
        passwordResetRepository.save(reset);
        return activationToken;
    }
}
