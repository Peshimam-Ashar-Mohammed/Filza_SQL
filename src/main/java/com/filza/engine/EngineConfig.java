package com.filza.engine;

import com.filza.storage.StorageLimits;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Configuration options for starting a {@link DatabaseEngine} instance.
 */
public record EngineConfig(Path dataDirectory, StorageLimits limits, boolean quiet) {

    public EngineConfig {
        Objects.requireNonNull(dataDirectory, "dataDirectory must not be null");
        Objects.requireNonNull(limits, "limits must not be null");
    }

    public EngineConfig(Path dataDirectory) {
        this(dataDirectory, StorageLimits.defaults(), false);
    }

    public static EngineConfig defaultConfig() {
        return new EngineConfig(Path.of("data"), StorageLimits.defaults(), false);
    }

    public static EngineConfig embedded(Path dataDirectory) {
        return new EngineConfig(dataDirectory, StorageLimits.defaults(), true);
    }
}
