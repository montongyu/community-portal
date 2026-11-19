package com.community.portal;

import com.community.portal.identity.CommunityBootstrap;
import java.nio.file.Path;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class CommunityPortalApplication {
  public static void main(String[] args) {
    if (args.length > 0 && args[0].equals("--bootstrap-community")) {
      if (args.length != 2) {
        throw new IllegalArgumentException("Expected --bootstrap-community <properties-file>");
      }
      CommunityBootstrap.run(Path.of(args[1]));
      return;
    }
    SpringApplication.run(CommunityPortalApplication.class, args);
  }
}
