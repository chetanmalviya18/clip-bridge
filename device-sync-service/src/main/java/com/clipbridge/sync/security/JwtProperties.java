package com.clipbridge.sync.security;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for ClipBridge JWT issuance and verification.
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "clipbridge.jwt")
public class JwtProperties {

    private String secret;
    private long userTokenExpirationMs = 7L * 24 * 60 * 60 * 1000;
    private long deviceTokenExpirationMs = 30L * 24 * 60 * 60 * 1000;
}
