package com.community.portal.web;

import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DisplayConfig {
  @Bean
  ZoneId portalZone(@Value("${app.zone}") String zone) {
    return ZoneId.of(zone);
  }
}
