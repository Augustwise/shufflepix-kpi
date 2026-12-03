package com.shufflepix.client.ui;

import com.shufflepix.client.core.Editor;
import com.shufflepix.client.core.effect.Effect;
import com.shufflepix.client.core.history.AddLayerCommand;
import com.shufflepix.client.core.history.ApplyEffectCommand;
import com.shufflepix.client.core.history.ChangeLayerCommand;
import com.shufflepix.client.core.history.MoveLayerCommand;
import com.shufflepix.client.core.history.RemoveEffectCommand;
import com.shufflepix.client.core.history.RemoveLayerCommand;
import com.shufflepix.client.core.image.RasterImage;
import com.shufflepix.client.core.model.Layer;
import com.shufflepix.client.core.model.Project;
import com.shufflepix.client.core.render.LayerCompositor;
import com.shufflepix.client.core.style.Color;
import com.shufflepix.client.core.tool.Tool;
import com.shufflepix.client.core.tool.ToolRegistry;
import com.shufflepix.client.io.ImageFile;
import com.shufflepix.client.io.ImageFileException;
import com.shufflepix.client.io.ImageFileService;
import com.shufflepix.client.io.ImageFormat;
import com.shufflepix.client.remote.ProjectStorage;
import com.shufflepix.client.remote.RemoteException;
import com.shufflepix.client.remote.ServerUnavailableException;
import com.shufflepix.client.ui.dialog.EffectDialog;
import com.shufflepix.client.ui.dialog.NewImageDialog;
import com.shufflepix.client.ui.dialog.ProjectCatalogDialog;
import com.shufflepix.common.api.Limits;
import com.shufflepix.common.dto.ProjectDto;
import com.shufflepix.common.dto.ProjectSummaryDto;
import com.shufflepix.common.image.PixelEffect;
import com.shufflepix.common.image.PixelEffects;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TextField;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.Image;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.ScrollEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import javafx.util.StringConverter;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.Predicate;

public class MainController {
    private static final String LAYER_DRAG_MIME = "application/x-shufflepix-layer-index";
    private static final String DROP_ABOVE_CLASS = "layer-cell-drop-above";
    private static final String DROP_BELOW_CLASS = "layer-cell-drop-below";

    private final Editor editor;
    private final ImageFileService files;
    private final ProjectStorage storage;
    private final LayerCompositor compositor = new LayerCompositor();
    private final ToggleGroup toolGroup = new ToggleGroup();
    private final List<LayerCell> renderedLayerCells = new ArrayList<>();

    @FXML private VBox toolButtons;
    @FXML private Menu effectsMenu;
    @FXML private Spinner<Integer> lineWidthSpinner;
    @FXML private CheckBox fillCheck;
    @FXML private ComboBox<String> fontCombo;
    @FXML private Spinner<Integer> fontSizeSpinner;
    @FXML private BorderPane canvasArea;
    @FXML private ScrollPane canvasScroll;
    @FXML private ListView<Layer> layerList;
    @FXML private Button removeLayerButton;
    @FXML private Label opacityLabel;
    @FXML private Slider opacitySlider;
    @FXML private ListView<String> effectList;
    @FXML private HBox paletteBox;
    @FXML private Label statusLabel;
    @FXML private Label zoomLabel;
    @FXML private Label gridLabel;
    @FXML private CheckMenuItem gridItem;
    @FXML private CheckMenuItem rulersItem;
    @FXML private MenuItem undoItem;
    @FXML private MenuItem redoItem;

    private Stage stage;
    private CanvasView canvasView;
    private boolean refreshing;
    private boolean updatingOpacitySlider;
    private Layer opacityPreviewLayer;
    private double opacityBeforePreview;
    private LayerCell activeRenameCell;
    private Layer draggedLayer;
    private Consumer<String> errorReporter = message -> Dialogs.error(stage, message);
    private Consumer<String> warningReporter = message -> Dialogs.warning(stage, message);
    private Function<String, Optional<String>> projectNamePrompter = initialValue ->
            Dialogs.projectSaveDialog(stage, initialValue).showAndWait();
    private Function<NewImageDialog.Result, Project> newProjectFactory = r ->
            Project.blank(r.width(), r.height(), r.background());

    public MainController(Editor editor, ImageFileService files, ProjectStorage storage) {
        this.editor = editor;
        this.files = files;
        this.storage = storage;
    }

    @FXML
    private void initialize() {
        canvasView = new CanvasView(editor, canvasScroll);
        canvasView.setErrorHandler(this::showError);
        canvasView.setOnHiddenLayer(this::onDrawOnHiddenLayer);
        canvasScroll.setContent(canvasView);
        canvasScroll.addEventFilter(ScrollEvent.SCROLL, this::onCanvasScroll);
        gridItem.selectedProperty().addListener((o, a, visible) -> canvasView.setGridVisible(visible));
        gridLabel.visibleProperty().bind(gridItem.selectedProperty());
        refreshGridLabel();
        initializeRulers();

        paletteBox.getChildren().add(new ColorPalette(editor::setStrokeColor, editor::setFillColor));

        initializeTools();
        initializeEffectsMenu();
        configureIntegerSpinner(lineWidthSpinner, 1, 100, 2, editor::setLineWidth);
        fillCheck.selectedProperty().addListener((o, a, v) -> editor.setFillEnabled(v));
        fontCombo.setItems(FXCollections.observableArrayList(Font.getFamilies()));
        fontCombo.setValue(Editor.DEFAULT_FONT);
        fontCombo.valueProperty().addListener((o, a, v) -> editor.setFontFamily(v));
        configureIntegerSpinner(fontSizeSpinner, 6, 200, 16, editor::setFontSize);

        layerList.setCellFactory(v -> {
            LayerCell cell = new LayerCell();
            renderedLayerCells.add(cell);
            return cell;
        });
        layerList.getSelectionModel().selectedIndexProperty().addListener((o, a, index) -> onLayerSelected(index.intValue()));
        opacitySlider.valueChangingProperty().addListener((o, wasChanging, changing) -> {
            if (refreshing || updatingOpacitySlider) {
                return;
            }
            if (changing) {
                beginOpacityPreview();
            } else {
                commitOpacityPreview();
            }
        });
        opacitySlider.pressedProperty().addListener((o, wasPressed, pressed) -> {
            if (refreshing || updatingOpacitySlider) {
                return;
            }
            if (!pressed && !opacitySlider.isValueChanging() && opacityPreviewLayer != null) {
                commitOpacityPreview();
            }
        });
        opacitySlider.valueProperty().addListener((o, oldVal, newVal) -> {
            if (refreshing || updatingOpacitySlider || newVal == null) {
                return;
            }
            onOpacityValueChanged(newVal.doubleValue());
        });

        editor.addChangeListener(this::refresh);
        refresh();
    }

    private void initializeRulers() {
        Ruler top = new Ruler(Orientation.HORIZONTAL, canvasView);
        Ruler left = new Ruler(Orientation.VERTICAL, canvasView);
        for (Ruler ruler : List.of(top, left)) {
            ruler.visibleProperty().bind(rulersItem.selectedProperty());
            ruler.managedProperty().bind(rulersItem.selectedProperty());
        }
        BorderPane.setMargin(top, new Insets(0, 0, 0, Ruler.WIDTH));
        canvasArea.setTop(top);
        canvasArea.setLeft(left);
    }

    private void initializeTools() {
        for (Tool tool : ToolRegistry.createTools()) {
            ToggleButton button = new ToggleButton(tool.getName());
            button.setUserData(tool.getId());
            button.getProperties().put(Tool.class, tool);
            button.setToggleGroup(toolGroup);
            button.setMaxWidth(Double.MAX_VALUE);
            toolButtons.getChildren().add(button);
        }
        Toggle first = toolGroup.getToggles().getFirst();
        toolGroup.selectToggle(first);
        editor.setTool((Tool) first.getProperties().get(Tool.class));
        toolGroup.selectedToggleProperty().addListener((obs, old, selected) -> onToolSelected(old, selected));
    }

    private void initializeEffectsMenu() {
        for (PixelEffect effect : PixelEffects.registered()) {
            String label = effect.name() + (effect.editableParameters().isEmpty() ? "" : "…");
            MenuItem item = new MenuItem(label);
            item.setUserData(effect.code());
            item.setOnAction(event -> applyEffect(effect));
            effectsMenu.getItems().add(item);
        }
    }

    public void setStage(Stage stage) {
        this.stage = stage;
        refreshTitle();
    }

    @FXML
    void onNewImage() {
        if (!confirmLeavingProject()) {
            return;
        }
        new NewImageDialog(stage).showAndWait().ifPresent(r -> safely(() -> {
            editor.setProject(newProjectFactory.apply(r));
            setZoom(1.0);
        }));
    }

    private void onDrawOnHiddenLayer() {
        Project project = editor.getProject();
        Layer active = project.getActiveLayer();
        if (active.isVisible()) {
            return;
        }
        if (Dialogs.confirm(stage,
                "Малювати на прихованому шарі «" + active.getName() + "» неможливо.\nЗробити його видимим?")) {
            cancelOpacityPreview();
            safely(() -> editor.execute(new ChangeLayerCommand(project, active,
                    active.getName(), true, active.getOpacity())));
        }
    }

    private static void configureIntegerSpinner(Spinner<Integer> spinner, int min, int max,
                                                int initial, IntConsumer onChange) {
        SpinnerValueFactory.IntegerSpinnerValueFactory factory =
                new SpinnerValueFactory.IntegerSpinnerValueFactory(min, max, initial);
        factory.setConverter(new StringConverter<>() {
            @Override
            public String toString(Integer value) {
                return Integer.toString(value == null ? initial : Math.clamp(value, min, max));
            }

            @Override
            public Integer fromString(String text) {
                int fallback = factory.getValue() != null ? factory.getValue() : initial;
                int resolved = parseClampedInt(text, min, max, fallback);
                String formatted = Integer.toString(resolved);
                if (!formatted.equals(text)) {
                    spinner.getEditor().setText(formatted);
                }
                return resolved;
            }
        });
        spinner.setValueFactory(factory);
        spinner.valueProperty().addListener((o, oldVal, newVal) -> {
            if (newVal != null) {
                onChange.accept(newVal);
            }
        });
    }

    private static int parseClampedInt(String text, int min, int max, int fallback) {
        if (text == null) {
            return fallback;
        }
        String trimmed = text.strip();
        if (trimmed.isEmpty()) {
            return fallback;
        }
        try {
            long parsed = Long.parseLong(trimmed);
            if (parsed < min) {
                return min;
            }
            if (parsed > max) {
                return max;
            }
            return (int) parsed;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    @FXML
    private void onOpenFile() {
        if (!confirmLeavingProject()) {
            return;
        }
        FileChooser chooser = openImageChooser();
        File file = chooser.showOpenDialog(stage);
        if (file == null) {
            return;
        }
        safely(() -> {
            Image image = files.read(ImageFile.of(file.toPath()));
            editor.setProject(Project.fromImage(file.getName(), RasterImage.of(image)));
            setZoom(1.0);
            setStatus("Відкрито " + file.getName());
        });
    }

    @FXML
    private void onExport() {
        canvasView.commitTextInput();
        exportImage();
    }

    private boolean exportImage() {
        Project project = editor.getProject();
        if (!compositor.hasVisibleLayers(project)
                && !Dialogs.confirm(stage, "Усі шари приховані - підсумкове зображення буде порожнім. Продовжити?")) {
            return false;
        }
        FileChooser chooser = saveImageChooser(project.getName());
        Path targetPath;
        while (true) {
            File file = chooser.showSaveDialog(stage);
            if (file == null) {
                return false;
            }
            Path selected = file.toPath();
            Path resolved = resolveExportPath(selected, chooser.getSelectedExtensionFilter());
            if (!resolved.equals(selected) && Files.exists(resolved)
                    && !Dialogs.confirm(stage, "Файл «" + resolved.getFileName() + "» уже існує. Перезаписати його?")) {
                if (resolved.getParent() != null && Files.isDirectory(resolved.getParent())) {
                    chooser.setInitialDirectory(resolved.getParent().toFile());
                }
                continue;
            }
            targetPath = resolved;
            break;
        }
        try {
            ImageFile target = ImageFile.of(targetPath);
            Color background = target.format().supportsAlpha()
                    ? Color.TRANSPARENT
                    : ImageFileService.opaqueBackground(project.getBackgroundColor());
            files.write(compositor.compose(project, background), target, background);
            setStatus("Зображення «" + target.path().getFileName() + "» експортовано");
            return true;
        } catch (OutOfMemoryError e) {
            showErrorMessage("Недостатньо оперативної пам'яті для виконання операції.");
        } catch (RuntimeException e) {
            showError(e);
        }
        return false;
    }

    @FXML
    private void onExit() {
        stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
    }

    @FXML
    private void onUndo() {
        cancelOpacityPreview();
        safely(editor::undo);
    }

    @FXML
    private void onRedo() {
        cancelOpacityPreview();
        safely(editor::redo);
    }

    private void onCanvasScroll(ScrollEvent event) {
        if (!event.isControlDown() || event.getDeltaY() == 0) {
            return;
        }
        if (event.getDeltaY() > 0) {
            onZoomIn();
        } else {
            onZoomOut();
        }
        event.consume();
    }

    @FXML
    private void onZoomIn() {
        setZoom(canvasView.getZoom() * 1.25);
    }

    @FXML
    private void onZoomOut() {
        setZoom(canvasView.getZoom() / 1.25);
    }

    @FXML
    private void onZoomReset() {
        setZoom(1.0);
    }

    private void applyEffect(PixelEffect effect) {
        Project project = editor.getProject();
        Layer layer = project.getActiveLayer();
        safely(() -> {
            Optional<Map<String, Object>> parameters = effect.editableParameters().isEmpty()
                    ? Optional.of(effect.defaultParameters())
                    : new EffectDialog<Map<String, Object>>(stage, effect, layer.getRendered().getImage(), Function.identity())
                            .showAndWait();
            parameters.ifPresent(values -> editor.execute(new ApplyEffectCommand(project, layer, effect.code(), values)));
        });
    }

    @FXML
    private void onSaveToServer() {
        canvasView.commitTextInput();
        saveToServer();
    }

    boolean saveToServer() {
        Project project = editor.getProject();
        try {
            if (project.getServerId() == null) {
                return saveNewProjectFlow(project, project.getName());
            }
            storage.save(project);
            setStatus("Проєкт «" + project.getName() + "» збережено");
            return true;
        } catch (ServerUnavailableException e) {
            return offerExportOnServerUnavailable();
        } catch (RemoteException e) {
            if (e.isVersionConflict()) {
                if (Dialogs.confirm(stage, e.getMessage() + "\n\nЗберегти вашу версію як новий проєкт?")) {
                    return saveNewProjectFlow(project, project.getName() + " (копія)");
                }
            } else if (e.isNotFound()) {
                project.detachFromServer();
                project.markDirty();
                if (Dialogs.confirm(stage, "Цей проєкт було видалено.\nЗберегти його як новий проєкт?")) {
                    return saveNewProjectFlow(project, project.getName());
                }
            } else {
                showError(e);
            }
        } catch (RuntimeException e) {
            showError(e);
        } finally {
            refresh();
        }
        return false;
    }

    private boolean saveNewProjectFlow(Project project, String suggestedName) {
        String candidate = suggestedName;
        while (true) {
            var entered = promptProjectName(candidate);
            if (entered.isEmpty()) {
                return false;
            }
            candidate = entered.get();
            try {
                storage.saveAsNew(project, candidate);
                setStatus("Проєкт «" + project.getName() + "» збережено");
                return true;
            } catch (ServerUnavailableException e) {
                return offerExportOnServerUnavailable();
            } catch (RuntimeException e) {
                if (e instanceof RemoteException remote && remote.isNameConflict()) {
                    Dialogs.error(stage, e.getMessage());
                    continue;
                }
                showError(e);
                return false;
            }
        }
    }

    private Optional<String> promptProjectName(String initialValue) {
        String candidate = initialValue;
        while (true) {
            var result = projectNamePrompter.apply(candidate);
            if (result.isEmpty()) {
                return Optional.empty();
            }
            String trimmed = result.get().strip();
            if (trimmed.isEmpty()) {
                warningReporter.accept("Назва проєкту не може бути порожньою.");
                continue;
            }
            if (trimmed.length() > Limits.MAX_NAME_LENGTH) {
                candidate = trimmed;
                warningReporter.accept("Назва проєкту не може бути довшою за " + Limits.MAX_NAME_LENGTH + " символів.");
                continue;
            }
            return Optional.of(trimmed);
        }
    }

    private boolean offerExportOnServerUnavailable() {
        return Dialogs.confirm(stage, "Не вдалося зберегти проєкт. Перевірте з’єднання та спробуйте ще раз."
                + "\n\nЕкспортувати зображення у файл?")
                && exportImage();
    }

    @FXML
    private void onOpenFromServer() {
        if (!confirmLeavingProject()) {
            return;
        }
        while (true) {
            ProjectCatalogDialog dialog = new ProjectCatalogDialog(stage, storage, ProjectCatalogDialog.Mode.OPEN);
            Optional<UUID> selected;
            try {
                if (!loadCatalogWithRetry(dialog)) {
                    return;
                }
                selected = dialog.showAndWait().map(ProjectSummaryDto::id);
            } finally {
                dialog.closeLoader();
            }
            if (selected.isEmpty()) {
                return;
            }
            UUID projectId = selected.get();
            try {
                Project opened = storage.open(projectId);
                for (Layer layer : opened.getLayers()) {
                    if (layer.isVisible()) {
                        layer.getRendered().getImage();
                    }
                }
                editor.setProject(opened);
                setZoom(1.0);
                setStatus("Відкрито проєкт «" + opened.getName() + "»");
                refresh();
                return;
            } catch (RemoteException e) {
                if (e.isNotFound()) {
                    onServerProjectDeleted(projectId);
                    Dialogs.warning(stage, "Проєкт не знайдено. Список проєктів буде оновлено.");
                    continue;
                }
                if (e.isVersionConflict()) {
                    Dialogs.warning(stage, "Проєкт змінився під час відкриття. Виберіть його оновлену версію в каталозі.");
                    continue;
                }
                showError(e);
                return;
            } catch (RuntimeException e) {
                showError(e);
                return;
            }
        }
    }

    @FXML
    private void onManageProjects() {
        ProjectCatalogDialog dialog = new ProjectCatalogDialog(stage, storage, ProjectCatalogDialog.Mode.MANAGE);
        dialog.setBeforeProjectDelete(this::preloadLayersIfOpenProject);
        dialog.setOnProjectDeleted(this::onServerProjectDeleted);
        dialog.setOnProjectRenamed(this::onServerProjectRenamed);
        try {
            if (!loadCatalogWithRetry(dialog)) {
                return;
            }
            dialog.showAndWait();
        } finally {
            dialog.closeLoader();
        }
    }

    private boolean loadCatalogWithRetry(ProjectCatalogDialog dialog) {
        return loadCatalogWithRetry(dialog, msg -> Dialogs.retry(stage, msg), this::showError);
    }

    public static boolean loadCatalogWithRetry(ProjectCatalogDialog dialog,
                                               Predicate<String> retryPrompt,
                                               Consumer<RuntimeException> errorHandler) {
        while (true) {
            try {
                dialog.reload();
                return true;
            } catch (ServerUnavailableException e) {
                if (!retryPrompt.test(e.getMessage())) {
                    return false;
                }
            } catch (RuntimeException e) {
                errorHandler.accept(e);
                return false;
            }
        }
    }

    public void preloadLayersIfOpenProject(UUID projectId) {
        Project current = editor.getProject();
        if (projectId != null && projectId.equals(current.getServerId())) {
            for (Layer layer : current.getLayers()) {
                layer.getContent().getImage();
            }
        }
    }

    public void onServerProjectDeleted(UUID projectId) {
        Project current = editor.getProject();
        if (projectId != null && projectId.equals(current.getServerId())) {
            current.detachFromServer();
            current.markDirty();
            if (statusLabel != null) {
                setStatus("Проєкт «" + current.getName() + "» видалено. Він залишається відкритим у редакторі");
            }
            if (layerList != null) {
                refresh();
            } else {
                refreshTitle();
            }
        }
    }

    public void onServerProjectRenamed(ProjectDto updated) {
        if (updated == null || updated.id() == null) {
            return;
        }
        Project current = editor.getProject();
        if (updated.id().equals(current.getServerId())) {
            current.syncRenamed(updated.name(), updated.version());
            if (statusLabel != null) {
                setStatus("Проєкт перейменовано на «" + updated.name() + "»");
            }
            if (layerList != null) {
                refresh();
            } else {
                refreshTitle();
            }
        }
    }

    @FXML
    private void onAddLayer() {
        Project project = editor.getProject();
        safely(() -> editor.execute(AddLayerCommand.newLayer(project, "Шар " + (project.getLayers().size() + 1))));
    }

    @FXML
    private void onRemoveLayer() {
        removeLayer(editor.getProject().getActiveLayer());
    }

    @FXML
    private void onDuplicateLayer() {
        duplicateLayer(editor.getProject().getActiveLayer());
    }

    @FXML
    private void onLayerUp() {
        int i = editor.getProject().getActiveIndex();
        moveLayer(i, i + 1);
    }

    @FXML
    private void onLayerDown() {
        int i = editor.getProject().getActiveIndex();
        moveLayer(i, i - 1);
    }

    void removeLayer(Layer layer) {
        if (layer == null) {
            return;
        }
        cancelOpacityPreview();
        Project project = editor.getProject();
        if (project.getLayers().size() <= 1) {
            return;
        }
        int index = project.indexOf(layer);
        if (index >= 0) {
            safely(() -> editor.execute(new RemoveLayerCommand(project, index)));
        }
    }

    void duplicateLayer(Layer layer) {
        if (layer == null) {
            return;
        }
        cancelOpacityPreview();
        Project project = editor.getProject();
        int index = project.indexOf(layer);
        if (index < 0) {
            return;
        }
        try {
            AddLayerCommand command = AddLayerCommand.duplicateLayer(project, index);
            Layer copy = command.getLayer();
            if (copy.isVisible() && !copy.getEffects().isEmpty()) {
                copy.getRendered().getImage();
            }
            editor.execute(command);
        } catch (OutOfMemoryError e) {
            showErrorMessage("Недостатньо оперативної пам'яті для створення копії шару «" + layer.getName() + "».");
        } catch (RuntimeException e) {
            showError(e);
        }
        refresh();
    }

    void renameLayer(Layer layer, String newName) {
        if (layer == null) {
            return;
        }
        Project project = editor.getProject();
        if (project.indexOf(layer) < 0) {
            return;
        }
        String trimmed = newName == null ? "" : newName.strip();
        if (trimmed.isEmpty()) {
            setStatus("Назва шару не може бути порожньою");
            return;
        }
        if (trimmed.length() > Limits.MAX_NAME_LENGTH) {
            warningReporter.accept("Назва шару не може бути довшою за " + Limits.MAX_NAME_LENGTH + " символів.");
            return;
        }
        if (trimmed.equals(layer.getName())) {
            return;
        }
        cancelOpacityPreview();
        safely(() -> editor.execute(new ChangeLayerCommand(project, layer,
                trimmed, layer.isVisible(), layer.getOpacity())));
    }

    void moveLayer(int fromModelIndex, int toModelIndex) {
        Project project = editor.getProject();
        int size = project.getLayers().size();
        if (fromModelIndex < 0 || fromModelIndex >= size
                || toModelIndex < 0 || toModelIndex >= size
                || fromModelIndex == toModelIndex) {
            return;
        }
        cancelOpacityPreview();
        safely(() -> editor.execute(new MoveLayerCommand(project, fromModelIndex, toModelIndex)));
    }

    @FXML
    private void onRemoveEffect() {
        int index = effectList.getSelectionModel().getSelectedIndex();
        if (index < 0) {
            return;
        }
        Project project = editor.getProject();
        safely(() -> editor.execute(new RemoveEffectCommand(project, project.getActiveLayer(), index)));
    }

    private void onLayerSelected(int viewIndex) {
        if (refreshing || viewIndex < 0) {
            return;
        }
        cancelOpacityPreview();
        Project project = editor.getProject();
        project.setActiveIndex(project.getLayers().size() - 1 - viewIndex);
        refreshLayerDetails();
    }

    private void beginOpacityPreview() {
        if (opacityPreviewLayer == null) {
            Layer active = editor.getProject().getActiveLayer();
            opacityPreviewLayer = active;
            opacityBeforePreview = active.getOpacity();
        }
    }

    private void onOpacityValueChanged(double sliderValue) {
        double opacity = clampOpacity(sliderValue / 100.0);
        if (opacitySlider.isValueChanging() || opacitySlider.isPressed()) {
            beginOpacityPreview();
            if (opacityPreviewLayer != null) {
                opacityPreviewLayer.setOpacity(opacity);
                updateOpacityLabel(opacity);
                canvasView.redraw();
            }
            return;
        }
        if (opacityPreviewLayer != null) {
            commitOpacityPreview();
            return;
        }
        Project project = editor.getProject();
        Layer layer = project.getActiveLayer();
        if (Math.abs(opacity - layer.getOpacity()) > 1e-9) {
            safely(() -> editor.execute(new ChangeLayerCommand(project, layer,
                    layer.getName(), layer.isVisible(), opacity)));
        }
    }

    private void commitOpacityPreview() {
        Layer layer = opacityPreviewLayer;
        if (layer == null) {
            return;
        }
        double startOpacity = opacityBeforePreview;
        opacityPreviewLayer = null;

        Project project = editor.getProject();
        if (project.indexOf(layer) < 0) {
            return;
        }
        double targetOpacity = clampOpacity(opacitySlider.getValue() / 100.0);
        layer.setOpacity(startOpacity);
        if (Math.abs(targetOpacity - startOpacity) > 1e-9) {
            safely(() -> editor.execute(new ChangeLayerCommand(project, layer,
                    layer.getName(), layer.isVisible(), targetOpacity)));
        } else {
            updateOpacityLabel(startOpacity);
            canvasView.redraw();
        }
    }

    private void cancelOpacityPreview() {
        Layer layer = opacityPreviewLayer;
        if (layer != null) {
            opacityPreviewLayer = null;
            layer.setOpacity(opacityBeforePreview);
        }
    }

    private static double clampOpacity(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    private void updateOpacityLabel(double opacity) {
        if (opacityLabel != null) {
            opacityLabel.setText("Непрозорість: " + Math.round(clampOpacity(opacity) * 100.0) + " %");
        }
    }

    private void onToolSelected(Toggle old, Toggle selected) {
        if (selected == null) {
            toolGroup.selectToggle(old);
            return;
        }
        canvasView.commitTextInput();
        Tool tool = (Tool) selected.getProperties().get(Tool.class);
        editor.setTool(tool);
        setStatus("Інструмент: " + tool.getName());
    }

    public void cancelTool() {
        canvasView.cancelTextInput();
        if (activeRenameCell != null) {
            activeRenameCell.cancelRename();
        }
        editor.getTool().onCancel(editor);
    }

    public boolean confirmLeavingProject() {
        canvasView.commitTextInput();
        if (!editor.getProject().isDirty()) {
            return true;
        }
        return switch (Dialogs.confirmUnsavedChanges(stage)) {
            case SAVE_TO_SERVER -> saveToServer();
            case EXPORT -> exportImage();
            case DISCARD -> true;
            case CANCEL -> false;
        };
    }

    private void refresh() {
        cancelOpacityPreview();
        refreshing = true;
        try {
            Project project = editor.getProject();
            List<Layer> topFirst = new ArrayList<>(project.getLayers());
            Collections.reverse(topFirst);
            layerList.getItems().setAll(topFirst);
            layerList.getSelectionModel().select(topFirst.size() - 1 - project.getActiveIndex());
            layerList.refresh();
            removeLayerButton.setDisable(project.getLayers().size() == 1);
            refreshLayerDetails();

            undoItem.setDisable(!editor.getHistory().canUndo());
            redoItem.setDisable(!editor.getHistory().canRedo());
            undoItem.setText(editor.getHistory().nextUndoName().map(n -> "Скасувати: " + n).orElse("Скасувати"));
            redoItem.setText(editor.getHistory().nextRedoName().map(n -> "Повторити: " + n).orElse("Повторити"));
            refreshTitle();
        } finally {
            refreshing = false;
        }
        canvasView.redraw();
    }

    private void refreshLayerDetails() {
        Layer layer = editor.getProject().getActiveLayer();
        updatingOpacitySlider = true;
        try {
            opacitySlider.setValue(layer.getOpacity() * 100.0);
            updateOpacityLabel(layer.getOpacity());
        } finally {
            updatingOpacitySlider = false;
        }
        effectList.getItems().setAll(layer.getEffects().stream().map(Effect::getDisplayName).toList());
    }

    private void refreshTitle() {
        if (stage != null) {
            Project p = editor.getProject();
            stage.setTitle((p.isDirty() ? "*" : "") + p.getName() + " - ShufflePix");
        }
    }

    void setZoom(double zoom) {
        canvasView.setZoom(zoom);
        if (zoomLabel != null) {
            zoomLabel.setText(Math.round(canvasView.getZoom() * 100) + " %");
        }
        refreshGridLabel();
    }

    private void refreshGridLabel() {
        gridLabel.setText("Сітка: " + canvasView.getGridStep() + " пікселів");
    }

    private void setStatus(String text) {
        if (statusLabel != null) {
            statusLabel.setText(text);
        }
    }

    private void safely(Runnable action) {
        try {
            action.run();
        } catch (OutOfMemoryError e) {
            showErrorMessage("Недостатньо оперативної пам'яті для виконання операції.");
        } catch (RuntimeException e) {
            showError(e);
        }
        refresh();
    }

    private void showError(RuntimeException e) {
        String message;
        if (e instanceof ServerUnavailableException || e instanceof RemoteException || e instanceof ImageFileException) {
            message = e.getMessage();
        } else if (e instanceof UnsupportedOperationException) {
            message = "Ще не реалізовано: " + e.getMessage();
        } else {
            message = "Непередбачена помилка: " + e;
        }
        showErrorMessage(message);
    }

    private void showErrorMessage(String message) {
        errorReporter.accept(message);
    }

    void setErrorReporter(Consumer<String> errorReporter) {
        this.errorReporter = Objects.requireNonNull(errorReporter, "errorReporter");
    }

    void setWarningReporter(Consumer<String> warningReporter) {
        this.warningReporter = Objects.requireNonNull(warningReporter, "warningReporter");
    }

    void setProjectNamePrompter(Function<String, Optional<String>> projectNamePrompter) {
        this.projectNamePrompter = Objects.requireNonNull(projectNamePrompter, "projectNamePrompter");
    }

    void setNewProjectFactory(Function<NewImageDialog.Result, Project> newProjectFactory) {
        this.newProjectFactory = Objects.requireNonNull(newProjectFactory, "newProjectFactory");
    }

    Spinner<Integer> getLineWidthSpinner() {
        return lineWidthSpinner;
    }

    Spinner<Integer> getFontSizeSpinner() {
        return fontSizeSpinner;
    }

    Label getZoomLabel() {
        return zoomLabel;
    }

    Label getGridLabel() {
        return gridLabel;
    }

    CheckMenuItem getGridItem() {
        return gridItem;
    }

    CheckMenuItem getRulersItem() {
        return rulersItem;
    }

    BorderPane getCanvasArea() {
        return canvasArea;
    }

    ListView<Layer> getLayerList() {
        return layerList;
    }

    Slider getOpacitySlider() {
        return opacitySlider;
    }

    Label getOpacityLabel() {
        return opacityLabel;
    }

    CanvasView getCanvasView() {
        return canvasView;
    }

    Button getRemoveLayerButton() {
        return removeLayerButton;
    }

    List<LayerCell> getRenderedLayerCells() {
        return Collections.unmodifiableList(renderedLayerCells);
    }

    private static DataFormat layerDragFormat() {
        DataFormat existing = DataFormat.lookupMimeType(LAYER_DRAG_MIME);
        return existing != null ? existing : new DataFormat(LAYER_DRAG_MIME);
    }

    static int parseDraggedLayerIndex(Object raw) {
        if (raw instanceof Integer index) {
            return index >= 0 ? index : -1;
        }
        String text = null;
        if (raw instanceof String s) {
            text = s;
        } else if (raw instanceof ByteBuffer buffer) {
            ByteBuffer view = buffer.duplicate();
            byte[] bytes = new byte[view.remaining()];
            view.get(bytes);
            text = new String(bytes, StandardCharsets.UTF_8);
        }
        if (text == null) {
            return -1;
        }
        try {
            int parsed = Integer.parseInt(text.strip());
            return parsed >= 0 ? parsed : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private int resolveDraggedModelIndex(Dragboard db) {
        if (draggedLayer != null) {
            return editor.getProject().indexOf(draggedLayer);
        }
        DataFormat dragFormat = layerDragFormat();
        if (db == null || !db.hasContent(dragFormat)) {
            return -1;
        }
        return parseDraggedLayerIndex(db.getContent(dragFormat));
    }

    private static boolean isDescendantOf(Object target, Node ancestor) {
        if (!(target instanceof Node node)) {
            return false;
        }
        for (Node current = node; current != null; current = current.getParent()) {
            if (current == ancestor) {
                return true;
            }
        }
        return false;
    }

    private static FileChooser openImageChooser() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Відкрити зображення");
        List<String> allExtensions = new ArrayList<>();
        for (ImageFormat format : ImageFormat.values()) {
            for (String ext : format.getExtensions()) {
                allExtensions.add("*." + ext);
            }
        }
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Зображення (BMP, PNG, JPG)", allExtensions));
        for (ImageFormat format : ImageFormat.values()) {
            chooser.getExtensionFilters().add(extensionFilter(format));
        }
        return chooser;
    }

    private static FileChooser saveImageChooser(String projectName) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Експортувати зображення");
        chooser.setInitialFileName(suggestBaseName(projectName));
        for (ImageFormat format : List.of(ImageFormat.PNG, ImageFormat.JPG, ImageFormat.BMP)) {
            chooser.getExtensionFilters().add(extensionFilter(format));
        }
        return chooser;
    }

    private static FileChooser.ExtensionFilter extensionFilter(ImageFormat format) {
        return new FileChooser.ExtensionFilter(format.getDisplayName(),
                format.getExtensions().stream().map(ext -> "*." + ext).toList());
    }

    static Path resolveExportPath(Path path, FileChooser.ExtensionFilter selectedFilter) {
        Path fileNamePath = path.getFileName();
        if (fileNamePath == null) {
            return path;
        }
        if (ImageFormat.fromPath(path).isPresent()) {
            return path;
        }
        String fileName = fileNamePath.toString();
        ImageFormat format = formatFromFilter(selectedFilter);
        return path.resolveSibling(fileName + "." + format.getExtensions().get(0));
    }

    private static ImageFormat formatFromFilter(FileChooser.ExtensionFilter filter) {
        if (filter != null) {
            for (ImageFormat format : ImageFormat.values()) {
                if (format.getDisplayName().equals(filter.getDescription())) {
                    return format;
                }
            }
        }
        return ImageFormat.PNG;
    }

    private static String suggestBaseName(String projectName) {
        if (projectName == null || projectName.isBlank()) {
            return "image";
        }
        String base = projectName.strip();
        String lower = base.toLowerCase(Locale.ROOT);
        for (ImageFormat format : ImageFormat.values()) {
            for (String ext : format.getExtensions()) {
                String suffix = "." + ext;
                if (lower.endsWith(suffix) && base.length() > suffix.length()) {
                    base = base.substring(0, base.length() - suffix.length());
                    break;
                }
            }
        }
        base = base.replaceAll("[\\\\/:*?\"<>|]", "_").strip();
        return base.isEmpty() ? "image" : base;
    }

    final class LayerCell extends ListCell<Layer> {
        private final CheckBox visible = new CheckBox();
        private final Label nameLabel = new Label();
        private final TextField nameField = new TextField();
        private final HBox row = new HBox(6, visible, nameLabel);
        private final MenuItem duplicateItem = new MenuItem("Дублювати шар");
        private final MenuItem renameItem = new MenuItem("Перейменувати");
        private final MenuItem deleteItem = new MenuItem("Видалити");
        private final ContextMenu contextMenu = new ContextMenu(duplicateItem, renameItem, deleteItem);
        private boolean renaming;

        LayerCell() {
            visible.setOnAction(e -> {
                Layer layer = getItem();
                if (layer != null && !refreshing) {
                    safely(() -> editor.execute(new ChangeLayerCommand(editor.getProject(), layer,
                            layer.getName(), visible.isSelected(), layer.getOpacity())));
                }
            });

            row.setAlignment(Pos.CENTER_LEFT);
            nameLabel.getStyleClass().add("layer-name-label");
            nameLabel.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(nameLabel, Priority.ALWAYS);

            nameField.getStyleClass().add("layer-rename-field");
            nameField.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(nameField, Priority.ALWAYS);
            nameField.setOnAction(e -> {
                commitRename();
                e.consume();
            });
            nameField.setOnKeyPressed(e -> {
                if (e.getCode() == KeyCode.ESCAPE) {
                    cancelRename();
                    e.consume();
                }
            });
            nameField.focusedProperty().addListener((obs, wasFocused, nowFocused) -> {
                if (wasFocused && !nowFocused && renaming) {
                    cancelRename();
                }
            });

            setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY
                        && e.getClickCount() == 2
                        && !isEmpty()
                        && getItem() != null
                        && !renaming
                        && !isDescendantOf(e.getTarget(), visible)) {
                    startRename();
                    e.consume();
                }
            });

            duplicateItem.setOnAction(e -> duplicateLayer(getItem()));
            renameItem.setOnAction(e -> startRename());
            deleteItem.setOnAction(e -> removeLayer(getItem()));
            contextMenu.setOnShowing(e -> {
                if (!isEmpty() && getItem() != null) {
                    layerList.getSelectionModel().select(getIndex());
                    deleteItem.setDisable(editor.getProject().getLayers().size() <= 1);
                }
            });

            setupDragAndDrop();
        }

        private void setupDragAndDrop() {
            setOnDragDetected(e -> {
                Layer layer = getItem();
                if (isEmpty() || layer == null || renaming || isDescendantOf(e.getTarget(), visible)) {
                    return;
                }
                Project project = editor.getProject();
                if (project.getLayers().size() <= 1) {
                    return;
                }
                int fromModelIndex = project.indexOf(layer);
                if (fromModelIndex < 0) {
                    return;
                }
                draggedLayer = layer;
                Dragboard db = startDragAndDrop(TransferMode.MOVE);
                ClipboardContent content = new ClipboardContent();
                content.put(layerDragFormat(), Integer.toString(fromModelIndex));
                db.setContent(content);
                if (getScene() != null) {
                    db.setDragView(snapshot(null, null), e.getX(), e.getY());
                }
                e.consume();
            });

            setOnDragOver(e -> {
                Dragboard db = e.getDragboard();
                if (!db.hasContent(layerDragFormat())) {
                    return;
                }
                int fromModelIndex = resolveDraggedModelIndex(db);
                int targetModelIndex = resolveDropTargetModelIndex();
                clearDropHighlight();
                if (fromModelIndex >= 0 && targetModelIndex >= 0 && targetModelIndex != fromModelIndex) {
                    e.acceptTransferModes(TransferMode.MOVE);
                    if (isEmpty()) {
                        if (getIndex() == editor.getProject().getLayers().size()) {
                            getStyleClass().add(DROP_ABOVE_CLASS);
                        }
                    } else if (fromModelIndex < targetModelIndex) {
                        getStyleClass().add(DROP_ABOVE_CLASS);
                    } else {
                        getStyleClass().add(DROP_BELOW_CLASS);
                    }
                }
                e.consume();
            });

            setOnDragExited(e -> clearDropHighlight());

            setOnDragDropped(e -> {
                clearDropHighlight();
                Dragboard db = e.getDragboard();
                boolean success = false;
                if (db.hasContent(layerDragFormat())) {
                    int fromModelIndex = resolveDraggedModelIndex(db);
                    int targetModelIndex = resolveDropTargetModelIndex();
                    draggedLayer = null;
                    if (fromModelIndex >= 0 && targetModelIndex >= 0 && targetModelIndex != fromModelIndex) {
                        moveLayer(fromModelIndex, targetModelIndex);
                        success = true;
                    }
                }
                e.setDropCompleted(success);
                e.consume();
            });

            setOnDragDone(e -> {
                draggedLayer = null;
                clearDropHighlight();
                e.consume();
            });
        }

        private int resolveDropTargetModelIndex() {
            Project project = editor.getProject();
            if (!isEmpty() && getItem() != null) {
                return project.indexOf(getItem());
            }
            return project.getLayers().size() > 1 ? 0 : -1;
        }

        private void clearDropHighlight() {
            getStyleClass().removeAll(DROP_ABOVE_CLASS, DROP_BELOW_CLASS);
        }

        void startRename() {
            Layer layer = getItem();
            if (isEmpty() || layer == null || renaming) {
                return;
            }
            if (activeRenameCell != null && activeRenameCell != this) {
                activeRenameCell.cancelRename();
            }
            renaming = true;
            activeRenameCell = this;
            nameField.setText(layer.getName());
            row.getChildren().setAll(visible, nameField);
            nameField.requestFocus();
            nameField.selectAll();
            Platform.runLater(() -> {
                if (renaming) {
                    nameField.requestFocus();
                    nameField.selectAll();
                }
            });
        }

        void commitRename() {
            if (!renaming) {
                return;
            }
            Layer layer = getItem();
            String entered = nameField.getText();
            stopRenameUi();
            if (layer != null) {
                renameLayer(layer, entered);
            }
        }

        void cancelRename() {
            if (!renaming) {
                return;
            }
            stopRenameUi();
        }

        private void stopRenameUi() {
            renaming = false;
            if (activeRenameCell == this) {
                activeRenameCell = null;
            }
            Layer layer = getItem();
            nameLabel.setText(layer == null ? "" : layer.getName());
            row.getChildren().setAll(visible, nameLabel);
        }

        boolean isRenaming() {
            return renaming;
        }

        Label getNameLabel() {
            return nameLabel;
        }

        TextField getNameField() {
            return nameField;
        }

        CheckBox getVisibilityCheckBox() {
            return visible;
        }

        ContextMenu getLayerContextMenu() {
            return contextMenu;
        }

        MenuItem getDuplicateMenuItem() {
            return duplicateItem;
        }

        MenuItem getRenameMenuItem() {
            return renameItem;
        }

        MenuItem getDeleteMenuItem() {
            return deleteItem;
        }

        @Override
        protected void updateItem(Layer layer, boolean empty) {
            super.updateItem(layer, empty);
            clearDropHighlight();
            if (renaming) {
                stopRenameUi();
            }
            if (empty || layer == null) {
                setGraphic(null);
                setText(null);
                setContextMenu(null);
            } else {
                visible.setSelected(layer.isVisible());
                nameLabel.setText(layer.getName());
                if (row.getChildren().size() != 2 || row.getChildren().get(1) != nameLabel) {
                    row.getChildren().setAll(visible, nameLabel);
                }
                deleteItem.setDisable(editor.getProject().getLayers().size() <= 1);
                setGraphic(row);
                setText(null);
                setContextMenu(contextMenu);
            }
        }
    }
}
