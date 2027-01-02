package com.watchtogether.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Lets the pipeline check which commit is deployed. */
@RestController
public class VersionController {

    public record Version(String version, String commit) {
    }

    private final Version version;

    public VersionController(@Value("${app.version}") String version, @Value("${app.commit}") String commit) {
        this.version = new Version(version, commit);
    }

    @GetMapping("/api/version")
    public Version version() {
        return version;
    }
}
