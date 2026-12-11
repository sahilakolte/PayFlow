package com.payflow.payments.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class VersionController {

    @Value("${info.app.version:dev}")
    private String version;

    // dashboard shows this so we can see a new deploy after refresh
    @GetMapping("/version")
    public Map<String, String> version() {
        return Map.of("service", "payments-api", "version", version);
    }
}
