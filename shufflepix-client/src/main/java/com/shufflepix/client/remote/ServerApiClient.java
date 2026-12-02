package com.shufflepix.client.remote;

import com.fasterxml.jackson.core.type.TypeReference;
import com.shufflepix.common.api.ApiPaths;
import com.shufflepix.common.dto.LayerDto;
import com.shufflepix.common.dto.ProjectDto;
import com.shufflepix.common.dto.ProjectSummaryDto;
import com.shufflepix.common.dto.RenameProjectRequest;
import com.shufflepix.common.dto.SaveProjectRequest;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public class ServerApiClient {
    private final RestClient rest;

    public ServerApiClient(RestClient rest) {
        this.rest = Objects.requireNonNull(rest, "rest");
    }

    protected ServerApiClient() {
        this.rest = null;
    }

    public List<ProjectSummaryDto> listProjects() {
        return rest().getJson(ApiPaths.PROJECTS, new TypeReference<>() { });
    }

    public ProjectDto getProject(UUID projectId) {
        return rest().getJson(RestClient.path(ApiPaths.PROJECT, projectId), new TypeReference<>() { });
    }

    public ProjectDto createProject(SaveProjectRequest request, Map<String, byte[]> pngParts) {
        return rest().sendMultipart("POST", ApiPaths.PROJECTS, request, pngParts, ProjectDto.class);
    }

    public ProjectDto saveProject(UUID projectId, SaveProjectRequest request, Map<String, byte[]> pngParts) {
        return rest().sendMultipart("PUT", RestClient.path(ApiPaths.PROJECT, projectId),
                request, pngParts, ProjectDto.class);
    }

    public ProjectDto renameProject(UUID projectId, String newName) {
        return rest().sendJson("PATCH", RestClient.path(ApiPaths.PROJECT, projectId),
                new RenameProjectRequest(newName), ProjectDto.class);
    }

    public void deleteProject(UUID projectId) {
        rest().delete(RestClient.path(ApiPaths.PROJECT, projectId));
    }

    public byte[] getLayerContent(UUID layerId) {
        return rest().getBytes(RestClient.path(ApiPaths.LAYER_CONTENT, layerId));
    }

    public List<LayerDto> getLayers(UUID projectId, long version) {
        String path = RestClient.path(ApiPaths.PROJECT_LAYERS, projectId) + "?version=" + version;
        return rest().getJson(path, new TypeReference<>() { });
    }

    public byte[] getLayerContent(UUID layerId, long version) {
        return rest().getBytes(RestClient.path(ApiPaths.LAYER_CONTENT, layerId) + "?version=" + version);
    }

    public byte[] getThumbnail(UUID projectId) {
        return rest().getBytes(RestClient.path(ApiPaths.PROJECT_THUMBNAIL, projectId));
    }

    private RestClient rest() {
        return Objects.requireNonNull(rest, "RestClient is not configured");
    }
}
