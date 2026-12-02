package com.shufflepix.client.ui.dialog;

import com.shufflepix.client.core.Editor;
import com.shufflepix.client.core.image.RasterImage;
import com.shufflepix.client.core.model.Layer;
import com.shufflepix.client.core.model.Project;
import com.shufflepix.client.core.style.Color;
import com.shufflepix.client.io.ImageFileService;
import com.shufflepix.client.remote.ProjectStorage;
import com.shufflepix.client.remote.RemoteException;
import com.shufflepix.client.remote.RemoteImageProxy;
import com.shufflepix.client.remote.ServerApiClient;
import com.shufflepix.client.remote.ServerUnavailableException;
import com.shufflepix.client.ui.MainController;
import com.shufflepix.common.dto.LayerDto;
import com.shufflepix.common.dto.ProjectDto;
import com.shufflepix.common.dto.ProjectSummaryDto;
import com.shufflepix.common.dto.SaveLayerRequest;
import com.shufflepix.common.dto.SaveProjectRequest;
import javafx.application.Platform;
import javafx.scene.control.ListCell;
import javafx.scene.image.Image;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProjectCatalogDialogTest {
    private static final Color RED = new Color(220, 30, 40, 255);
    private static final Color GREEN = new Color(20, 180, 70, 255);

    private final ImageFileService imageFiles = new ImageFileService();

    @BeforeAll
    static void initJavaFx() {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            assertTrue(started.await(10, TimeUnit.SECONDS), "Не вдалося ініціалізувати JavaFX");
        } catch (IllegalStateException alreadyInitialized) {
            // Інструментарій JavaFX уже запущено
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Test
    void openModeDisablesOpenButtonWithoutSelectionAndOpensOnDoubleClick() throws Exception {
        InMemoryBackend backend = new InMemoryBackend();
        ProjectStorage storage = backend.createStorage();

        Project p1 = Project.blank(320, 240, Color.WHITE);
        p1.setName("Перший");
        ProjectDto saved1 = storage.save(p1);

        Project p2 = Project.blank(640, 480, Color.WHITE);
        p2.setName("Другий");
        ProjectDto saved2 = storage.save(p2);

        onFx(() -> {
            ProjectCatalogDialog dialog = new ProjectCatalogDialog(null, storage, ProjectCatalogDialog.Mode.OPEN);
            try {
                dialog.reload();
                assertTrue(dialog.getOpenButton().isDisabled(),
                        "Кнопка «Відкрити» має бути заблокована, доки нічого не вибрано");

                dialog.getListView().getSelectionModel().select(0);
                assertFalse(dialog.getOpenButton().isDisabled(),
                        "Кнопка «Відкрити» має активуватися після вибору проєкту");

                dialog.getListView().getSelectionModel().clearSelection();
                assertTrue(dialog.getOpenButton().isDisabled());

                // Force skin layout on DialogPane's existing Scene so ListCells are populated
                dialog.getDialogPane().applyCss();
                dialog.getDialogPane().layout();
                dialog.getListView().resize(560, 400);
                dialog.getListView().applyCss();
                dialog.getListView().layout();

                ListCell<ProjectSummaryDto> targetCell = findCellForId(dialog, saved1.id());
                assertNotNull(targetCell, "Комірка проєкту повинна бути відрендерена у списку");

                MouseEvent doubleClick = new MouseEvent(
                        MouseEvent.MOUSE_CLICKED, 10, 10, 10, 10,
                        MouseButton.PRIMARY, 2,
                        false, false, false, false,
                        true, false, false, true, false, false, null);
                targetCell.fireEvent(doubleClick);

                assertEquals(saved1.id(), dialog.getResult().id(),
                        "Подвійний клік у списку має вибрати й відкрити відповідний проєкт");
                assertNotNull(saved2);
            } finally {
                dialog.closeLoader();
            }
            return null;
        });
    }

    @Test
    void loadsThumbnailsAsynchronouslyAndFallsBackToPlaceholderOnMissingOrBrokenThumbnails() throws Exception {
        InMemoryBackend backend = new InMemoryBackend();
        ProjectStorage storage = backend.createStorage();

        Project validProject = Project.blank(40, 30, RED);
        validProject.setName("З мініатюрою");
        ProjectDto validDto = storage.save(validProject);
        byte[] redThumbPng = imageFiles.encodePng(RasterImage.filled(40, 30, RED).getImage());
        backend.thumbnails.put(validDto.id(), redThumbPng);

        Project missingThumbProject = Project.blank(40, 30, Color.WHITE);
        missingThumbProject.setName("Без мініатюри (404)");
        ProjectDto missingDto = storage.save(missingThumbProject);

        Project brokenThumbProject = Project.blank(40, 30, Color.WHITE);
        brokenThumbProject.setName("Пошкоджена мініатюра");
        ProjectDto brokenDto = storage.save(brokenThumbProject);
        backend.thumbnails.put(brokenDto.id(), "not-a-valid-png".getBytes(StandardCharsets.UTF_8));

        CountDownLatch allowThumbnailFetch = new CountDownLatch(1);
        CountDownLatch fetchStartedOnBgThread = new CountDownLatch(1);
        AtomicBoolean fetchedOffFxThread = new AtomicBoolean(false);
        backend.onThumbnailRequest = id -> {
            if (validDto.id().equals(id)) {
                fetchedOffFxThread.set(!Platform.isFxApplicationThread());
                fetchStartedOnBgThread.countDown();
                try {
                    allowThumbnailFetch.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };

        ProjectCatalogDialog dialog = onFx(() -> {
            ProjectCatalogDialog d = new ProjectCatalogDialog(null, storage, ProjectCatalogDialog.Mode.MANAGE);
            d.reload();
            for (ProjectSummaryDto summary : d.getListView().getItems()) {
                assertSame(ProjectCatalogDialog.placeholderIcon(), d.resolvedThumbnailFor(summary),
                        "До завершення фонового завантаження має відображатися стандартна іконка-заглушка");
            }
            return d;
        });

        try {
            assertTrue(fetchStartedOnBgThread.await(5, TimeUnit.SECONDS),
                    "Запит мініатюри повинен виконуватися асинхронно у фоновому потоці");
            assertTrue(fetchedOffFxThread.get(), "Мініатюра не повинна завантажуватися у потоці JavaFX UI");
            allowThumbnailFetch.countDown();

            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            Image loadedValid = ProjectCatalogDialog.placeholderIcon();
            while (System.nanoTime() < deadline) {
                loadedValid = onFx(() -> dialog.resolvedThumbnailFor(findSummary(dialog, validDto.id())));
                if (loadedValid != ProjectCatalogDialog.placeholderIcon()) {
                    break;
                }
                Thread.sleep(25);
            }

            assertNotEquals(ProjectCatalogDialog.placeholderIcon(), loadedValid,
                    "Коректна мініатюра повинна замінити заглушку після завантаження");
            assertEquals(RED.toArgb(), loadedValid.getPixelReader().getArgb(20, 15));

            onFx(() -> {
                assertSame(ProjectCatalogDialog.placeholderIcon(),
                        dialog.resolvedThumbnailFor(findSummary(dialog, missingDto.id())),
                        "При 404 для мініатюри має залишатися іконка-заглушка (Табл. 1.16 п. 4а)");
                assertSame(ProjectCatalogDialog.placeholderIcon(),
                        dialog.resolvedThumbnailFor(findSummary(dialog, brokenDto.id())),
                        "При пошкодженому PNG мініатюри має залишатися іконка-заглушка");
                // A different client saved while this catalog still had the previous thumbnail cached.
                storage.save(validProject);
                backend.thumbnails.remove(validDto.id());
                RecordingInteractions ui = new RecordingInteractions();
                ui.renameInputs.add("Нова назва");
                dialog.setInteractions(ui);
                selectProjectInDialog(dialog, validDto.id());
                dialog.getRenameButton().fire();
                assertSame(ProjectCatalogDialog.placeholderIcon(),
                        dialog.resolvedThumbnailFor(findSummary(dialog, validDto.id())));
                return null;
            });
        } finally {
            onFx(() -> {
                dialog.closeLoader();
                return null;
            });
        }
    }

    @Test
    void manageModeValidatesBlankAndDuplicateNamesInLoopAndSyncsOpenProjectInEditor() throws Exception {
        InMemoryBackend backend = new InMemoryBackend();
        ProjectStorage storage = backend.createStorage();

        Project other = Project.blank(32, 32, Color.WHITE);
        other.setName("Існуючий");
        storage.save(other);

        Project current = Project.blank(64, 48, RED);
        current.setName("Чернетка");
        ProjectDto savedCurrent = storage.save(current);

        Editor editor = new Editor();
        editor.setProject(storage.open(savedCurrent.id()));
        MainController controller = new MainController(editor, imageFiles, storage);

        RecordingInteractions ui = new RecordingInteractions();
        ui.renameInputs.add("   ");
        ui.renameInputs.add("існуючий");
        ui.renameInputs.add("  Фінальний банер  ");

        onFx(() -> {
            ProjectCatalogDialog dialog = new ProjectCatalogDialog(null, storage, ProjectCatalogDialog.Mode.MANAGE);
            dialog.setInteractions(ui);
            dialog.setOnProjectRenamed(controller::onServerProjectRenamed);
            try {
                dialog.reload();
                assertTrue(dialog.getRenameButton().isDisabled());
                assertTrue(dialog.getDeleteButton().isDisabled());

                selectProjectInDialog(dialog, savedCurrent.id());
                assertFalse(dialog.getRenameButton().isDisabled());
                assertFalse(dialog.getDeleteButton().isDisabled());

                dialog.getRenameButton().fire();

                // Prompted 3 times: initial "Чернетка", after blank still "Чернетка", after conflict "існуючий"
                assertEquals(List.of("Чернетка", "Чернетка", "існуючий"), ui.seenPromptDefaults);
                assertEquals(1, ui.warnings.size());
                assertTrue(ui.warnings.get(0).contains("порожньою"));
                assertEquals(1, ui.errors.size());
                assertTrue(ui.errors.get(0).contains("вже існує"));

                // Catalog updated and kept selection
                ProjectSummaryDto selectedAfter = dialog.getListView().getSelectionModel().getSelectedItem();
                assertNotNull(selectedAfter);
                assertEquals("Фінальний банер", selectedAfter.name());

                // Open project in editor synced name & serverVersion, so subsequent save succeeds without conflict
                assertEquals("Фінальний банер", editor.getProject().getName());
                assertEquals(1L, editor.getProject().getServerVersion());
                assertFalse(editor.getProject().isDirty());

                ProjectDto savedAgain = storage.save(editor.getProject());
                assertEquals(2L, savedAgain.version());
                assertEquals("Фінальний банер", savedAgain.name());
            } finally {
                dialog.closeLoader();
            }
            assertNotNull(controller);
            return null;
        });
    }

    @Test
    void manageModeConfirmsDeletionPreloadsHiddenLayersAndDetachesOpenProjectFromServer() throws Exception {
        InMemoryBackend backend = new InMemoryBackend();
        ProjectStorage storage = backend.createStorage();

        Project original = new Project(32, 24, Color.WHITE);
        original.setName("Проєкт для видалення");
        original.addLayer(0, new Layer("Видимий", RasterImage.filled(32, 24, RED)));
        Layer hidden = new Layer("Прихований", RasterImage.filled(32, 24, GREEN));
        hidden.setVisible(false);
        original.addLayer(1, hidden);
        ProjectDto created = storage.save(original);

        Editor editor = new Editor();
        Project opened = storage.open(created.id());
        // Render only visible layer (as MainController.onOpenFromServer does); hidden layer remains unloaded proxy
        opened.getLayers().get(0).getRendered().getImage();
        RemoteImageProxy hiddenProxy = assertInstanceOf(RemoteImageProxy.class, opened.getLayers().get(1).getContent());
        assertFalse(hiddenProxy.isLoaded());
        editor.setProject(opened);

        MainController controller = new MainController(editor, imageFiles, storage);
        RecordingInteractions ui = new RecordingInteractions();

        onFx(() -> {
            ProjectCatalogDialog dialog = new ProjectCatalogDialog(null, storage, ProjectCatalogDialog.Mode.MANAGE);
            dialog.setInteractions(ui);
            dialog.setBeforeProjectDelete(controller::preloadLayersIfOpenProject);
            dialog.setOnProjectDeleted(controller::onServerProjectDeleted);

            try {
                dialog.reload();
                selectProjectInDialog(dialog, created.id());

                // 1) Decline confirmation (Табл. 1.18 п. 3б) -> nothing deleted
                ui.confirmResponses.add(false);
                dialog.getDeleteButton().fire();
                assertEquals(1, dialog.getListView().getItems().size());
                assertEquals(created.id(), editor.getProject().getServerId());
                assertFalse(editor.getProject().isDirty());

                // A missing hidden layer is a layer-level 404. The project must stay attached for retry.
                byte[] hiddenPng = backend.layerContents.remove(hidden.getServerId());
                ui.confirmResponses.add(true);
                dialog.getDeleteButton().fire();
                assertEquals(1, ui.errors.size());
                assertTrue(ui.errors.getFirst().contains("Вміст шару не знайдено"));
                assertEquals(created.id(), storage.catalog().getFirst().id());
                assertEquals(created.id(), dialog.getListView().getSelectionModel().getSelectedItem().id());
                assertEquals(created.id(), opened.getServerId());
                assertEquals(created.version(), opened.getServerVersion());
                assertFalse(opened.isDirty());
                assertFalse(hiddenProxy.isLoaded());

                // Retry after the hidden layer is available again.
                backend.layerContents.put(hidden.getServerId(), hiddenPng);
                ui.confirmResponses.add(true);
                dialog.getDeleteButton().fire();

                assertTrue(dialog.getListView().getItems().isEmpty());
                assertTrue(storage.catalog().isEmpty());

                Project stillOpen = editor.getProject();
                assertNull(stillOpen.getServerId(), "Відкритий проєкт має бути відв'язаний від сервера");
                assertNull(stillOpen.getServerVersion());
                assertTrue(stillOpen.isDirty(), "Відкритий проєкт має вважатися незбереженим на сервері");
                assertTrue(hiddenProxy.isLoaded(), "Прихований шар має зберегтися у пам'яті редактора");

                // Next save creates a new project on the server with all layers intact
                ProjectDto recreated = storage.save(stillOpen);
                assertNotEquals(created.id(), recreated.id());
                assertEquals(0L, recreated.version());
                Project reopened = storage.open(recreated.id());
                assertEquals(2, reopened.getLayers().size());
                Layer restoredHidden = reopened.getLayers().get(1);
                assertFalse(restoredHidden.isVisible());
                assertEquals(GREEN.toArgb(), restoredHidden.getContent().getImage().getPixelReader().getArgb(0, 0));
            } finally {
                dialog.closeLoader();
            }
            return null;
        });
    }

    @Test
    void retriesCatalogLoadingOnServerUnavailableUntilRecoveredOrCancelled() throws Exception {
        InMemoryBackend backend = new InMemoryBackend();
        ProjectStorage storage = backend.createStorage();

        Project saved = Project.blank(50, 50, Color.WHITE);
        saved.setName("Після відновлення");
        storage.save(saved);

        AtomicInteger attempts = new AtomicInteger();
        backend.failNextCatalogCalls.set(2);
        AtomicInteger retryPrompts = new AtomicInteger();
        AtomicReference<RuntimeException> unexpectedError = new AtomicReference<>();

        onFx(() -> {
            ProjectCatalogDialog dialog = new ProjectCatalogDialog(null, storage, ProjectCatalogDialog.Mode.OPEN);
            try {
                boolean loaded = MainController.loadCatalogWithRetry(
                        dialog,
                        message -> {
                            assertTrue(message.contains("Перевірте з’єднання та спробуйте ще раз"));
                            retryPrompts.incrementAndGet();
                            return true;
                        },
                        unexpectedError::set);
                assertTrue(loaded);
                assertEquals(2, retryPrompts.get());
                assertNull(unexpectedError.get());
                assertEquals(1, dialog.getListView().getItems().size());
                assertEquals("Після відновлення", dialog.getListView().getItems().get(0).name());

                // User declines retry -> returns false cleanly
                backend.failNextCatalogCalls.set(5);
                boolean cancelled = MainController.loadCatalogWithRetry(
                        dialog,
                        message -> {
                            attempts.incrementAndGet();
                            return false;
                        },
                        unexpectedError::set);
                assertFalse(cancelled);
                assertEquals(1, attempts.get());
                assertNull(unexpectedError.get());
            } finally {
                dialog.closeLoader();
            }
            return null;
        });
    }

    private static void selectProjectInDialog(ProjectCatalogDialog dialog, UUID projectId) {
        for (int i = 0; i < dialog.getListView().getItems().size(); i++) {
            if (projectId.equals(dialog.getListView().getItems().get(i).id())) {
                dialog.getListView().getSelectionModel().select(i);
                return;
            }
        }
        throw new AssertionError("Проєкт не знайдено у списку: " + projectId);
    }

    private static ProjectSummaryDto findSummary(ProjectCatalogDialog dialog, UUID projectId) {
        return dialog.getListView().getItems().stream()
                .filter(p -> projectId.equals(p.id()))
                .findFirst()
                .orElseThrow();
    }

    private static ListCell<ProjectSummaryDto> findCellForId(ProjectCatalogDialog dialog, UUID projectId) {
        for (ListCell<ProjectSummaryDto> cell : dialog.getRenderedCells()) {
            if (!cell.isEmpty() && cell.getItem() != null && projectId.equals(cell.getItem().id())) {
                return cell;
            }
        }
        return null;
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        if (Platform.isFxApplicationThread()) {
            return action.call();
        }
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }

    private static final class RecordingInteractions implements ProjectCatalogDialog.UiInteractions {
        final Deque<String> renameInputs = new ArrayDeque<>();
        final Deque<Boolean> confirmResponses = new ArrayDeque<>();
        final List<String> seenPromptDefaults = new ArrayList<>();
        final List<String> warnings = new ArrayList<>();
        final List<String> errors = new ArrayList<>();

        @Override
        public Optional<String> promptRename(Window owner, String currentName) {
            seenPromptDefaults.add(currentName);
            return Optional.ofNullable(renameInputs.pollFirst());
        }

        @Override
        public boolean confirmDelete(Window owner, String message) {
            Boolean next = confirmResponses.pollFirst();
            return next != null && next;
        }

        @Override
        public void showWarning(Window owner, String message) {
            warnings.add(message);
        }

        @Override
        public void showError(Window owner, String message) {
            errors.add(message);
        }
    }

    private final class InMemoryBackend {
        final Map<UUID, ProjectDto> projects = new ConcurrentHashMap<>();
        final Map<UUID, List<LayerDto>> layers = new ConcurrentHashMap<>();
        final Map<UUID, byte[]> layerContents = new ConcurrentHashMap<>();
        final Map<UUID, byte[]> thumbnails = new ConcurrentHashMap<>();
        final AtomicInteger failNextCatalogCalls = new AtomicInteger();
        volatile java.util.function.Consumer<UUID> onThumbnailRequest = id -> { };

        ProjectStorage createStorage() {
            ServerApiClient api = new ServerApiClient() {
                @Override
                public List<ProjectSummaryDto> listProjects() {
                    if (failNextCatalogCalls.getAndUpdate(v -> v > 0 ? v - 1 : 0) > 0) {
                        throw new ServerUnavailableException(new IOException("З'єднання відхилено"));
                    }
                    return projects.values().stream()
                            .sorted(Comparator.comparing(ProjectDto::updatedAt).reversed())
                            .map(p -> new ProjectSummaryDto(p.id(), p.name(), p.width(), p.height(), p.updatedAt()))
                            .toList();
                }

                @Override
                public ProjectDto getProject(UUID projectId) {
                    ProjectDto dto = projects.get(projectId);
                    if (dto == null) {
                        throw new RemoteException(404, "NOT_FOUND", "Проєкт не знайдено");
                    }
                    return dto;
                }

                @Override
                public ProjectDto createProject(SaveProjectRequest request, Map<String, byte[]> pngParts) {
                    return saveInternal(null, request, pngParts);
                }

                @Override
                public ProjectDto saveProject(UUID projectId, SaveProjectRequest request, Map<String, byte[]> pngParts) {
                    return saveInternal(projectId, request, pngParts);
                }

                @Override
                public ProjectDto renameProject(UUID projectId, String newName) {
                    ProjectDto existing = projects.get(projectId);
                    if (existing == null) {
                        throw new RemoteException(404, "NOT_FOUND", "Проєкт не знайдено");
                    }
                    String trimmed = newName.strip();
                    boolean duplicate = projects.values().stream()
                            .anyMatch(p -> !p.id().equals(projectId) && p.name().equalsIgnoreCase(trimmed));
                    if (duplicate) {
                        throw new RemoteException(409, "NAME_CONFLICT",
                                "Проєкт з назвою «" + trimmed + "» вже існує");
                    }
                    Instant now = existing.updatedAt().plusMillis(10);
                    ProjectDto updated = new ProjectDto(
                            projectId, trimmed, existing.width(), existing.height(),
                            existing.backgroundColor(), existing.version() + 1, existing.createdAt(), now);
                    projects.put(projectId, updated);
                    return updated;
                }

                @Override
                public void deleteProject(UUID projectId) {
                    if (projects.remove(projectId) == null) {
                        throw new RemoteException(404, "NOT_FOUND", "Проєкт не знайдено");
                    }
                    List<LayerDto> removedLayers = layers.remove(projectId);
                    if (removedLayers != null) {
                        removedLayers.forEach(l -> layerContents.remove(l.id()));
                    }
                    thumbnails.remove(projectId);
                }

                @Override
                public List<LayerDto> getLayers(UUID projectId, long version) {
                    List<LayerDto> list = layers.get(projectId);
                    if (list == null) {
                        throw new RemoteException(404, "NOT_FOUND", "Проєкт не знайдено");
                    }
                    return list;
                }

                @Override
                public byte[] getLayerContent(UUID layerId, long version) {
                    byte[] bytes = layerContents.get(layerId);
                    if (bytes == null) {
                        throw new RemoteException(404, "NOT_FOUND", "Вміст шару не знайдено");
                    }
                    return bytes;
                }

                @Override
                public byte[] getThumbnail(UUID projectId) {
                    onThumbnailRequest.accept(projectId);
                    byte[] bytes = thumbnails.get(projectId);
                    if (bytes == null) {
                        throw new RemoteException(404, "NOT_FOUND", "Мініатюру не знайдено");
                    }
                    return bytes;
                }
            };

            return new ProjectStorage(api, imageFiles);
        }

        private ProjectDto saveInternal(UUID existingId, SaveProjectRequest req, Map<String, byte[]> pngParts) {
            String trimmed = req.name().strip();
            boolean conflict = projects.values().stream()
                    .anyMatch(p -> !p.id().equals(existingId) && p.name().equalsIgnoreCase(trimmed));
            if (conflict) {
                throw new RemoteException(409, "NAME_CONFLICT", "Проєкт з назвою «" + trimmed + "» вже існує");
            }

            Instant now = Instant.now();
            UUID id;
            long version;
            Instant createdAt;
            if (existingId == null) {
                id = UUID.randomUUID();
                version = 0L;
                createdAt = now;
            } else {
                ProjectDto current = projects.get(existingId);
                if (current == null) {
                    throw new RemoteException(404, "NOT_FOUND", "Проєкт не знайдено");
                }
                if (!Long.valueOf(current.version()).equals(req.version())) {
                    throw new RemoteException(409, "VERSION_CONFLICT", "Конфлікт версій");
                }
                id = existingId;
                version = current.version() + 1;
                createdAt = current.createdAt();
                if (!now.isAfter(current.updatedAt())) {
                    now = current.updatedAt().plusMillis(5);
                }
            }

            List<LayerDto> savedLayers = new ArrayList<>();
            for (SaveLayerRequest l : req.layers()) {
                UUID layerId = l.id() != null ? l.id() : UUID.randomUUID();
                if (l.contentPart() != null) {
                    layerContents.put(layerId, pngParts.get(l.contentPart()));
                }
                savedLayers.add(new LayerDto(layerId, l.name(), l.position(), l.visible(), l.opacity(),
                        l.effects() == null ? List.of() : l.effects()));
            }
            savedLayers.sort(Comparator.comparingInt(LayerDto::position));

            ProjectDto dto = new ProjectDto(id, trimmed, req.width(), req.height(),
                    req.backgroundColor(), version, createdAt, now,
                    savedLayers.stream().collect(Collectors.toMap(LayerDto::position, LayerDto::id)));
            projects.put(id, dto);
            layers.put(id, savedLayers);
            return dto;
        }
    }
}
