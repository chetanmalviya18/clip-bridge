package com.clipbridge.sync.ws;

import com.clipbridge.sync.security.ClipBridgePrincipal;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.security.Principal;

/**
 * STOMP session Principal keyed by deviceUuid so /user/queue/* routes per device.
 */
@Getter
@RequiredArgsConstructor
public class StompDevicePrincipal implements Principal {

    private final ClipBridgePrincipal principal;

    @Override
    public String getName() {
        return principal.deviceUuid();
    }

    public Long userId() {
        return principal.userId();
    }

    public String deviceUuid() {
        return principal.deviceUuid();
    }
}
