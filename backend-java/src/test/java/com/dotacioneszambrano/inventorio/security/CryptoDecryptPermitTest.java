package com.dotacioneszambrano.inventorio.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;

class CryptoDecryptPermitTest {
    @Test
    void permitIsBoundToSessionAndCanOnlyBeConsumedOnce() {
        CryptoDecryptPermit permits = new CryptoDecryptPermit();
        MockHttpSession owner = new MockHttpSession();
        MockHttpSession other = new MockHttpSession();

        permits.register(owner, "global-ciphertext");

        assertThat(permits.consume(other, "global-ciphertext")).isFalse();
        assertThat(permits.consume(owner, "different-ciphertext")).isFalse();
        assertThat(permits.consume(owner, "global-ciphertext")).isTrue();
        assertThat(permits.consume(owner, "global-ciphertext")).isFalse();
    }
}
