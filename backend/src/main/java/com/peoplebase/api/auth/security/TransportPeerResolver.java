package com.peoplebase.api.auth.security;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.util.HexFormat;

/** Valid only with the direct-peer container configuration enforced at startup. */
public final class TransportPeerResolver {
    public String resolve(HttpServletRequest request) { return canonical(request.getRemoteAddr()); }

    public String canonical(String address) {
        try {
            if (address == null || address.length() > 64) throw AuthenticationThrottleException.unavailable();
            if (!address.contains(":")) {
                String[] parts = address.split("\\.", -1);
                if (parts.length != 4) throw AuthenticationThrottleException.unavailable();
                byte[] bytes = new byte[4];
                for (int i = 0; i < 4; i++) {
                    if (!parts[i].matches("[0-9]{1,3}")) throw AuthenticationThrottleException.unavailable();
                    int value = Integer.parseInt(parts[i]); if (value > 255) throw AuthenticationThrottleException.unavailable();
                    bytes[i] = (byte) value;
                }
                return HexFormat.of().formatHex(bytes);
            }
            // Numeric-only input: never perform a hostname/DNS lookup from request data.
            if (!address.matches("[0-9a-fA-F:.]+(%[0-9]+)?")) throw AuthenticationThrottleException.unavailable();
            return HexFormat.of().formatHex(InetAddress.getByName(address).getAddress());
        } catch (Exception failure) { throw AuthenticationThrottleException.unavailable(); }
    }
}
