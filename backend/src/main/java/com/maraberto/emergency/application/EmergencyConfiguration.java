package com.maraberto.emergency.application;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({SosRateLimitProperties.class, SyntheticProbeProperties.class})
public class EmergencyConfiguration {
}
