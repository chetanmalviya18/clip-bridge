package com.clipbridge.sync;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entrypoint for ClipBridge device-sync-service (:8081).
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class DeviceSyncServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(DeviceSyncServiceApplication.class, args);
    }
}
