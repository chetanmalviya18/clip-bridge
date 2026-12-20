package com.clipbridge.agent;

import com.clipbridge.agent.config.AgentConfig;
import com.clipbridge.agent.config.SingleInstanceLock;
import com.clipbridge.agent.desktop.TrayController;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.Optional;

/**
 * Entrypoint for the standalone ClipBridge Desktop Java 21 SystemTray daemon.
 */
@Slf4j
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class Main {

    public static void main(String[] args) {
        AgentConfig config = AgentConfig.fromArgs(args);

        Optional<SingleInstanceLock> lockOpt = SingleInstanceLock.tryAcquire(config.lockPath());
        if (lockOpt.isEmpty()) {
            log.info("ClipBridge Desktop Agent is already running; exiting duplicate instance");
            TrayController.showAlreadyRunningNotice(config.headless());
            return;
        }

        try (SingleInstanceLock ignoredLock = lockOpt.get()) {
            AgentController controller = new AgentController(config);
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                controller.shutdown();
                ignoredLock.close();
            }, "clipbridge-agent-shutdown"));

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
}
