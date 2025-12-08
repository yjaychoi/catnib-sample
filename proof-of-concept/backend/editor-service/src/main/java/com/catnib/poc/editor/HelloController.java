package com.catnib.poc.editor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class HelloController {

    @GetMapping("/api/ping")
    String ping() {
        return "editor-service-ok";
    }
}
