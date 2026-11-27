package com.dotacioneszambrano.inventorio.controller;

import com.dotacioneszambrano.inventorio.service.CryptoService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class CryptoConfigController {
    private final CryptoService crypto;

    public CryptoConfigController(CryptoService crypto) { this.crypto = crypto; }

    @GetMapping("/crypto/config")
    public ResponseEntity<Map<String, String>> config() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of("publicKeyBase64", crypto.publicKeyBase64()));
    }
}
