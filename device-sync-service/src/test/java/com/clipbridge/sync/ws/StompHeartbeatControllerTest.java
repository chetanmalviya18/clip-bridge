package com.clipbridge.sync.ws;

import com.clipbridge.sync.security.ClipBridgePrincipal;
import com.clipbridge.sync.security.DeviceRevocationStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class StompHeartbeatControllerTest {

    @Mock
    private DeviceRevocationStore revocationStore;

    @Test
    void heartbeatRefreshesRedisOnlinePresenceTtl() {
        StompHeartbeatController controller = new StompHeartbeatController(revocationStore);
        StompDevicePrincipal principal = new StompDevicePrincipal(
                new ClipBridgePrincipal(1L, "a@b.com", "dev-1", "DESKTOP_AGENT", "DEVICE")
        );

        controller.heartbeat(principal);

        verify(revocationStore).markOnline("dev-1", Duration.ofSeconds(30));
    }
}
