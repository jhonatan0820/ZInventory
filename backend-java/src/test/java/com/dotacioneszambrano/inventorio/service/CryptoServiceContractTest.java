package com.dotacioneszambrano.inventorio.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class CryptoServiceContractTest {
    private static final String URL = "https://encryptservice.dotacioneszambrano.com";
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void backendEnvelopeMatchesPostmanServiceContract() {
        RestClient.Builder builder = RestClient.builder().baseUrl(URL);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(URL + "/api/crypto/encrypt"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("{\"data\":{\"message\":\"prueba\"}}"))
                .andRespond(withSuccess("{\"data\":\"service-envelope-v3\"}", MediaType.APPLICATION_JSON));
        CryptoService service = new CryptoService(builder.build());

        assertThat(service.encryptForService(mapper.createObjectNode().put("message", "prueba")))
                .isEqualTo("service-envelope-v3");
        server.verify();
    }

    @Test
    void decryptSendsWholeCompactEnvelopeAsDataString() {
        RestClient.Builder builder = RestClient.builder().baseUrl(URL);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(URL + "/api/crypto/decrypt"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("{\"data\":\"base64-envelope\"}"))
                .andRespond(withSuccess("{\"data\":{\"message\":\"prueba\"}}", MediaType.APPLICATION_JSON));
        CryptoService service = new CryptoService(builder.build());

        assertThat(service.decrypt("base64-envelope").path("message").asText()).isEqualTo("prueba");
        server.verify();
    }
}
