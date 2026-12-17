package com.clipbridge.agent;

import com.clipbridge.agent.config.AgentConfig;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.awt.GraphicsEnvironment;
import java.awt.SystemTray;

/**
 * Entrypoint for the standalone ClipBridge Desktop Java 21 SystemTray daemon.
 */
@Slf4j
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Main {

    public static void main(String[] args) {
        AgentConfig config = AgentConfig.defaults();
        boolean traySupported = !GraphicsEnvironment.isHeadless() && SystemTray.isSupported();
        log.info("ClipBridge Desktop Agent initialized (serverUrl={}, pollMs={}, traySupported={})",
                config.serverUrl(), config.pollIntervalMs(), traySupported);
    }
}
