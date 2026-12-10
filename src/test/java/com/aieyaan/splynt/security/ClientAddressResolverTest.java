package com.aieyaan.splynt.security;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientAddressResolverTest {
    @Test void usesTheRightmostForwardedAddressAndIgnoresCallerSuppliedPrefix() {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.2");
        request.addHeader("X-Forwarded-For", "203.0.113.200, 198.51.100.4");

        assertEquals("198.51.100.4", new ClientAddressResolver(1).clientAddress(request));
    }

    @Test void configurableHopsSelectFromRightAndFallBackWhenInsufficient() {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.2");
        request.addHeader("X-Forwarded-For", "203.0.113.200, 198.51.100.4, 192.0.2.9");

        assertEquals("10.0.0.2", new ClientAddressResolver(0).clientAddress(request));
        assertEquals("192.0.2.9", new ClientAddressResolver(1).clientAddress(request));
        assertEquals("198.51.100.4", new ClientAddressResolver(2).clientAddress(request));
        assertEquals("10.0.0.2", new ClientAddressResolver(4).clientAddress(request));
    }

    @Test void missingForwardedHeaderUsesSocketAddress() {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("203.0.113.10");
        assertEquals("203.0.113.10", new ClientAddressResolver(1).clientAddress(request));
    }

    @Test void canonicalizesIpv4AndFallsBackToSocketAddressWhenForwardedValueIsInvalid() {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.2");
        request.addHeader("X-Forwarded-For", "203.0.113.7, not-an-ip");
        assertEquals("10.0.0.2", new ClientAddressResolver(1).clientAddress(request));

        request.removeHeader("X-Forwarded-For");
        request.addHeader("X-Forwarded-For", "001.002.003.004");
        assertEquals("1.2.3.4", new ClientAddressResolver(1).clientAddress(request));
    }

    @Test void acceptsIpv6WithoutResolvingHostnames() {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.2");
        request.addHeader("X-Forwarded-For", "203.0.113.5, 2001:db8::1");

        assertEquals("2001:db8:0:0:0:0:0:1", new ClientAddressResolver(1).clientAddress(request));
    }

    @Test void rateLimitsIpv6By64BitPrefixAndKeepsIpv4Exact() {
        assertEquals(ClientAddressResolver.rateLimitAddress("2001:db8:abcd:1::1"),
                ClientAddressResolver.rateLimitAddress("2001:db8:abcd:1:ffff::99"));
        org.junit.jupiter.api.Assertions.assertNotEquals(ClientAddressResolver.rateLimitAddress("2001:db8:abcd:1::1"),
                ClientAddressResolver.rateLimitAddress("2001:db8:abcd:2::1"));
        assertEquals("192.0.2.1", ClientAddressResolver.rateLimitAddress("192.0.2.1"));
        org.junit.jupiter.api.Assertions.assertNotEquals(ClientAddressResolver.rateLimitAddress("192.0.2.1"),
                ClientAddressResolver.rateLimitAddress("192.0.2.2"));
    }

    @Test void invalidHopCountIsRejectedAtStartup() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> new ClientAddressResolver(-1));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> new ClientAddressResolver(11));
    }
}
