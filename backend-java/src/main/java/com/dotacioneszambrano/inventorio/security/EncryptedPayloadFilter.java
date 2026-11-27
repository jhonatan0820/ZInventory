package com.dotacioneszambrano.inventorio.security;

import com.dotacioneszambrano.inventorio.service.CryptoService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.filter.OncePerRequestFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class EncryptedPayloadFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(EncryptedPayloadFilter.class);
    private static final String REQUEST_HEADER = "X-Encrypted-Payload";
    private static final String QUERY_HEADER = "X-Encrypted-Query";
    private static final String AUTH_HEADER = "X-Encrypted-Authorization";
    private final CryptoService crypto;
    private final ObjectMapper mapper;
    private final CryptoDecryptPermit decryptPermits;

    public EncryptedPayloadFilter(CryptoService crypto, ObjectMapper mapper, CryptoDecryptPermit decryptPermits) {
        this.crypto = crypto;
        this.mapper = mapper;
        this.decryptPermits = decryptPermits;
    }

    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.equals("/crypto/config") || path.equals("/crypto/decrypt") || path.equals("/DemoAccessStatus") || path.equals("/")
                || path.equals("/health") || path.equals("/ping") || path.equals("/activador")
                || path.matches(".+\\.(html|css|js|svg|ico|png|jpg|jpeg|woff2?)$");
    }

    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpServletRequest wrappedRequest;
        try {
            wrappedRequest = decryptRequest(request);
        } catch (RestClientException ex) {
            sendCryptoServiceError(response, "descifrar la solicitud", ex);
            return;
        }
        BufferingResponse wrappedResponse = new BufferingResponse(response);
        chain.doFilter(wrappedRequest, wrappedResponse);
        byte[] plain = wrappedResponse.bytes();
        if (plain.length == 0 || response.getStatus() == HttpServletResponse.SC_NO_CONTENT) {
            response.setContentLength(plain.length);
            response.getOutputStream().write(plain);
            return;
        }

        String originalType = response.getContentType();
        JsonNode content = isJson(originalType)
                ? mapper.readTree(plain)
                : mapper.createObjectNode().put("binaryBase64", Base64.getEncoder().encodeToString(plain));
        ObjectNode payload = mapper.createObjectNode();
        payload.set("payload", content);
        payload.put("contentType", originalType == null ? "application/octet-stream" : originalType);
        String disposition = wrappedResponse.getHeader("Content-Disposition");
        if (disposition != null) payload.put("contentDisposition", disposition);
        String renewedToken = wrappedResponse.getHeader("X-Access-Token");
        if (renewedToken != null && !renewedToken.isBlank()) payload.put("accessToken", renewedToken);

        String encrypted;
        try {
            encrypted = crypto.encryptForService(payload);
        } catch (RestClientException ex) {
            sendCryptoServiceError(response, "cifrar la respuesta", ex);
            return;
        }
        ObjectNode body = mapper.createObjectNode();
        body.put("data", encrypted);
        byte[] output = mapper.writeValueAsBytes(body);
        decryptPermits.register(request.getSession(true), encrypted);
        response.resetBuffer();
        if (renewedToken != null) response.setHeader("X-Access-Token", "");
        if (disposition != null) response.setHeader("Content-Disposition", "");
        response.setHeader("X-Encrypted-Response", "AES-256-GCM-GLOBAL");
        response.setContentType("application/json;charset=UTF-8");
        response.setContentLength(output.length);
        response.getOutputStream().write(output);
    }

    private void sendCryptoServiceError(HttpServletResponse response, String operation, RestClientException ex)
            throws IOException {
        String cause = ex instanceof RestClientResponseException responseException
                ? "HTTP " + responseException.getStatusCode().value()
                : ex.getClass().getSimpleName();
        log.error("EncryptService no pudo {}: {}", operation, cause);
        response.resetBuffer();
        response.setStatus(HttpServletResponse.SC_BAD_GATEWAY);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"ok\":false,\"error\":\"No fue posible comunicarse con EncryptService\"}");
    }

    private HttpServletRequest decryptRequest(HttpServletRequest request) throws IOException {
        byte[] body = request.getInputStream().readAllBytes();
        Map<String, String[]> parameters = null;
        String authorization = null;
        String encryptedAuthorization = request.getHeader(AUTH_HEADER);
        if (request.getHeader("Authorization") != null && encryptedAuthorization == null)
            throw new IOException("Authorization debe enviarse cifrado");
        if (encryptedAuthorization != null && !encryptedAuthorization.isBlank()) {
            JsonNode authEnvelope = readHeaderEnvelope(encryptedAuthorization);
            authorization = crypto.decrypt(authEnvelope).path("authorization").asText(null);
        }
        String encryptedQuery = request.getHeader(QUERY_HEADER);
        if (request.getQueryString() != null && !request.getQueryString().isBlank() && encryptedQuery == null)
            throw new IOException("Los parámetros de consulta deben enviarse cifrados");
        if (encryptedQuery != null && !encryptedQuery.isBlank())
            parameters = queryParameters(crypto.decrypt(readHeaderEnvelope(encryptedQuery)));

        if (body.length == 0) return new RequestWrapper(request, body, parameters, authorization);
        if (request.getHeader(REQUEST_HEADER) == null) throw new IOException("El body debe enviarse cifrado");
        JsonNode outer = mapper.readTree(body);
        JsonNode encryptedBody = outer == null ? null : outer.get("data");
        if (encryptedBody == null || !encryptedBody.isTextual()) throw new IOException("Sobre cifrado inválido");
        byte[] clear = mapper.writeValueAsBytes(crypto.decrypt(encryptedBody));
        return new RequestWrapper(request, clear, parameters, authorization);
    }

    private JsonNode readHeaderEnvelope(String value) throws IOException {
        try { return mapper.getNodeFactory().textNode(value); }
        catch (IllegalArgumentException ex) { throw new IOException("Sobre cifrado de encabezado inválido", ex); }
    }

    private Map<String, String[]> queryParameters(JsonNode data) {
        Map<String, String[]> values = new LinkedHashMap<>();
        data.fields().forEachRemaining(entry -> {
            JsonNode value = entry.getValue();
            if (value.isArray()) {
                String[] items = new String[value.size()];
                for (int i = 0; i < items.length; i++) items[i] = itemsValue(value.get(i));
                values.put(entry.getKey(), items);
            } else values.put(entry.getKey(), new String[]{itemsValue(value)});
        });
        return values;
    }
    private String itemsValue(JsonNode value) { return value.isTextual() ? value.asText() : value.toString(); }
    private boolean isJson(String contentType) {
        return contentType != null && (contentType.contains("application/json") || contentType.contains("+json"));
    }

    private static final class RequestWrapper extends HttpServletRequestWrapper {
        private final byte[] body;
        private final Map<String, String[]> parameters;
        private final String authorization;
        RequestWrapper(HttpServletRequest request, byte[] body, Map<String, String[]> parameters, String authorization) {
            super(request); this.body = body; this.parameters = parameters; this.authorization = authorization;
        }
        @Override public String getHeader(String name) {
            if ("Authorization".equalsIgnoreCase(name) && authorization != null) return authorization;
            return super.getHeader(name);
        }
        @Override public Enumeration<String> getHeaders(String name) {
            if ("Authorization".equalsIgnoreCase(name) && authorization != null)
                return Collections.enumeration(java.util.List.of(authorization));
            return super.getHeaders(name);
        }
        @Override public Enumeration<String> getHeaderNames() {
            var names = Collections.list(super.getHeaderNames());
            if (authorization != null && names.stream().noneMatch("Authorization"::equalsIgnoreCase)) names.add("Authorization");
            return Collections.enumeration(names);
        }
        @Override public ServletInputStream getInputStream() {
            ByteArrayInputStream input = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override public int read() { return input.read(); }
                @Override public boolean isFinished() { return input.available() == 0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener listener) { }
            };
        }
        @Override public int getContentLength() { return body.length; }
        @Override public long getContentLengthLong() { return body.length; }
        @Override public String getContentType() { return "application/json"; }
        @Override public String getParameter(String name) {
            String[] result = getParameterMap().get(name);
            return result == null || result.length == 0 ? null : result[0];
        }
        @Override public String[] getParameterValues(String name) { return getParameterMap().get(name); }
        @Override public Map<String, String[]> getParameterMap() { return parameters == null ? super.getParameterMap() : parameters; }
        @Override public Enumeration<String> getParameterNames() {
            return parameters == null ? super.getParameterNames() : Collections.enumeration(parameters.keySet());
        }
    }

    private static final class BufferingResponse extends HttpServletResponseWrapper {
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private ServletOutputStream stream;
        private PrintWriter writer;
        BufferingResponse(HttpServletResponse response) { super(response); }
        @Override public ServletOutputStream getOutputStream() {
            if (writer != null) throw new IllegalStateException("Writer already obtained");
            if (stream == null) stream = new ServletOutputStream() {
                @Override public void write(int value) { buffer.write(value); }
                @Override public boolean isReady() { return true; }
                @Override public void setWriteListener(jakarta.servlet.WriteListener listener) { }
            };
            return stream;
        }
        @Override public PrintWriter getWriter() {
            if (stream != null) throw new IllegalStateException("OutputStream already obtained");
            if (writer == null) writer = new PrintWriter(new OutputStreamWriter(buffer, StandardCharsets.UTF_8), true);
            return writer;
        }
        byte[] bytes() { if (writer != null) writer.flush(); return buffer.toByteArray(); }
        @Override public void flushBuffer() { if (writer != null) writer.flush(); }
        @Override public void resetBuffer() { buffer.reset(); }
    }
}


