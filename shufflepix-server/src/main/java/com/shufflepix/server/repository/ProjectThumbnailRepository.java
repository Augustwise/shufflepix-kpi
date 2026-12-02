package com.shufflepix.server.repository;

import com.shufflepix.server.domain.ProjectThumbnailEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.UUID;

public interface ProjectThumbnailRepository extends JpaRepository<ProjectThumbnailEntity, UUID> {
    @Modifying
    @Query("delete from ProjectThumbnailEntity t where t.projectId = :projectId")
    void invalidate(UUID projectId);
}
