package com.dotacioneszambrano.inventorio.voiceassistant.controller;

import com.dotacioneszambrano.inventorio.exception.ApiException;
import com.dotacioneszambrano.inventorio.security.AuthenticatedUser;
import com.dotacioneszambrano.inventorio.security.RoleIds;
import com.dotacioneszambrano.inventorio.voiceassistant.dto.VoiceAssistantContext;
import com.dotacioneszambrano.inventorio.voiceassistant.service.VoiceAssistantActionService;
import com.dotacioneszambrano.inventorio.voiceassistant.service.GeminiLiveSessionService;
import com.dotacioneszambrano.inventorio.voiceassistant.service.VoiceAssistantService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@RestController
public class VoiceAssistantController {

    private static final long MAX_AUDIO_BYTES = 20L * 1024 * 1024;
    private static final Set<String> READ_ONLY_TOOLS = Set.of(
            "search_products", "get_variant", "list_catalog", "recent_movements", "last_sale");
    private static final Set<String> INCOME_OPERATIONS = Set.of("CREATE_PRODUCT", "BULK_ADD");
    private static final Set<String> SALES_OPERATIONS = Set.of("SELL_STOCK");
    private static final Set<String> CHIEF_STOCK_OPERATIONS = Set.of(
            "CREATE_PRODUCT", "BULK_ADD", "RECEIVE_STOCK", "SELL_STOCK");
    private final VoiceAssistantService service;
    private final VoiceAssistantActionService actionService;
    private final GeminiLiveSessionService liveSessionService;
    private final ObjectMapper objectMapper;

    public VoiceAssistantController(VoiceAssistantService service,
                                    VoiceAssistantActionService actionService,
                                    GeminiLiveSessionService liveSessionService,
                                    ObjectMapper objectMapper) {
        this.service = service;
        this.actionService = actionService;
        this.liveSessionService = liveSessionService;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/api/voice-assistant/live-session")
    public Map<String, Object> liveSession(HttpSession session) {
        requireAuthenticated(session);
        return liveSessionService.createSession();
    }

    @PostMapping("/api/voice-assistant/tools")
    public Map<String, Object> executeTool(@RequestBody JsonNode body,
                                           HttpSession session,
                                           @AuthenticationPrincipal AuthenticatedUser user) {
        requireAuthenticated(session);
        if (body == null || !body.isObject() || !body.path("name").isTextual()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "La llamada de herramienta no es válida");
        }
        String functionName = body.path("name").asText();
        requireToolPermission(functionName, body.path("arguments"), user, session);
        VoiceAssistantActionService.TurnResult result =
                actionService.handleToolCall(functionName, body.path("arguments"), session,
                        isAdministrator(user));
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("ok", true);
        response.put("message", result.message());
        response.put("actionId", result.actionId());
        response.put("actionSummary", result.actionSummary());
        response.put("needsDuplicateDecision", result.needsDuplicateDecision());
        return response;
    }

    @PostMapping(value = "/api/voice-assistant/turn", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> turn(
            @RequestPart("audio") MultipartFile audio,
            @RequestPart("context") String contextJson,
            HttpSession session,
            @AuthenticationPrincipal AuthenticatedUser user) {
        requireAuthenticated(session);
        actionService.ensureNoPendingAction(session);
        if (audio.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Graba un mensaje antes de enviarlo");
        }
        if (audio.getSize() > MAX_AUDIO_BYTES) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "El audio no puede superar 20 MB");
        }
        String contentType = audio.getContentType();
        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).startsWith("audio/")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "El archivo enviado no es un audio válido");
        }

        try {
            VoiceAssistantContext context = objectMapper.readValue(contextJson, VoiceAssistantContext.class);
            if (context == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "El contexto del asistente no es válido");
            }
            String audioType = contentType.toLowerCase(Locale.ROOT).split(";", 2)[0].trim();
            JsonNode assistantResponse = service.processTurn(
                    audio.getBytes(), audioType, context.transcript(), context.draft(), context.catalogs());
            VoiceAssistantActionService.TurnResult action =
                    actionService.handleTurn(assistantResponse, session, allowedOperations(user));
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", true);
            result.put("transcript", assistantResponse.path("transcript").asText());
            result.put("message", action.message());
            result.put("draft", assistantResponse.path("draft"));
            result.put("readyToConfirm", action.actionId() != null);
            result.put("actionId", action.actionId());
            result.put("actionSummary", action.actionSummary());
            result.put("needsDuplicateDecision", action.needsDuplicateDecision());
            return result;
        } catch (IOException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "No se pudo leer el audio o su contexto");
        }
    }

    @PostMapping("/api/voice-assistant/confirm")
    public Map<String, Object> confirm(@RequestBody Map<String, String> body,
                                       HttpSession session,
                                       @AuthenticationPrincipal AuthenticatedUser user) {
        requireAuthenticated(session);
        requireRole(user, RoleIds.ADMIN, RoleIds.INGRESOS, RoleIds.VENTAS, RoleIds.JEFE_STOCK);
        actionService.ensureRoleCanConfirmPendingAction(
                session, isAdministrator(user), allowedOperations(user));
        String summary = actionService.confirm(body.get("actionId"), session, isAdministrator(user));
        return Map.of("ok", true, "message", "Cambio aplicado: " + summary);
    }

    @PostMapping("/api/voice-assistant/cancel")
    public Map<String, Object> cancel(@RequestBody Map<String, String> body, HttpSession session) {
        requireAuthenticated(session);
        actionService.cancel(body.get("actionId"), session);
        return Map.of("ok", true, "message", "Cambio cancelado.");
    }

    @GetMapping("/api/voice-assistant/pending")
    public Map<String, Object> pending(HttpSession session) {
        requireAuthenticated(session);
        return actionService.pendingAction(session);
    }

    private static void requireAuthenticated(HttpSession session) {
        if (session.getAttribute("idUsuario") == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Inicia sesión para usar el asistente de voz");
        }
    }

    private void requireToolPermission(String functionName, JsonNode arguments,
                                       AuthenticatedUser user, HttpSession session) {
        if (isAdministrator(user)) return;
        if (user.roleIds().contains(RoleIds.CONSULTA) && READ_ONLY_TOOLS.contains(functionName)) return;
        Set<String> operations = allowedOperations(user);
        if (READ_ONLY_TOOLS.contains(functionName)
                || "cancel_pending_action".equals(functionName)) return;
        if ("confirm_pending_action".equals(functionName)) {
            actionService.ensureRoleCanConfirmPendingAction(session, false, operations);
            return;
        }
        if ("bulk_add".equals(functionName)) {
            boolean validProductBatch = arguments != null && arguments.path("products").isArray()
                    && arguments.path("products").size() > 0
                    && Set.of("colors", "sizes", "brands", "styles").stream()
                    .noneMatch(key -> arguments.path(key).isArray()
                            && !arguments.path(key).isEmpty());
            if (validProductBatch && operations.contains("BULK_ADD")) return;
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "Tu rol solo puede usar el lote para registrar productos");
        }
        if ("resolve_bulk_duplicates".equals(functionName)) {
            if (operations.contains("BULK_ADD")) return;
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "Tu rol no puede resolver este lote");
        }
        String operation = switch (functionName) {
            case "create_product", "resolve_missing_product_attributes" -> "CREATE_PRODUCT";
            case "receive_stock" -> "RECEIVE_STOCK";
            case "sell_stock" -> "SELL_STOCK";
            default -> null;
        };
        if (operation != null && operations.contains(operation)) {
            return;
        }
        throw new ApiException(HttpStatus.FORBIDDEN,
                "Tu rol no tiene permiso para usar esta herramienta");
    }

    private static void requireRole(AuthenticatedUser user, int... allowedRoleIds) {
        for (int roleId : allowedRoleIds) {
            if (user.roleIds().contains(roleId)) return;
        }
        throw new ApiException(HttpStatus.FORBIDDEN, "Tu rol no puede confirmar cambios de inventario");
    }

    private static boolean isAdministrator(AuthenticatedUser user) {
        return user.roleIds().contains(RoleIds.ADMIN);
    }

    private static Set<String> allowedOperations(AuthenticatedUser user) {
        if (isAdministrator(user)) return null;
        java.util.HashSet<String> allowed = new java.util.HashSet<>();
        if (user.roleIds().contains(RoleIds.INGRESOS)) allowed.addAll(INCOME_OPERATIONS);
        if (user.roleIds().contains(RoleIds.VENTAS)) allowed.addAll(SALES_OPERATIONS);
        if (user.roleIds().contains(RoleIds.JEFE_STOCK)) allowed.addAll(CHIEF_STOCK_OPERATIONS);
        return Set.copyOf(allowed);
    }
}
