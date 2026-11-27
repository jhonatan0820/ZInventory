package com.dotacioneszambrano.inventorio.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

@Repository
public class MovimientoInventarioRepository {

    private final JdbcTemplate jdbc;

    public MovimientoInventarioRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void registrarSalida(Long idVariante, Integer cantidad, Integer stockAnterior,
                                Integer stockNuevo, Double precioVenta, Double totalVenta) {
        jdbc.update("""
                INSERT INTO movimientos_inventario
                (id_variante, tipo, cantidad, stock_anterior, stock_nuevo,
                 fecha, precio_venta, fecha_venta, total_venta)
                VALUES (?, 'SALIDA', ?, ?, ?, NOW(), ?, NOW(), ?)
                """, idVariante, cantidad, stockAnterior, stockNuevo, precioVenta, totalVenta);
    }

    public void registrarEntrada(Long idVariante, Integer cantidad,
                                 Integer stockAnterior, Integer stockNuevo) {
        jdbc.update("""
                INSERT INTO movimientos_inventario
                (id_variante, tipo, cantidad, stock_anterior, stock_nuevo, fecha)
                VALUES (?, 'ENTRADA', ?, ?, ?, NOW())
                """, idVariante, cantidad, stockAnterior, stockNuevo);
    }

    public List<Map<String, Object>> findRecentMovements() {
        return jdbc.queryForList("""
                SELECT m.id_movimiento, m.tipo, m.cantidad, m.stock_anterior, m.stock_nuevo,
                       DATE_FORMAT(
                           CONVERT_TZ(
                               CASE WHEN m.tipo = 'SALIDA' THEN COALESCE(m.fecha_venta, m.fecha)
                                    ELSE m.fecha END,
                               @@session.time_zone, '-05:00'),
                           '%Y-%m-%d %H:%i:%s') AS fecha,
                       m.precio_venta, m.total_venta, p.nombre AS producto,
                       c.nombre AS color, t.valor AS talla
                FROM movimientos_inventario m
                JOIN variantes v ON v.id_variante = m.id_variante
                JOIN productos p ON p.id_producto = v.id_producto
                LEFT JOIN colores c ON c.id_color = v.id_color
                LEFT JOIN tallas t ON t.id_talla = v.id_talla
                ORDER BY m.id_movimiento DESC
                LIMIT 10
                """);
    }

    public List<Map<String, Object>> findLatestSale(Long productId, String productName) {
        String productFilter;
        Object filterValue;
        if (productId != null) {
            productFilter = "p.id_producto = ?";
            filterValue = productId;
        } else {
            productFilter = "LOWER(TRIM(p.nombre)) = LOWER(TRIM(?))";
            filterValue = productName;
        }

        String query = """
                SELECT m.id_movimiento, m.id_variante,
                       UNIX_TIMESTAMP(COALESCE(m.fecha_venta, m.fecha))
                           AS fecha_venta_epoch,
                       m.cantidad, m.stock_anterior, m.stock_nuevo,
                       m.precio_venta, m.total_venta, p.id_producto,
                       p.nombre AS producto, c.nombre AS color, t.valor AS talla
                FROM movimientos_inventario m
                JOIN variantes v ON v.id_variante = m.id_variante
                JOIN productos p ON p.id_producto = v.id_producto
                LEFT JOIN colores c ON c.id_color = v.id_color
                LEFT JOIN tallas t ON t.id_talla = v.id_talla
                WHERE m.tipo = 'SALIDA' AND
                """ + productFilter + " ORDER BY m.id_movimiento DESC LIMIT 1";
        return jdbc.queryForList(query, filterValue);
    }
    public List<Map<String, Object>> findHistory(
            java.time.LocalDate from, java.time.LocalDate to, String type, String product, String brand, int limit, int offset) {
        QueryParts filter = historyFilter(from, to, type, product, brand);
        String sql = """
                SELECT m.id_movimiento AS id, m.tipo AS tipo,
                       DATE_FORMAT(CONVERT_TZ(COALESCE(m.fecha_venta, m.fecha), @@session.time_zone, '-05:00'),
                                   '%Y-%m-%d %H:%i:%s') AS fecha,
                       p.id_producto AS id_producto, p.nombre AS producto, ma.nombre AS marca,
                       v.id_variante AS id_variante, c.nombre AS color, t.valor AS talla,
                       m.cantidad AS cantidad, m.stock_anterior AS stock_anterior,
                       m.stock_nuevo AS stock_nuevo,
                       CASE WHEN m.tipo = 'SALIDA' THEN COALESCE(m.precio_venta, 0)
                            ELSE COALESCE(v.precio, 0) END AS precio_unitario,
                       CASE WHEN m.tipo = 'SALIDA' THEN COALESCE(m.total_venta, m.precio_venta * m.cantidad, 0)
                            ELSE COALESCE(v.precio, 0) * m.cantidad END AS total,
                       CASE WHEN m.tipo = 'SALIDA'
                            THEN COALESCE(m.total_venta, m.precio_venta * m.cantidad, 0)
                                 - COALESCE(v.precio, 0) * m.cantidad
                            ELSE NULL END AS utilidad_estimada
                FROM movimientos_inventario m
                JOIN variantes v ON v.id_variante = m.id_variante
                JOIN productos p ON p.id_producto = v.id_producto
                LEFT JOIN marcas ma ON ma.id_marca = p.id_marca
                LEFT JOIN colores c ON c.id_color = v.id_color
                LEFT JOIN tallas t ON t.id_talla = v.id_talla
                """ + filter.where + " ORDER BY COALESCE(m.fecha_venta, m.fecha) DESC, m.id_movimiento DESC LIMIT ? OFFSET ?";
        List<Object> args = new java.util.ArrayList<>(filter.args);
        args.add(limit);
        args.add(offset);
        return jdbc.queryForList(sql, args.toArray());
    }

    public long countHistory(java.time.LocalDate from, java.time.LocalDate to, String type, String product, String brand) {
        QueryParts filter = historyFilter(from, to, type, product, brand);
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM movimientos_inventario m
                JOIN variantes v ON v.id_variante = m.id_variante
                JOIN productos p ON p.id_producto = v.id_producto
                LEFT JOIN marcas ma ON ma.id_marca = p.id_marca
                LEFT JOIN colores c ON c.id_color = v.id_color
                LEFT JOIN tallas t ON t.id_talla = v.id_talla
                """ + filter.where, Long.class, filter.args.toArray());
        return count == null ? 0 : count;
    }

    public Map<String, Object> summarizeHistory(java.time.LocalDate from, java.time.LocalDate to, String product, String brand) {
        QueryParts filter = historyFilter(from, to, null, product, brand);
        return jdbc.queryForMap("""
                SELECT
                  COALESCE(SUM(CASE WHEN m.tipo = 'SALIDA' THEN 1 ELSE 0 END), 0) AS ventas,
                  COALESCE(SUM(CASE WHEN m.tipo = 'SALIDA' THEN m.cantidad ELSE 0 END), 0) AS unidades_vendidas,
                  COALESCE(SUM(CASE WHEN m.tipo = 'SALIDA' THEN COALESCE(m.total_venta, m.precio_venta * m.cantidad, 0) ELSE 0 END), 0) AS total_ventas,
                  COALESCE(SUM(CASE WHEN m.tipo = 'SALIDA' THEN COALESCE(m.total_venta, m.precio_venta * m.cantidad, 0) - COALESCE(v.precio, 0) * m.cantidad ELSE 0 END), 0) AS utilidad_estimada,
                  COALESCE(SUM(CASE WHEN m.tipo = 'ENTRADA' THEN 1 ELSE 0 END), 0) AS compras,
                  COALESCE(SUM(CASE WHEN m.tipo = 'ENTRADA' THEN m.cantidad ELSE 0 END), 0) AS unidades_compradas,
                  COALESCE(SUM(CASE WHEN m.tipo = 'ENTRADA' THEN COALESCE(v.precio, 0) * m.cantidad ELSE 0 END), 0) AS total_compras
                FROM movimientos_inventario m
                JOIN variantes v ON v.id_variante = m.id_variante
                JOIN productos p ON p.id_producto = v.id_producto
                LEFT JOIN marcas ma ON ma.id_marca = p.id_marca
                LEFT JOIN colores c ON c.id_color = v.id_color
                LEFT JOIN tallas t ON t.id_talla = v.id_talla
                """ + filter.where, filter.args.toArray());
    }

    public List<Map<String, Object>> monthlyHistory(java.time.LocalDate from, java.time.LocalDate to, String product, String brand) {
        QueryParts filter = historyFilter(from, to, null, product, brand);
        return jdbc.queryForList("""
                SELECT DATE_FORMAT(CONVERT_TZ(COALESCE(m.fecha_venta, m.fecha), @@session.time_zone, '-05:00'), '%Y-%m') AS periodo,
                       COALESCE(SUM(CASE WHEN m.tipo = 'SALIDA' THEN COALESCE(m.total_venta, m.precio_venta * m.cantidad, 0) ELSE 0 END), 0) AS ventas,
                       COALESCE(SUM(CASE WHEN m.tipo = 'ENTRADA' THEN COALESCE(v.precio, 0) * m.cantidad ELSE 0 END), 0) AS compras
                FROM movimientos_inventario m
                JOIN variantes v ON v.id_variante = m.id_variante
                JOIN productos p ON p.id_producto = v.id_producto
                LEFT JOIN marcas ma ON ma.id_marca = p.id_marca
                LEFT JOIN colores c ON c.id_color = v.id_color
                LEFT JOIN tallas t ON t.id_talla = v.id_talla
                """ + filter.where + " GROUP BY periodo ORDER BY periodo ASC", filter.args.toArray());
    }

    public List<Map<String, Object>> productHistory(java.time.LocalDate from, java.time.LocalDate to, String product, String brand) {
        QueryParts filter = historyFilter(from, to, null, product, brand);
        return jdbc.queryForList("""
                SELECT p.id_producto AS id_producto, p.nombre AS producto, ma.nombre AS marca,
                       COALESCE(SUM(CASE WHEN m.tipo = 'SALIDA' THEN m.cantidad ELSE 0 END), 0) AS unidades_vendidas,
                       COALESCE(SUM(CASE WHEN m.tipo = 'SALIDA' THEN COALESCE(m.total_venta, m.precio_venta * m.cantidad, 0) ELSE 0 END), 0) AS total_ventas,
                       COALESCE(SUM(CASE WHEN m.tipo = 'ENTRADA' THEN m.cantidad ELSE 0 END), 0) AS unidades_compradas,
                       COALESCE(SUM(CASE WHEN m.tipo = 'ENTRADA' THEN COALESCE(v.precio, 0) * m.cantidad ELSE 0 END), 0) AS total_compras
                FROM movimientos_inventario m
                JOIN variantes v ON v.id_variante = m.id_variante
                JOIN productos p ON p.id_producto = v.id_producto
                LEFT JOIN marcas ma ON ma.id_marca = p.id_marca
                LEFT JOIN colores c ON c.id_color = v.id_color
                LEFT JOIN tallas t ON t.id_talla = v.id_talla
                """ + filter.where + " GROUP BY p.id_producto, p.nombre, ma.nombre ORDER BY total_ventas DESC, total_compras DESC LIMIT 10",
                filter.args.toArray());
    }

    private QueryParts historyFilter(java.time.LocalDate from, java.time.LocalDate to, String type, String product, String brand) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> args = new java.util.ArrayList<>();
        if (from != null) {
            where.append(" AND COALESCE(m.fecha_venta, m.fecha) >= ?");
            args.add(java.sql.Timestamp.valueOf(from.atStartOfDay()));
        }
        if (to != null) {
            where.append(" AND COALESCE(m.fecha_venta, m.fecha) < ?");
            args.add(java.sql.Timestamp.valueOf(to.plusDays(1).atStartOfDay()));
        }
        if (type != null && !type.isBlank()) {
            where.append(" AND m.tipo = ?");
            args.add(type);
        }
        if (product != null && !product.isBlank()) {
            String pattern = "%" + product.trim().toLowerCase(java.util.Locale.ROOT) + "%";
            where.append(" AND (LOWER(p.nombre) LIKE ? OR LOWER(COALESCE(c.nombre, '')) LIKE ? OR LOWER(COALESCE(t.valor, '')) LIKE ? OR CAST(v.id_variante AS CHAR) LIKE ?)");
            args.add(pattern); args.add(pattern); args.add(pattern); args.add(pattern);
        }
        if (brand != null && !brand.isBlank()) {
            where.append(" AND LOWER(TRIM(COALESCE(ma.nombre, ''))) = LOWER(TRIM(?))");
            args.add(brand.trim());
        }
        return new QueryParts(where.toString(), args);
    }

    private record QueryParts(String where, List<Object> args) {}
}

