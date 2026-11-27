package com.dotacioneszambrano.inventorio.controller;

import com.dotacioneszambrano.inventorio.service.MovimientosService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Map;

@RestController
public class MovimientosController {
    private final MovimientosService service;

    public MovimientosController(MovimientosService service) {
        this.service = service;
    }

    @GetMapping("/MovimientosInventario")
    public Map<String, Object> movimientos(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            @RequestParam(defaultValue = "TODOS") String tipo,
            @RequestParam(required = false) String producto,
            @RequestParam(required = false) String marca,
            @RequestParam(defaultValue = "0") int pagina,
            @RequestParam(defaultValue = "20") int tamanio) {
        return service.getDashboard(desde, hasta, tipo, producto, marca, pagina, tamanio);
    }
}
