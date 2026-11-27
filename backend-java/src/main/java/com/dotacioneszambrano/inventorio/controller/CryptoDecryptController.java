package com.dotacioneszambrano.inventorio.controller;

import com.dotacioneszambrano.inventorio.service.CryptoService;
import com.dotacioneszambrano.inventorio.security.CryptoDecryptPermit;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Map;

/** Authenticated bridge that lets the browser decrypt global service envelopes without exposing service secrets. */
@RestController
public class CryptoDecryptController {
    private final CryptoService crypto;
    private final CryptoDecryptPermit decryptPermits;

    public CryptoDecryptController(CryptoService crypto, CryptoDecryptPermit decryptPermits) {
        this.crypto = crypto;
        this.decryptPermits = decryptPermits;
    }

    @PostMapping("/crypto/decrypt")
    public ResponseEntity<?> decrypt(@RequestBody Map<String, String> body, HttpServletRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean tokenServiceAuthenticated = authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof org.springframework.security.authentication.AnonymousAuthenticationToken);
        var session = request.getSession(false);
        boolean issuedToSession = decryptPermits.consume(session, body.get("data"));
        if (!tokenServiceAuthenticated && !issuedToSession)
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Autenticación requerida"));
        return ResponseEntity.ok(Map.of("data", crypto.decrypt(body.get("data"))));
    }
}
