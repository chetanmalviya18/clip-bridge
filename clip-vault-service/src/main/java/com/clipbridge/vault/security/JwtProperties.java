package com.clipbridge.vault.security;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * JWT verification properties shared with device-sync-service.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "clipbridge.jwt")
public class JwtProperties {

    private String secret;
}
