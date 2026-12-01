package com.shufflepix.client.ui.dialog;

import com.shufflepix.client.io.ImageFileService;
import com.shufflepix.client.remote.ProjectStorage;
import com.shufflepix.client.remote.RemoteException;
import com.shufflepix.client.remote.ServerUnavailableException;
import com.shufflepix.client.ui.CanvasView;
import com.shufflepix.client.ui.Dialogs;
import com.shufflepix.common.api.Limits;
import com.shufflepix.common.dto.ProjectDto;
import com.shufflepix.common.dto.ProjectSummaryDto;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.event.ActionEvent;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextInputDialog;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Window;

import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

public class ProjectCatalogDialog extends Dialog<ProjectSummaryDto> {
    public enum Mode { OPEN, MANAGE }

    interface UiInteractions {
        Optional<String> promptRename(Window owner, String currentName);

        boolean confirmDelete(Window owner, String message);

        void showWarning(Window owner, String message);

        void showError(Window owner, String message);
    }

    private record CachedThumbnail(Instant updatedAt, Image image) {
    }

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());
    private static final int THUMB_BOX_SIZE = 64;
    private static final int THUMB_IMAGE_SIZE = 60;
    private static final int CHECKER_SIZE = 6;
    private static final int THUMB_THREADS = 4;

    private static final Image PLACEHOLDER_ICON = createPlaceholderIcon();
    private static final Background PLACEHOLDER_BG =
            new Background(new BackgroundFill(Color.web("#F0F2F5"), null, null));
    private static final Background CHECKERBOARD_BG =
            new Background(new BackgroundFill(CanvasView.checkerboard(CHECKER_SIZE, 0xFFE2E2E2), null, null));

    private static final UiInteractions DEFAULT_INTERACTIONS = new UiInteractions() {
        @Override
        public Optional<String> promptRename(Window owner, String currentName) {
            TextInputDialog dialog = new TextInputDialog(currentName);
            dialog.initOwner(owner);
            dialog.setTitle("Перейменувати проєкт");
            dialog.setHeaderText(null);
            dialog.setContentText("Нова назва проєкту:");
            return dialog.showAndWait();
        }

        @Override
        public boolean confirmDelete(Window owner, String message) {
            return Dialogs.confirm(owner, message);
        }

        @Override
        public void showWarning(Window owner, String message) {
            Dialogs.warning(owner, message);
        }

        @Override
        public void showError(Window owner, String message) {
            Dialogs.error(owner, message);
        }
    };

    private final Window fallbackOwner;
    private final ProjectStorage storage;
    private final Mode mode;
    private final ImageFileService imageFiles = new ImageFileService();
    private final ListView<ProjectSummaryDto> list = new ListView<>();
    private final List<CatalogCell> cells = new ArrayList<>();
    private final Map<UUID, CachedThumbnail> thumbnailCache = new HashMap<>();
    private final AtomicInteger reloadGeneration = new AtomicInteger();
    private final AtomicInteger threadSeq = new AtomicInteger();
    private final AtomicBoolean closed = new AtomicBoolean();

    private ExecutorService thumbnailExecutor;
    private Button openButton;
    private Button renameButton;
    private Button deleteButton;
    private UiInteractions interactions = DEFAULT_INTERACTIONS;
    private Consumer<UUID> beforeProjectDelete = id -> { };
    private Consumer<UUID> onProjectDeleted = id -> { };
    private Consumer<ProjectDto> onProjectRenamed = dto -> { };

    public ProjectCatalogDialog(Window owner, ProjectStorage storage, Mode mode) {
        this.fallbackOwner = owner;
        this.storage = Objects.requireNonNull(storage, "storage");
        this.mode = Objects.requireNonNull(mode, "mode");
        initOwner(owner);
        setTitle(mode == Mode.OPEN ? "Відкрити проєкт із сервера" : "Керування проєктами");
        setResizable(true);

        list.setPrefSize(560, 400);
        list.setPlaceholder(new Label("Збережених проєктів немає"));
        list.setCellFactory(v -> {
            CatalogCell cell = new CatalogCell();
            cells.add(cell);
            return cell;
        });
        getDialogPane().setContent(list);

        ButtonType closeType = new ButtonType("Закрити", ButtonBar.ButtonData.CANCEL_CLOSE);
        if (mode == Mode.OPEN) {
            ButtonType openType = new ButtonType("Відкрити", ButtonBar.ButtonData.OK_DONE);
            getDialogPane().getButtonTypes().addAll(openType, closeType);
            openButton = (Button) getDialogPane().lookupButton(openType);
            openButton.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
            setResultConverter(b -> b == openType ? list.getSelectionModel().getSelectedItem() : null);
        } else {
            ButtonType renameType = new ButtonType("Перейменувати", ButtonBar.ButtonData.LEFT);
            ButtonType deleteType = new ButtonType("Видалити", ButtonBar.ButtonData.LEFT);
            getDialogPane().getButtonTypes().addAll(renameType, deleteType, closeType);

            renameButton = (Button) getDialogPane().lookupButton(renameType);
            deleteButton = (Button) getDialogPane().lookupButton(deleteType);
            renameButton.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
            deleteButton.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());

            renameButton.addEventFilter(ActionEvent.ACTION, event -> {
                event.consume();
                renameSelected();
            });
            deleteButton.addEventFilter(ActionEvent.ACTION, event -> {
                event.consume();
                deleteSelected();
            });
            setResultConverter(b -> null);
        }

        setOnHidden(e -> closeLoader());
    }

    public void setBeforeProjectDelete(Consumer<UUID> listener) {
        this.beforeProjectDelete = Objects.requireNonNull(listener, "listener");
    }

    public void setOnProjectDeleted(Consumer<UUID> listener) {
        this.onProjectDeleted = Objects.requireNonNull(listener, "listener");
    }

    public void setOnProjectRenamed(Consumer<ProjectDto> listener) {
        this.onProjectRenamed = Objects.requireNonNull(listener, "listener");
    }

    void setInteractions(UiInteractions interactions) {
        this.interactions = Objects.requireNonNull(interactions, "interactions");
    }

    public void reload() {
        List<ProjectSummaryDto> fetched = storage.catalog();
        List<ProjectSummaryDto> projects = fetched == null ? List.of() : fetched;
        int generation = reloadGeneration.incrementAndGet();

        UUID selectedId = Optional.ofNullable(list.getSelectionModel().getSelectedItem())
                .map(ProjectSummaryDto::id)
                .orElse(null);

        Set<UUID> activeIds = new HashSet<>();
        for (ProjectSummaryDto project : projects) {
            if (project != null && project.id() != null) {
                activeIds.add(project.id());
            }
        }
        thumbnailCache.keySet().retainAll(activeIds);

        list.getItems().setAll(projects);
        if (selectedId != null) {
            selectById(selectedId);
        }
        refreshAllCellThumbnails();

        for (ProjectSummaryDto project : projects) {
            if (project != null && project.id() != null && !hasFreshThumbnail(project)) {
                scheduleThumbnailLoad(project.id(), project.updatedAt(), generation);
            }
        }
    }

    public void closeLoader() {
        closed.set(true);
        reloadGeneration.incrementAndGet();
        ExecutorService executor = thumbnailExecutor;
        thumbnailExecutor = null;
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    void renameSelected() {
        ProjectSummaryDto selected = list.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        UUID targetId = selected.id();
        String candidate = selected.name();
        while (true) {
            Optional<String> entered = interactions.promptRename(dialogWindow(), candidate);
            if (entered.isEmpty()) {
                return;
            }
            String trimmed = entered.get().strip();
            if (trimmed.isEmpty()) {
                interactions.showWarning(dialogWindow(), "Назва проєкту не може бути порожньою.");
                continue;
            }
            if (trimmed.length() > Limits.MAX_NAME_LENGTH) {
                candidate = trimmed;
                interactions.showWarning(dialogWindow(),
                        "Назва проєкту не може бути довшою за " + Limits.MAX_NAME_LENGTH + " символів.");
                continue;
            }
            candidate = trimmed;
            try {
                ProjectDto updated = storage.rename(targetId, trimmed);
                if (updated != null) {
                    applyRenamedProject(targetId, updated);
                    onProjectRenamed.accept(updated);
                } else {
                    reloadQuietly();
                }
                return;
            } catch (RemoteException e) {
                if (e.isNameConflict() || e.isInvalidRequest()) {
                    interactions.showError(dialogWindow(), e.getMessage());
                    continue;
                }
                if (e.isNotFound()) {
                    thumbnailCache.remove(targetId);
                    onProjectDeleted.accept(targetId);
                }
                interactions.showError(dialogWindow(), e.getMessage());
                reloadQuietly();
                return;
            } catch (ServerUnavailableException e) {
                interactions.showError(dialogWindow(), e.getMessage());
                reloadQuietly();
                return;
            } catch (RuntimeException e) {
                interactions.showError(dialogWindow(), "Непередбачена помилка: " + e.getMessage());
                reloadQuietly();
                return;
            }
        }
    }

    void deleteSelected() {
        ProjectSummaryDto selected = list.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        UUID targetId = selected.id();
        if (!interactions.confirmDelete(dialogWindow(),
                "Видалити проєкт «" + selected.name() + "» із сервера?\nЦю дію неможливо скасувати.")) {
            return;
        }
        try {
            beforeProjectDelete.accept(targetId);
        } catch (RuntimeException e) {
            interactions.showError(dialogWindow(),
                    "Видалення скасовано. Не вдалося завантажити всі шари відкритого проєкту. " + e.getMessage());
            return;
        } catch (OutOfMemoryError e) {
            interactions.showError(dialogWindow(),
                    "Видалення скасовано. Недостатньо пам’яті для завантаження всіх шарів відкритого проєкту.");
            return;
        }
        try {
            storage.delete(targetId);
            thumbnailCache.remove(targetId);
            list.getItems().removeIf(p -> p != null && targetId.equals(p.id()));
            onProjectDeleted.accept(targetId);
        } catch (RemoteException e) {
            if (e.isNotFound()) {
                thumbnailCache.remove(targetId);
                onProjectDeleted.accept(targetId);
            }
            interactions.showError(dialogWindow(), e.getMessage());
            reloadQuietly();
        } catch (ServerUnavailableException e) {
            interactions.showError(dialogWindow(), e.getMessage());
            reloadQuietly();
        } catch (RuntimeException e) {
            interactions.showError(dialogWindow(), "Непередбачена помилка: " + e.getMessage());
            reloadQuietly();
        }
    }

    ListView<ProjectSummaryDto> getListView() {
        return list;
    }

    Button getOpenButton() {
        return openButton;
    }

    Button getRenameButton() {
        return renameButton;
    }

    Button getDeleteButton() {
        return deleteButton;
    }

    List<? extends ListCell<ProjectSummaryDto>> getRenderedCells() {
        return List.copyOf(cells);
    }

    Image resolvedThumbnailFor(ProjectSummaryDto project) {
        if (project == null || project.id() == null) {
            return PLACEHOLDER_ICON;
        }
        CachedThumbnail cached = thumbnailCache.get(project.id());
        if (cached != null && Objects.equals(cached.updatedAt(), project.updatedAt())) {
            return cached.image();
        }
        return PLACEHOLDER_ICON;
    }

    static Image placeholderIcon() {
        return PLACEHOLDER_ICON;
    }

    private void applyRenamedProject(UUID targetId, ProjectDto updated) {
        CachedThumbnail existingThumb = thumbnailCache.get(targetId);
        if (existingThumb != null) {
            thumbnailCache.put(targetId, new CachedThumbnail(updated.updatedAt(), existingThumb.image()));
        }
        ProjectSummaryDto replacement = new ProjectSummaryDto(
                updated.id(), updated.name(), updated.width(), updated.height(), updated.updatedAt());

        List<ProjectSummaryDto> updatedItems = new ArrayList<>(list.getItems().size());
        boolean replaced = false;
        for (ProjectSummaryDto item : list.getItems()) {
            if (item != null && targetId.equals(item.id())) {
                updatedItems.add(replacement);
                replaced = true;
            } else if (item != null) {
                updatedItems.add(item);
            }
        }
        if (!replaced) {
            updatedItems.add(replacement);
        }
        updatedItems.sort(Comparator.comparing(ProjectSummaryDto::updatedAt).reversed());
        list.getItems().setAll(updatedItems);
        selectById(updated.id());
        refreshAllCellThumbnails();
    }

    private void selectById(UUID projectId) {
        for (int i = 0; i < list.getItems().size(); i++) {
            ProjectSummaryDto item = list.getItems().get(i);
            if (item != null && projectId.equals(item.id())) {
                list.getSelectionModel().select(i);
                return;
            }
        }
    }

    private void reloadQuietly() {
        try {
            reload();
        } catch (RuntimeException ignored) {
            // Основне повідомлення про помилку вже показано користувачу
        }
    }

    private boolean hasFreshThumbnail(ProjectSummaryDto project) {
        CachedThumbnail cached = thumbnailCache.get(project.id());
        return cached != null && Objects.equals(cached.updatedAt(), project.updatedAt());
    }

    private void scheduleThumbnailLoad(UUID projectId, Instant updatedAt, int generation) {
        if (closed.get()) {
            return;
        }
        ensureExecutor().submit(() -> {
            if (closed.get() || reloadGeneration.get() != generation) {
                return;
            }
            Image decoded = null;
            try {
                byte[] png = storage.thumbnail(projectId);
                if (png != null && png.length > 0) {
                    decoded = imageFiles.decodePng(png);
                }
            } catch (RuntimeException ignored) {
                // Табл. 1.16 п. 4а: якщо мініатюру не вдалося отримати, залишається стандартний значок
            }
            Image finalDecoded = decoded;
            runOnFxThread(() -> {
                if (closed.get() || reloadGeneration.get() != generation) {
                    return;
                }
                if (finalDecoded != null) {
                    thumbnailCache.put(projectId, new CachedThumbnail(updatedAt, finalDecoded));
                }
                for (CatalogCell cell : cells) {
                    ProjectSummaryDto item = cell.getItem();
                    if (!cell.isEmpty() && item != null && projectId.equals(item.id())) {
                        cell.applyThumbnail(finalDecoded);
                    }
                }
            });
        });
    }

    private ExecutorService ensureExecutor() {
        if (thumbnailExecutor == null || thumbnailExecutor.isShutdown()) {
            thumbnailExecutor = Executors.newFixedThreadPool(THUMB_THREADS, runnable -> {
                Thread thread = new Thread(runnable, "shufflepix-thumb-" + threadSeq.incrementAndGet());
                thread.setDaemon(true);
                return thread;
            });
        }
        return thumbnailExecutor;
    }

    private void refreshAllCellThumbnails() {
        for (CatalogCell cell : cells) {
            ProjectSummaryDto item = cell.getItem();
            if (!cell.isEmpty() && item != null) {
                CachedThumbnail cached = thumbnailCache.get(item.id());
                Image thumb = cached != null && Objects.equals(cached.updatedAt(), item.updatedAt())
                        ? cached.image()
                        : null;
                cell.applyThumbnail(thumb);
            }
        }
    }

    private Window dialogWindow() {
        if (getDialogPane() != null && getDialogPane().getScene() != null
                && getDialogPane().getScene().getWindow() != null) {
            return getDialogPane().getScene().getWindow();
        }
        return fallbackOwner;
    }

    private static void runOnFxThread(Runnable action) {
        if (Platform.isFxApplicationThread()) {
            action.run();
        } else {
            Platform.runLater(action);
        }
    }

    private static Image createPlaceholderIcon() {
        BufferedImage img = new BufferedImage(THUMB_IMAGE_SIZE, THUMB_IMAGE_SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            g.setColor(new java.awt.Color(0xEE, 0xF1, 0xF5));
            g.fillRect(0, 0, THUMB_IMAGE_SIZE, THUMB_IMAGE_SIZE);

            RoundRectangle2D frame = new RoundRectangle2D.Double(8, 11, 44, 38, 6, 6);
            g.setColor(java.awt.Color.WHITE);
            g.fill(frame);

            Shape previousClip = g.getClip();
            g.setClip(frame);

            g.setColor(new java.awt.Color(0xB8, 0xC2, 0xD0));
            g.fillPolygon(new int[]{8, 25, 42}, new int[]{49, 28, 49}, 3);

            g.setColor(new java.awt.Color(0x94, 0xA0, 0xB2));
            g.fillPolygon(new int[]{24, 39, 52}, new int[]{49, 32, 49}, 3);

            g.setColor(new java.awt.Color(0x9C, 0xA8, 0xBA));
            g.fillOval(15, 17, 9, 9);

            g.setClip(previousClip);

            g.setColor(new java.awt.Color(0x8A, 0x95, 0xA6));
            g.setStroke(new BasicStroke(1.6f));
            g.draw(frame);
        } finally {
            g.dispose();
        }
        return SwingFXUtils.toFXImage(img, null);
    }

    private final class CatalogCell extends ListCell<ProjectSummaryDto> {
        private final ImageView thumbView = new ImageView();
        private final StackPane thumbFrame = new StackPane(thumbView);

        CatalogCell() {
            thumbView.setFitWidth(THUMB_IMAGE_SIZE);
            thumbView.setFitHeight(THUMB_IMAGE_SIZE);
            thumbView.setPreserveRatio(true);
            thumbView.setSmooth(true);

            thumbFrame.setAlignment(Pos.CENTER);
            thumbFrame.setPrefSize(THUMB_BOX_SIZE, THUMB_BOX_SIZE);
            thumbFrame.setMinSize(THUMB_BOX_SIZE, THUMB_BOX_SIZE);
            thumbFrame.setMaxSize(THUMB_BOX_SIZE, THUMB_BOX_SIZE);
            thumbFrame.setStyle("-fx-border-color: #c2c7cf; -fx-border-width: 1px;");

            setAlignment(Pos.CENTER_LEFT);
            setGraphicTextGap(12);

            setOnMouseClicked(event -> {
                if (mode == Mode.OPEN
                        && event.getButton() == MouseButton.PRIMARY
                        && event.getClickCount() == 2
                        && !isEmpty()
                        && getItem() != null) {
                    list.getSelectionModel().select(getItem());
                    if (openButton != null && !openButton.isDisabled()) {
                        openButton.fire();
                    }
                }
            });
        }

        void applyThumbnail(Image loadedThumbnail) {
            if (loadedThumbnail != null) {
                thumbFrame.setBackground(CHECKERBOARD_BG);
                thumbView.setImage(loadedThumbnail);
            } else {
                thumbFrame.setBackground(PLACEHOLDER_BG);
                thumbView.setImage(PLACEHOLDER_ICON);
            }
        }

        @Override
        protected void updateItem(ProjectSummaryDto project, boolean empty) {
            super.updateItem(project, empty);
            if (empty || project == null) {
                setGraphic(null);
                setText(null);
            } else {
                CachedThumbnail cached = thumbnailCache.get(project.id());
                Image thumb = cached != null && Objects.equals(cached.updatedAt(), project.updatedAt())
                        ? cached.image()
                        : null;
                applyThumbnail(thumb);
                setGraphic(thumbFrame);
                setText(project.name() + "\n"
                        + project.width() + "×" + project.height() + "   •   " + DATE.format(project.updatedAt()));
            }
        }
    }
}
