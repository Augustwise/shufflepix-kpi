package com.shufflepix.common.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record ProjectDto(
        UUID id,
        String name,
        int width,
        int height,
        String backgroundColor,
        long version,
        Instant createdAt,
        Instant updatedAt,
        Map<Integer, UUID> layerIdsByPosition) {
    public ProjectDto {
        layerIdsByPosition = layerIdsByPosition == null ? Map.of() : Map.copyOf(layerIdsByPosition);
    }

    public ProjectDto(UUID id, String name, int width, int height, String backgroundColor,
                      long version, Instant createdAt, Instant updatedAt) {
        this(id, name, width, height, backgroundColor, version, createdAt, updatedAt, Map.of());
    }
}
