package com.dotacioneszambrano.inventorio.service;

import com.dotacioneszambrano.inventorio.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class ParametrizacionService {

    private static final Map<String, CatalogDefinition> CATALOGS = Map.of(
            "categorias", new CatalogDefinition("categorias", "id_categoria", "nombre", false, false),
            "marcas", new CatalogDefinition("marcas", "id_marca", "nombre", false, false),
            "estilos", new CatalogDefinition("estilos", "id_estilo", "nombre", false, false),
            "tallas", new CatalogDefinition("tallas", "id_talla", "valor", true, true),
            "colores", new CatalogDefinition("colores", "id_color", "nombre", false, false));

    private final JdbcTemplate jdbc;

    public ParametrizacionService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Map<String, Object>> getCatalogs() {
        return jdbc.query("SELECT idparametrizacion, tabla FROM parametrizaciones "
                        + "WHERE IdEstado = 1 ORDER BY idparametrizacion",
                (rs, row) -> {
                    String table = rs.getString("tabla");
                    CatalogDefinition catalog = CATALOGS.get(normalizeTable(table));
                    if (catalog == null) return null;
                    Map<String, Object> result = new LinkedHashMap<>();
                    result.put("id", rs.getObject("idparametrizacion"));
                    result.put("tabla", catalog.table());
                    result.put("nombre", displayName(catalog.table()));
                    return result;
                }).stream().filter(row -> row != null).toList();
    }

    public List<Map<String, Object>> getItems(String table, Long idCategoria, Long idGenero) {
        CatalogDefinition catalog = catalog(table);
        if ("estilos".equals(catalog.table())) {
            return jdbc.query("SELECT e.id_estilo AS id, e.nombre AS nombre, "
                            + "e.id_estado AS activo, e.id_marca AS idMarca, m.nombre AS marca, "
                            + "m.id_estado AS estadoMarca "
                            + "FROM estilos e INNER JOIN marcas m ON m.id_marca = e.id_marca "
                            + "ORDER BY e.id_estilo",
                    (rs, row) -> {
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("id", rs.getObject("id"));
                        item.put("nombre", rs.getString("nombre"));
                        item.put("activo", rs.getInt("activo") == 1);
                        item.put("marca", rs.getString("marca"));
                        return item;
                    });
        }
        if ("marcas".equals(catalog.table())) {
            return jdbc.query("SELECT m.id_marca AS id, m.nombre AS nombre, m.id_estado AS activo, "
                            + "m.id_categoria AS idCategoria, c.nombre AS categoria, c.id_estado AS estadoCategoria "
                            + "FROM marcas m INNER JOIN categorias c ON c.id_categoria = m.id_categoria "
                            + "ORDER BY m.id_marca",
                    (rs, row) -> {
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("id", rs.getObject("id"));
                        item.put("nombre", rs.getString("nombre"));
                        item.put("activo", rs.getInt("activo") == 1);
                        item.put("idCategoria", rs.getObject("idCategoria"));
                        item.put("categoria", rs.getString("categoria"));
                        return item;
                    });
        }
        if ("tallas".equals(catalog.table())) {
            StringBuilder sql = new StringBuilder("SELECT t.id_talla AS id, t.valor AS nombre, t.id_estado AS activo, "
                            + "t.id_categoria AS idCategoria, c.nombre AS categoria, "
                            + "t.id_genero AS idGenero, g.nombre AS genero "
                            + "FROM tallas t INNER JOIN categorias c ON c.id_categoria = t.id_categoria "
                            + "INNER JOIN generos g ON g.id_genero = t.id_genero ");
            List<Object> args = new ArrayList<>();
            if (idCategoria != null) {
                sql.append("WHERE t.id_categoria = ? ");
                args.add(idCategoria);
            }
            if (idGenero != null) {
                sql.append(args.isEmpty() ? "WHERE " : "AND ").append("t.id_genero = ? ");
                args.add(idGenero);
            }
            sql.append("ORDER BY t.id_talla");
            return jdbc.query(sql.toString(), (rs, row) -> {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", rs.getObject("id"));
                item.put("nombre", rs.getString("nombre"));
                item.put("activo", rs.getInt("activo") == 1);
                item.put("idCategoria", rs.getObject("idCategoria"));
                item.put("categoria", rs.getString("categoria"));
                item.put("idGenero", rs.getObject("idGenero"));
                item.put("genero", rs.getString("genero"));
                return item;
            }, args.toArray());
        }
        String sql = "SELECT " + catalog.idColumn() + " AS id, " + catalog.nameColumn()
                + " AS nombre, id_estado AS activo FROM " + catalog.table()
                + " ORDER BY " + catalog.idColumn();
        return jdbc.query(sql, (rs, row) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", rs.getObject("id"));
            item.put("nombre", rs.getString("nombre"));
            item.put("activo", rs.getInt("activo") == 1);
            return item;
        });
    }

    public List<Map<String, Object>> getDependencies(String type) {
        return switch (type) {
            case "categorias" -> jdbc.query("SELECT id_categoria AS id, nombre FROM categorias "
                            + "WHERE id_estado = 1 ORDER BY id_categoria",
                    (rs, row) -> Map.of("id", rs.getObject("id"), "nombre", rs.getString("nombre")));
            case "generos" -> jdbc.query("SELECT id_genero AS id, nombre FROM generos "
                            + "WHERE id_estado = 1 ORDER BY id_genero",
                    (rs, row) -> Map.of("id", rs.getObject("id"), "nombre", rs.getString("nombre")));
            case "marcas" -> jdbc.query("SELECT id_marca AS id, nombre FROM marcas "
                            + "WHERE id_estado = 1 ORDER BY id_marca",
                    (rs, row) -> Map.of("id", rs.getObject("id"), "nombre", rs.getString("nombre")));
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "Catálogo relacionado no permitido");
        };
    }

    @Transactional
    public Map<String, Object> add(String table, Map<String, Object> body) {
        CatalogDefinition catalog = catalog(table);
        String name = text(body.get("nombre"));
        if (name.isBlank()) throw new ApiException(HttpStatus.BAD_REQUEST, "El nombre es obligatorio");
        if (exists(catalog, name, body)) {
            throw new ApiException(HttpStatus.CONFLICT, "Ya existe un registro con ese nombre");
        }

        int inserted = switch (catalog.table()) {
            case "categorias" -> jdbc.update("INSERT INTO categorias (nombre, id_estado) VALUES (?, 1)", name);
            case "colores" -> jdbc.update("INSERT INTO colores (nombre, id_estado) VALUES (?, 1)", name);
            case "marcas" -> jdbc.update("INSERT INTO marcas (nombre, id_categoria, id_estado) VALUES (?, ?, 1)",
                    name, requiredId(body, "idCategoria", "Selecciona una categoría"));
            case "estilos" -> jdbc.update("INSERT INTO estilos (nombre, id_marca, id_estado) VALUES (?, ?, 1)",
                    name, requiredId(body, "idMarca", "Selecciona una marca"));
            case "tallas" -> jdbc.update("INSERT INTO tallas (valor, id_categoria, id_genero, id_estado) "
                            + "VALUES (?, ?, ?, 1)", name,
                    requiredId(body, "idCategoria", "Selecciona una categoría"),
                    requiredId(body, "idGenero", "Selecciona un género"));
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "Parametrización no permitida");
        };
        if (inserted != 1) throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "No se pudo agregar el registro");
        return Map.of("ok", true);
    }

    @Transactional
    public void setActive(String table, Long id, boolean active) {
        CatalogDefinition catalog = catalog(table);
        int changed = jdbc.update("UPDATE " + catalog.table() + " SET id_estado = ? WHERE "
                        + catalog.idColumn() + " = ?", active ? 1 : 2, id);
        if (changed == 0) throw new ApiException(HttpStatus.NOT_FOUND, "No se encontró el registro");
    }

    @Transactional
    public void update(String table, Long id, Map<String, Object> body) {
        CatalogDefinition catalog = catalog(table);
        String name = text(body.get("nombre"));
        if (name.isBlank()) throw new ApiException(HttpStatus.BAD_REQUEST, "El nombre es obligatorio");
        if (name.length() > 120) throw new ApiException(HttpStatus.BAD_REQUEST, "El nombre no puede superar 120 caracteres");
        if (existsForOther(catalog, id, name, body)) {
            throw new ApiException(HttpStatus.CONFLICT, "Ya existe un registro con ese nombre");
        }
        Integer currentCount = jdbc.queryForObject("SELECT COUNT(*) FROM " + catalog.table() + " WHERE "
                + catalog.idColumn() + " = ?", Integer.class, id);
        if (currentCount == null || currentCount == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "No se encontró el registro");
        }

        int changed = switch (catalog.table()) {
            case "categorias", "colores" -> jdbc.update("UPDATE " + catalog.table() + " SET "
                    + catalog.nameColumn() + " = ? WHERE " + catalog.idColumn() + " = ?", name, id);
            case "marcas" -> jdbc.update("UPDATE marcas SET nombre = ?, id_categoria = ? WHERE id_marca = ?",
                    name, requiredId(body, "idCategoria", "Selecciona una categoría"), id);
            case "estilos" -> jdbc.update("UPDATE estilos SET nombre = ?, id_marca = ? WHERE id_estilo = ?",
                    name, requiredId(body, "idMarca", "Selecciona una marca"), id);
            case "tallas" -> jdbc.update("UPDATE tallas SET valor = ?, id_categoria = ?, id_genero = ? WHERE id_talla = ?",
                    name, requiredId(body, "idCategoria", "Selecciona una categoría"),
                    requiredId(body, "idGenero", "Selecciona un género"), id);
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "Parametrización no permitida");
        };
    }

    @Transactional
    public void delete(String table, Long id) {
        setActive(table, id, false);
    }

    private boolean exists(CatalogDefinition catalog, String name, Map<String, Object> body) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM ").append(catalog.table())
                .append(" WHERE LOWER(").append(catalog.nameColumn()).append(") = LOWER(?)");
        List<Object> args = new ArrayList<>();
        args.add(name);
        if (catalog.requiresCategory()) {
            sql.append(" AND id_categoria = ?");
            args.add(requiredId(body, "idCategoria", "Selecciona una categoría"));
        }
        if (catalog.requiresGender()) {
            sql.append(" AND id_genero = ?");
            args.add(requiredId(body, "idGenero", "Selecciona un género"));
        }
        if ("estilos".equals(catalog.table())) {
            sql.append(" AND id_marca = ?");
            args.add(requiredId(body, "idMarca", "Selecciona una marca"));
        }
        Integer count = jdbc.queryForObject(sql.toString(), Integer.class, args.toArray());
        return count != null && count > 0;
    }

    private boolean existsForOther(CatalogDefinition catalog, Long id, String name, Map<String, Object> body) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM ").append(catalog.table())
                .append(" WHERE LOWER(").append(catalog.nameColumn()).append(") = LOWER(?) AND ")
                .append(catalog.idColumn()).append(" <> ?");
        List<Object> args = new ArrayList<>();
        args.add(name);
        args.add(id);
        if (catalog.requiresCategory()) {
            sql.append(" AND id_categoria = ?");
            args.add(requiredId(body, "idCategoria", "Selecciona una categoría"));
        }
        if (catalog.requiresGender()) {
            sql.append(" AND id_genero = ?");
            args.add(requiredId(body, "idGenero", "Selecciona un género"));
        }
        if ("estilos".equals(catalog.table())) {
            sql.append(" AND id_marca = ?");
            args.add(requiredId(body, "idMarca", "Selecciona una marca"));
        }
        Integer count = jdbc.queryForObject(sql.toString(), Integer.class, args.toArray());
        return count != null && count > 0;
    }

    private static CatalogDefinition catalog(String table) {
        CatalogDefinition result = CATALOGS.get(normalizeTable(table));
        if (result == null) throw new ApiException(HttpStatus.NOT_FOUND, "Parametrización no disponible");
        return result;
    }

    private static String normalizeTable(String table) {
        return table == null ? "" : table.trim().toLowerCase(Locale.ROOT);
    }

    private static String displayName(String table) {
        return switch (table) {
            case "categorias" -> "Categorías";
            case "marcas" -> "Marcas";
            case "estilos" -> "Estilos";
            case "tallas" -> "Tallas";
            case "colores" -> "Colores";
            default -> table;
        };
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static Long requiredId(Map<String, Object> body, String key, String message) {
        Long id = optionalId(body.get(key));
        if (id == null || id <= 0) throw new ApiException(HttpStatus.BAD_REQUEST, message);
        return id;
    }

    private static Long optionalId(Object value) {
        if (value == null || String.valueOf(value).isBlank()) return null;
        try {
            return value instanceof Number number ? number.longValue() : Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "El valor relacionado no es válido");
        }
    }

    private record CatalogDefinition(String table, String idColumn, String nameColumn,
                                     boolean requiresCategory, boolean requiresGender) {}
}
