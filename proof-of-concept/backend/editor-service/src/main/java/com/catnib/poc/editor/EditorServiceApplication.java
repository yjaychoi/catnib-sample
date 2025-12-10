package com.catnib.poc.editor;

import com.catnib.poc.common.config.EarlyFlywayInitializer;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class EditorServiceApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(EditorServiceApplication.class);
        app.addInitializers(new EarlyFlywayInitializer());
        app.run(args);
    }
}
