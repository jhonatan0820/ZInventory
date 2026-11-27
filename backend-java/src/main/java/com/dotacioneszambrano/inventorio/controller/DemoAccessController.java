package com.dotacioneszambrano.inventorio.controller;

import com.dotacioneszambrano.inventorio.service.DemoAccessService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class DemoAccessController {

    private final DemoAccessService demoAccessService;

    public DemoAccessController(DemoAccessService demoAccessService) {
        this.demoAccessService = demoAccessService;
    }

    @GetMapping("/DemoAccessStatus")
    public Map<String, Boolean> status() {
        return Map.of("enabled", demoAccessService.isEnabled());
    }

    @PostMapping("/DemoAccess")
    public Map<String, Object> create(@RequestBody DemoAccessService.DemoAccessRequest request,
                                      HttpServletRequest httpRequest) {
        return demoAccessService.create(request, httpRequest.getRemoteAddr());
    }
}
