package com.dotacioneszambrano.inventorio.controller;

import com.dotacioneszambrano.inventorio.service.UsuariosService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.dotacioneszambrano.inventorio.security.AuthenticatedUser;

import java.util.List;
import java.util.Map;

@RestController
public class UsuariosController {

    private final UsuariosService service;

    public UsuariosController(UsuariosService service) {
        this.service = service;
    }

    @GetMapping("/Usuarios")
    public List<Map<String, Object>> list() {
        return service.list();
    }

    @PostMapping("/Usuarios")
    public Map<String, Object> create(@RequestBody UsuariosService.CreateUserRequest request) {
        return service.create(request);
    }

    @PostMapping("/Usuarios/{id}/invitation")
    public Map<String, Object> resendInvitation(@PathVariable Long id) {
        return service.resendInvitation(id);
    }

    @DeleteMapping("/Usuarios/{id}")
    public Map<String, Object> deactivate(@PathVariable Long id,
                                          @AuthenticationPrincipal AuthenticatedUser user) {
        return service.deactivate(id, user.idUsuario());
    }
}
