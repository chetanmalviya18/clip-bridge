package com.clipbridge.sync;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entrypoint for ClipBridge device-sync-service (:8081).
 */
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@ConfigurationPropertiesScan
public class DeviceSyncServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(DeviceSyncServiceApplication.class, args);
    }
}
