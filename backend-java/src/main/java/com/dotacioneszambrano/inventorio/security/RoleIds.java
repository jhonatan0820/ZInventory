package com.dotacioneszambrano.inventorio.security;

public final class RoleIds {

    public static final int ADMIN = 1;
    public static final int CONSULTA = 2;
    public static final int INGRESOS = 3;
    public static final int VENTAS = 4;
    public static final int JEFE_STOCK = 5;

    private RoleIds() {}

    public static String authority(int idRole) {
        return Integer.toString(idRole);
    }
}
