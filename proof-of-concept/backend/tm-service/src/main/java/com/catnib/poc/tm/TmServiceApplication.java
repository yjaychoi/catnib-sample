package com.catnib.poc.tm;

import com.catnib.poc.common.config.EarlyFlywayInitializer;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class TmServiceApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(TmServiceApplication.class);
        app.addInitializers(new EarlyFlywayInitializer());
        app.run(args);
    }
}
