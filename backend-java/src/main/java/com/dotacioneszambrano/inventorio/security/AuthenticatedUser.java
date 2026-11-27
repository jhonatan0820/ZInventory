package com.dotacioneszambrano.inventorio.security;

import java.util.List;

public record AuthenticatedUser(Long idUsuario, String username, List<Integer> roleIds) {
    public AuthenticatedUser {
        roleIds = List.copyOf(roleIds);
    }
}
