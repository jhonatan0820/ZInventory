package com.dotacioneszambrano.inventorio.controller;

import com.dotacioneszambrano.inventorio.service.ParametrizacionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
public class ParametrizacionController {

    private final ParametrizacionService service;

    public ParametrizacionController(ParametrizacionService service) {
        this.service = service;
    }

    @GetMapping("/GetParametrizaciones")
    public List<Map<String, Object>> getCatalogs() {
        return service.getCatalogs();
    }

    @GetMapping("/GetDependenciasParametrizacion")
    public List<Map<String, Object>> getDependencies(@RequestParam String tipo) {
        return service.getDependencies(tipo);
    }

    @GetMapping("/GetOpcionesParametrizacion")
    public List<Map<String, Object>> getItems(@RequestParam String tabla,
                                               @RequestParam(required = false) Long idCategoria,
                                               @RequestParam(required = false) Long idGenero) {
        return service.getItems(tabla, idCategoria, idGenero);
    }

    @PostMapping("/AddOpcionParametrizacion")
    public Map<String, Object> add(@RequestBody Map<String, Object> body) {
        return service.add(String.valueOf(body.get("tabla")), body);
    }

    @PostMapping("/UpdateOpcionParametrizacion")
    public Map<String, Object> update(@RequestBody Map<String, Object> body) {
        service.update(String.valueOf(body.get("tabla")), Long.valueOf(String.valueOf(body.get("id"))), body);
        return Map.of("ok", true);
    }

    @PostMapping("/UpdateEstadoParametrizacion")
    public Map<String, Object> setActive(@RequestBody Map<String, Object> body) {
        service.setActive(String.valueOf(body.get("tabla")),
                Long.valueOf(String.valueOf(body.get("id"))), Boolean.parseBoolean(String.valueOf(body.get("activo"))));
        return Map.of("ok", true);
    }

    @PostMapping("/DeleteOpcionParametrizacion")
    public Map<String, Object> delete(@RequestBody Map<String, Object> body) {
        service.delete(String.valueOf(body.get("tabla")), Long.valueOf(String.valueOf(body.get("id"))));
        return Map.of("ok", true);
    }
}
