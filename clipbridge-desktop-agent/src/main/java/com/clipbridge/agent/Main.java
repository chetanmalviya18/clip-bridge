package com.clipbridge.agent;

import com.clipbridge.agent.config.AgentConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.GraphicsEnvironment;
import java.awt.SystemTray;

/**
 * Entrypoint for the standalone ClipBridge Desktop Java 21 SystemTray daemon.
 */
public final class Main {

    private static final Logger log = LoggerFactory.getLogger(Main.class);

    private Main() {
    }

    public static void main(String[] args) {
        AgentConfig config = AgentConfig.defaults();
        boolean traySupported = !GraphicsEnvironment.isHeadless() && SystemTray.isSupported();
        log.info("ClipBridge Desktop Agent initialized (serverUrl={}, pollMs={}, traySupported={})",
                config.serverUrl(), config.pollIntervalMs(), traySupported);
    }
}
