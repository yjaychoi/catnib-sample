package com.catnib.poc.editor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class EditorPingController {

    @GetMapping("/api/v1/editor/ping")
    String ping() {
        return "editor-service-ok";
    }
}
