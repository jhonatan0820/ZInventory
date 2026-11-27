package com.dotacioneszambrano.inventorio.controller;

import com.dotacioneszambrano.inventorio.service.AuthService;
import com.dotacioneszambrano.inventorio.security.AuthenticatedUser;
import com.dotacioneszambrano.inventorio.service.TokenServiceClient;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class AuthController {

    private final AuthService authService;
    private final TokenServiceClient tokenServiceClient;

    public AuthController(AuthService authService, TokenServiceClient tokenServiceClient) {
        this.authService = authService;
        this.tokenServiceClient = tokenServiceClient;
    }

    // POST /Login  { usuario, password }
    @PostMapping("/Login")
    public Map<String, Object> login(@RequestBody Map<String, String> body, HttpServletRequest request) {
        String usuario = body.getOrDefault("usuario", "").trim();
        String password = body.getOrDefault("password", "");
        AuthenticatedUser user = authService.login(usuario, password);
        String accessToken = tokenServiceClient.createUserAccessToken(user);
        HttpSession currentSession = request.getSession(false);
        if (currentSession != null) {
            currentSession.invalidate();
        }
        HttpSession session = request.getSession(true);
        session.setAttribute("idUsuario", user.idUsuario());
        session.setAttribute("usuario", user.username());
        return Map.of(
                "ok", true,
                "accessToken", accessToken,
                "tokenType", "Bearer",
                "usuario", user.username(),
                "roleIds", user.roleIds());
    }

    // GET /CheckSession
    @GetMapping("/CheckSession")
    public ResponseEntity<Map<String, Object>> checkSession(
            @AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.ok(Map.of(
                "ok", true,
                "usuario", user.username(),
                "roleIds", user.roleIds()));
    }

    // POST /Logout
    @PostMapping("/Logout")
    public Map<String, Object> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return Map.of("ok", true);
    }

    // POST /RecuperarPassword  { email }
    @PostMapping("/RecuperarPassword")
    public Map<String, Object> recuperar(@RequestBody Map<String, String> body) {
        authService.solicitarReset(body.getOrDefault("email", "").trim());
        return Map.of("ok", true);
    }

    // POST /ResetPassword  { token, password }
    @PostMapping("/ResetPassword")
    public Map<String, Object> reset(@RequestBody Map<String, String> body) {
        boolean activation = authService.resetPassword(body.get("token"), body.get("password"));
        return Map.of("ok", true, "activated", activation);
    }
}
