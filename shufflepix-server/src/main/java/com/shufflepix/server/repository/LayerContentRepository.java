package com.shufflepix.server.repository;

import com.shufflepix.server.domain.LayerContentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface LayerContentRepository extends JpaRepository<LayerContentEntity, UUID> {
    @Modifying
    @Query(value = """
            INSERT INTO layer_content_history (project_id, layer_id, from_version, until_version, image_png)
            SELECT :projectId, layer_id, from_version, :newVersion, image_png
            FROM layer_contents WHERE layer_id IN (:layerIds)
            """, nativeQuery = true)
    void archive(UUID projectId, Collection<UUID> layerIds, long newVersion);

    @Query(value = """
            SELECT c.image_png
            FROM layer_contents c JOIN layers l ON l.id = c.layer_id JOIN projects p ON p.id = l.project_id
            WHERE c.layer_id = :layerId AND :version BETWEEN c.from_version AND p.version
            UNION ALL
            SELECT image_png FROM layer_content_history
            WHERE layer_id = :layerId AND from_version <= :version AND :version < until_version
            """, nativeQuery = true)
    Optional<byte[]> findPngAtVersion(UUID layerId, long version);
}
