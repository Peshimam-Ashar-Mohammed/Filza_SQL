package com.filza.engine;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Configuration options for starting a {@link DatabaseEngine} instance.
 */
public record EngineConfig(Path dataDirectory) {

    public EngineConfig {
        Objects.requireNonNull(dataDirectory, "dataDirectory must not be null");
    }

    public static EngineConfig defaultConfig() {
        return new EngineConfig(Path.of("data"));
    }
}
