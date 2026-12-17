package com.clipbridge.agent;

import com.clipbridge.agent.config.AgentConfig;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Entrypoint for the standalone ClipBridge Desktop Java 21 SystemTray daemon.
 */
@Slf4j
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Main {

    public static void main(String[] args) {
        AgentConfig config = AgentConfig.fromArgs(args);
        AgentController controller = new AgentController(config);
        Runtime.getRuntime().addShutdownHook(new Thread(controller::shutdown, "clipbridge-agent-shutdown"));

        try {
            controller.start();
            controller.awaitShutdown();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            controller.shutdown();
        } catch (Exception ex) {
            log.error("ClipBridge Desktop Agent exited with error: {}", ex.getMessage(), ex);
            controller.shutdown();
            System.exit(1);
        }
    }
}
