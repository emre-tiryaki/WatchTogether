package com.watchtogether.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Lets the pipeline check which commit is deployed. */
@RestController
public class VersionController {

    public record Version(String version, String commit) {
    }

    @GetMapping("/api/version")
    public Version version() {
        throw new UnsupportedOperationException("not implemented");
    }
}
