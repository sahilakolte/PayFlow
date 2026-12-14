package com.payflow.payments.api;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.info.BuildProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class VersionController {

    @Value("${info.app.version:dev}")
    private String version;

    private final ObjectProvider<BuildProperties> build;

    public VersionController(ObjectProvider<BuildProperties> build) {
        this.build = build;
    }

    // dashboard shows this so we can see a new deploy after refresh
    @GetMapping("/version")
    public Map<String, String> version() {
        BuildProperties info = build.getIfAvailable();
        return Map.of("service", "payments-api", "version", version,
                "build_time", info == null || info.getTime() == null ? "" : info.getTime().toString());
    }
}
