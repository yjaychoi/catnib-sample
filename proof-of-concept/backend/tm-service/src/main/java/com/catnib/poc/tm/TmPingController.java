package com.catnib.poc.tm;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TmPingController {

    @GetMapping("/api/v1/tm/ping")
    String ping() {
        return "tm-service-ok";
    }
}
