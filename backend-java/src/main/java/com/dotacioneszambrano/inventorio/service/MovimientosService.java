package com.dotacioneszambrano.inventorio.service;

import com.dotacioneszambrano.inventorio.repository.MovimientoInventarioRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class MovimientosService {
    private static final int MAX_PAGE_SIZE = 100;
    private final MovimientoInventarioRepository repository;

    public MovimientosService(MovimientoInventarioRepository repository) {
        this.repository = repository;
    }

    public Map<String, Object> getDashboard(LocalDate from, LocalDate to, String type,
                                             String product, String brand, int page, int pageSize) {
        LocalDate today = LocalDate.now();
        LocalDate effectiveFrom = from == null ? today.withDayOfMonth(1).minusMonths(5) : from;
        LocalDate effectiveTo = to == null ? today : to;
        if (effectiveFrom.isAfter(effectiveTo)) {
            throw new IllegalArgumentException("La fecha inicial debe ser anterior o igual a la fecha final");
        }
        if (effectiveFrom.plusYears(2).isBefore(effectiveTo)) {
            throw new IllegalArgumentException("El rango no puede superar dos años");
        }

        String normalizedType = normalizeType(type);
        int safeSize = Math.max(5, Math.min(pageSize, MAX_PAGE_SIZE));
        long total = repository.countHistory(effectiveFrom, effectiveTo, normalizedType, product, brand);
        int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / safeSize);
        int safePage = totalPages == 0 ? 0 : Math.min(Math.max(page, 0), totalPages - 1);
        var rows = repository.findHistory(effectiveFrom, effectiveTo, normalizedType, product, brand,
                safeSize, safePage * safeSize);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("desde", effectiveFrom.toString());
        result.put("hasta", effectiveTo.toString());
        result.put("tipo", normalizedType == null ? "TODOS" : normalizedType);
        result.put("producto", product == null ? "" : product.trim());
        result.put("marca", brand == null ? "" : brand.trim());
        result.put("resumen", repository.summarizeHistory(effectiveFrom, effectiveTo, product, brand));
        result.put("porMes", repository.monthlyHistory(effectiveFrom, effectiveTo, product, brand));
        result.put("porProducto", repository.productHistory(effectiveFrom, effectiveTo, product, brand));
        result.put("movimientos", rows);
        result.put("pagina", safePage);
        result.put("tamanio", safeSize);
        result.put("total", total);
        result.put("totalPaginas", totalPages);
        return result;
    }

    private String normalizeType(String type) {
        if (type == null || type.isBlank() || "TODOS".equalsIgnoreCase(type)) return null;
        return switch (type.trim().toUpperCase()) {
            case "SALIDA", "VENTAS" -> "SALIDA";
            case "ENTRADA", "COMPRAS" -> "ENTRADA";
            default -> throw new IllegalArgumentException("Tipo inválido. Usa TODOS, VENTAS o COMPRAS");
        };
    }
}
