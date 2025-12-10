package com.catnib.poc.desktop;

import com.catnib.poc.common.config.EarlyFlywayInitializer;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class DesktopBundleApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(DesktopBundleApplication.class);
        app.addInitializers(new EarlyFlywayInitializer());
        app.run(args);
    }
}
