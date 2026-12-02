package com.shufflepix.client.remote;

import com.shufflepix.client.core.model.Layer;
import com.shufflepix.client.core.model.Project;
import com.shufflepix.client.core.style.Color;
import com.shufflepix.client.io.ImageFileService;
import com.shufflepix.common.api.Limits;
import com.shufflepix.common.dto.EffectDto;
import com.shufflepix.common.dto.LayerDto;
import com.shufflepix.common.dto.ProjectDto;
import com.shufflepix.common.dto.ProjectSummaryDto;
import com.shufflepix.common.dto.SaveLayerRequest;
import com.shufflepix.common.dto.SaveProjectRequest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public class ProjectStorage {
    private final ServerApiClient api;
    private final ImageFileService images;

    public ProjectStorage(ServerApiClient api, ImageFileService images) {
        this.api = Objects.requireNonNull(api, "api");
        this.images = Objects.requireNonNull(images, "images");
    }

    public ProjectDto save(Project project) {
        Objects.requireNonNull(project, "Проєкт не може бути null");
        return save(project, project.getName(), project.getServerId());
    }

    public ProjectDto saveAsNew(Project project, String name) {
        Objects.requireNonNull(project, "Проєкт не може бути null");
        return save(project, name, null);
    }

    private ProjectDto save(Project project, String name, UUID serverId) {
        List<Layer> projectLayers = project.getLayers();
        if (projectLayers.isEmpty()) {
            throw new IllegalArgumentException("Проєкт повинен містити щонайменше один шар");
        }

        boolean isNewProject = serverId == null;
        List<SaveLayerRequest> layerRequests = new ArrayList<>(projectLayers.size());
        Map<String, byte[]> pngParts = new LinkedHashMap<>();

        for (int pos = 0; pos < projectLayers.size(); pos++) {
            Layer layer = projectLayers.get(pos);
            UUID layerId = isNewProject ? null : project.getSavedLayerId(layer);
            boolean uploadContent = layerId == null || layer.isContentChanged();
            String contentPart = null;
            if (uploadContent) {
                contentPart = "layer-" + pos;
                pngParts.put(contentPart, images.encodePng(layer.getContent().getImage()));
            }
            List<EffectDto> effectDtos = layer.getEffects().stream()
                    .map(effect -> new EffectDto(effect.getCode(), effect.getParameters()))
                    .toList();
            layerRequests.add(new SaveLayerRequest(
                    layerId,
                    layer.getName(),
                    pos,
                    layer.isVisible(),
                    layer.getOpacity(),
                    effectDtos,
                    contentPart));
        }

        SaveProjectRequest request = new SaveProjectRequest(
                name,
                project.getWidth(),
                project.getHeight(),
                project.getBackgroundColor().toHex(),
                isNewProject ? null : project.getServerVersion(),
                layerRequests);

        ProjectDto saved = isNewProject
                ? api.createProject(request, pngParts)
                : api.saveProject(serverId, request, pngParts);
        if (saved == null || saved.id() == null || (!isNewProject && !serverId.equals(saved.id()))) {
            throw new RemoteException(0, "BAD_RESPONSE", "Сервер повернув некоректні дані збереженого проєкту");
        }

        Map<Integer, UUID> idByPosition = saved.layerIdsByPosition();
        if (idByPosition.size() != projectLayers.size()) {
            throw new RemoteException(0, "BAD_RESPONSE", "Сервер повернув неповний список збережених шарів");
        }
        Set<UUID> assignedIds = new HashSet<>();
        for (int pos = 0; pos < projectLayers.size(); pos++) {
            UUID assignedId = idByPosition.get(pos);
            UUID previousId = layerRequests.get(pos).id();
            if (assignedId == null || !assignedIds.add(assignedId)
                    || (previousId != null && !previousId.equals(assignedId))) {
                throw new RemoteException(0, "BAD_RESPONSE",
                        "Сервер повернув некоректний ідентифікатор шару «" + projectLayers.get(pos).getName() + "»");
            }
        }
        for (int pos = 0; pos < projectLayers.size(); pos++) {
            projectLayers.get(pos).markSaved(idByPosition.get(pos));
        }

        project.setName(saved.name());
        project.markSaved(saved.id(), saved.version());
        return saved;
    }

    public Project open(UUID projectId) {
        Objects.requireNonNull(projectId, "Ідентифікатор проєкту не може бути null");
        ProjectDto dto = api.getProject(projectId);
        if (dto == null) {
            throw new RemoteException(0, "BAD_RESPONSE", "Сервер повернув порожні дані проєкту");
        }
        if (dto.width() < 1 || dto.width() > Limits.MAX_CANVAS_SIZE
                || dto.height() < 1 || dto.height() > Limits.MAX_CANVAS_SIZE) {
            throw new RemoteException(0, "BAD_RESPONSE",
                    "Некоректні розміри проєкту: " + dto.width() + "×" + dto.height());
        }
        Color background;
        try {
            background = Color.fromHex(dto.backgroundColor());
        } catch (IllegalArgumentException e) {
            throw new RemoteException(0, "BAD_RESPONSE",
                    "Некоректний колір фону проєкту: " + dto.backgroundColor());
        }

        List<LayerDto> layerDtos = api.getLayers(projectId, dto.version());
        if (layerDtos == null || layerDtos.isEmpty()) {
            throw new RemoteException(0, "BAD_RESPONSE", "Проєкт на сервері не містить жодного шару");
        }
        List<LayerDto> orderedLayers = layerDtos.stream()
                .sorted(Comparator.comparingInt(LayerDto::position))
                .toList();

        Project project = new Project(dto.width(), dto.height(), background);
        project.setName(dto.name());

        try {
            for (LayerDto layerDto : orderedLayers) {
                if (layerDto.id() == null) {
                    throw new RemoteException(0, "BAD_RESPONSE", "Шар на сервері не має ідентифікатора");
                }
                RemoteImageProxy imageProxy = new RemoteImageProxy(
                        layerDto.id(), dto.version(), dto.width(), dto.height(), api, images);
                Layer layer = new Layer(layerDto.name(), imageProxy);
                layer.setVisible(layerDto.visible());
                layer.setOpacity(layerDto.opacity());
                if (layerDto.effects() != null) {
                    for (EffectDto effectDto : layerDto.effects()) {
                        layer.applyEffect(effectDto.effectCode(), effectDto.parameters());
                    }
                }
                layer.markSaved(layerDto.id());
                project.addLayer(project.getLayers().size(), layer);
            }
        } catch (IllegalArgumentException e) {
            throw new RemoteException(0, "BAD_RESPONSE", "Некоректні параметри шару або ефекту: " + e.getMessage());
        }

        int activeIndex = project.getLayers().size() - 1;
        for (int i = project.getLayers().size() - 1; i >= 0; i--) {
            if (project.getLayers().get(i).isVisible()) {
                activeIndex = i;
                break;
            }
        }
        project.setActiveIndex(activeIndex);
        project.markSaved(dto.id(), dto.version());
        return project;
    }

    public List<ProjectSummaryDto> catalog() {
        return api.listProjects();
    }

    public byte[] thumbnail(UUID projectId) {
        return api.getThumbnail(projectId);
    }

    public ProjectDto rename(UUID projectId, String newName) {
        return api.renameProject(projectId, newName);
    }

    public void delete(UUID projectId) {
        api.deleteProject(projectId);
    }
}
