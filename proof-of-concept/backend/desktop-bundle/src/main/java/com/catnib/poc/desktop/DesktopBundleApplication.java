package com.catnib.poc.desktop;

import com.catnib.poc.desktop.config.DesktopFlywayInitializer;
import com.catnib.poc.editor.EditorServiceApplication;
import com.catnib.poc.tm.TmServiceApplication;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

@SpringBootApplication
@ComponentScan(
        basePackages = {
            "com.catnib.poc.desktop",
            "com.catnib.poc.common",
            "com.catnib.poc.editor",
            "com.catnib.poc.tm"
        },
        excludeFilters =
                @ComponentScan.Filter(
                        type = FilterType.ASSIGNABLE_TYPE,
                        classes = {EditorServiceApplication.class, TmServiceApplication.class}))
public class DesktopBundleApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(DesktopBundleApplication.class);
        app.addInitializers(new DesktopFlywayInitializer());
        app.run(args);
    }
}
