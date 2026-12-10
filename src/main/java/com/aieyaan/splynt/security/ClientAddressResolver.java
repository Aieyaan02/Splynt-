package com.aieyaan.splynt.security;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Resolves the address used for abuse limits behind Render's documented proxy chain.
 * Render appends the visitor IP to the right side of X-Forwarded-For, so only the
 * rightmost valid address is trusted. Earlier entries are caller-controlled.
 */
@Component
public final class ClientAddressResolver {
    private final int trustedProxyHops;

    public ClientAddressResolver(@Value("${splynt.security.trusted-proxy-hops:1}") int trustedProxyHops) {
        if (trustedProxyHops < 0 || trustedProxyHops > 10) {
            throw new IllegalArgumentException("trusted proxy hops must be between 0 and 10");
        }
        this.trustedProxyHops = trustedProxyHops;
    }

    public String clientAddress(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (trustedProxyHops > 0 && forwarded != null) {
            String[] chain = forwarded.split(",", -1);
            int index = chain.length - trustedProxyHops;
            if (index >= 0) {
                String address = normalize(chain[index].trim());
                if (address != null) return address;
            }
        }
        String socketAddress = normalize(request.getRemoteAddr());
        return socketAddress == null ? "unknown" : socketAddress;
    }

    /** IPv6 addresses share a rate-limit bucket per /64; IPv4 remains exact. */
    public static String rateLimitAddress(String value) {
        String address = normalize(value);
        if (address == null) return "unknown";
        try {
            byte[] bytes = InetAddress.getByName(address).getAddress();
            if (bytes.length != 16) return address;
            for (int i = 8; i < bytes.length; i++) bytes[i] = 0;
            return InetAddress.getByAddress(bytes).getHostAddress() + "/64";
        } catch (Exception invalid) {
            return "unknown";
        }
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) return null;
        if (value.matches("[0-9.]+")) {
            String[] octets = value.split("\\.", -1);
            if (octets.length != 4) return null;
            StringBuilder normalized = new StringBuilder();
            for (String octet : octets) {
                if (octet.isEmpty() || octet.length() > 3) return null;
                int number;
                try { number = Integer.parseInt(octet); }
                catch (NumberFormatException invalid) { return null; }
                if (number > 255) return null;
                if (!normalized.isEmpty()) normalized.append('.');
                normalized.append(number);
            }
            return normalized.toString();
        }
        if (!value.contains(":") || !value.matches("[0-9A-Fa-f:.]+")) return null;
        try {
            return InetAddress.getByName(value).getHostAddress();
        } catch (Exception invalid) {
            return null;
        }
    }
}
