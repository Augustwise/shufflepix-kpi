package com.shufflepix.client.ui;

import com.shufflepix.client.core.Editor;
import com.shufflepix.client.core.image.RasterImage;
import com.shufflepix.client.core.model.Layer;
import com.shufflepix.client.core.model.Project;
import com.shufflepix.client.core.style.Color;
import com.shufflepix.client.io.ImageFileService;
import com.shufflepix.client.remote.RemoteImageProxy;
import com.shufflepix.client.remote.ServerApiClient;
import com.shufflepix.client.remote.ServerUnavailableException;
import com.shufflepix.common.api.Limits;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Slider;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MainControllerLayersTest {
    private static final Color RED = new Color(255, 0, 0, 255);
    private static final Color BLUE = new Color(0, 0, 255, 255);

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
    void doubleClickRenameCommitsViaChangeLayerCommandSupportsUndoRedoAndRejectsBlankOrEscape() throws Exception {
        onFx(() -> {
            Fixture fixture = createFixture();
            Project project = fixture.editor.getProject();
            Layer background = project.getActiveLayer();
            assertEquals("Фон", background.getName());

            MainController.LayerCell cell = findCell(fixture.controller, background);
            assertNotNull(cell, "Комірка шару повинна бути відрендерена");
            assertEquals("Фон", cell.getNameLabel().getText());

            // 1) Double-click on visibility checkbox must NOT start inline rename
            cell.getVisibilityCheckBox().fireEvent(doubleClickEvent());
            assertFalse(cell.isRenaming(), "Подвійний клік на прапорці видимості не повинен запускати перейменування");

            // 2) Double-click on layer name enters inline rename
            cell.getNameLabel().fireEvent(doubleClickEvent());
            assertTrue(cell.isRenaming(), "Подвійний клік на назві шару має відкрити поле редагування");
            assertEquals("Фон", cell.getNameField().getText());

            // 3) Blank name + Enter is rejected and preserves previous name without history entry
            cell.getNameField().setText("    ");
            cell.getNameField().fireEvent(new ActionEvent());
            assertFalse(cell.isRenaming());
            assertEquals("Фон", background.getName());
            assertEquals("Фон", cell.getNameLabel().getText());
            assertFalse(fixture.editor.getHistory().canUndo(), "Порожня назва не повинна додавати команду в історію");

            // 4) Escape cancels editing without changing name
            cell.getNameLabel().fireEvent(doubleClickEvent());
            assertTrue(cell.isRenaming());
            cell.getNameField().setText("Скасована назва");
            cell.getNameField().fireEvent(new KeyEvent(
                    KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE,
                    false, false, false, false));
            assertFalse(cell.isRenaming());
            assertEquals("Фон", background.getName());
            assertFalse(fixture.editor.getHistory().canUndo());

            // 5) Name exceeding MAX_NAME_LENGTH is rejected with warning
            cell.getNameLabel().fireEvent(doubleClickEvent());
            cell.getNameField().setText("А".repeat(Limits.MAX_NAME_LENGTH + 1));
            cell.getNameField().fireEvent(new ActionEvent());
            assertFalse(cell.isRenaming());
            assertEquals("Фон", background.getName());
            assertEquals(1, fixture.warnings.size());
            assertFalse(fixture.editor.getHistory().canUndo());

            // 6) Valid non-empty name + Enter saves via ChangeLayerCommand with Undo/Redo
            cell.getNameLabel().fireEvent(doubleClickEvent());
            cell.getNameField().setText("  Небо  ");
            cell.getNameField().fireEvent(new ActionEvent());
            assertFalse(cell.isRenaming());
            assertEquals("Небо", background.getName());
            assertTrue(project.isDirty());
            assertTrue(fixture.editor.getHistory().canUndo());

            layout(fixture.root);
            assertEquals("Небо", findCell(fixture.controller, background).getNameLabel().getText());

            // Undo restores original name and refreshes cell label
            fixture.editor.undo();
            assertEquals("Фон", background.getName());
            layout(fixture.root);
            assertEquals("Фон", findCell(fixture.controller, background).getNameLabel().getText());

            // Redo restores renamed value
            fixture.editor.redo();
            assertEquals("Небо", background.getName());
            layout(fixture.root);
            assertEquals("Небо", findCell(fixture.controller, background).getNameLabel().getText());
            return null;
        });
    }

    @Test
    void opacitySliderRedrawsCanvasInRealTimeAndRecordsSingleHistoryCommandOnRelease() throws Exception {
        onFx(() -> {
            Fixture fixture = createFixture();
            Project project = new Project(16, 16, Color.WHITE);
            project.addLayer(0, new Layer("Фон", RasterImage.filled(16, 16, Color.WHITE)));
            Layer top = new Layer("Червоний", RasterImage.filled(16, 16, RED));
            project.addLayer(1, top);
            project.markClean();
            fixture.editor.setProject(project);

            Slider slider = fixture.controller.getOpacitySlider();
            CanvasView canvas = fixture.controller.getCanvasView();
            assertEquals(100.0, slider.getValue(), 1e-6);
            assertFalse(fixture.editor.getHistory().canUndo());

            int redrawsBeforeDrag = canvas.getRedrawCount();
            int greenBefore = (snapshotCenterArgb(canvas) >>> 8) & 0xFF;
            assertEquals(0, greenBefore, "При непрозорості 100 % центр має бути чисто червоним");

            // Begin dragging slider and sweep across multiple intermediate values
            slider.setValueChanging(true);
            slider.setValue(80);
            assertEquals(0.8, top.getOpacity(), 1e-6);
            assertEquals("Непрозорість: 80 %", fixture.controller.getOpacityLabel().getText());
            assertTrue(canvas.getRedrawCount() > redrawsBeforeDrag, "Полотно має перемальовуватися миттєво під час руху");
            assertFalse(fixture.editor.getHistory().canUndo(), "Під час руху повзунка команда ще не має записуватися");

            int redrawsAt80 = canvas.getRedrawCount();
            slider.setValue(50);
            assertEquals(0.5, top.getOpacity(), 1e-6);
            assertTrue(canvas.getRedrawCount() > redrawsAt80);
            int greenAt50 = (snapshotCenterArgb(canvas) >>> 8) & 0xFF;
            assertTrue(greenAt50 > 90 && greenAt50 < 170,
                    "Напівпрозорий червоний шар на білому фоні має змішуватися в реальному часі (G=" + greenAt50 + ")");

            int redrawsAt50 = canvas.getRedrawCount();
            slider.setValue(25);
            assertEquals(0.25, top.getOpacity(), 1e-6);
            assertTrue(canvas.getRedrawCount() > redrawsAt50);
            assertFalse(fixture.editor.getHistory().canUndo(), "До відпускання повзунка історія має залишатися порожньою");

            // Release slider -> commits EXACTLY ONE ChangeLayerCommand
            slider.setValueChanging(false);
            assertEquals(0.25, top.getOpacity(), 1e-6);
            assertTrue(project.isDirty());
            assertTrue(fixture.editor.getHistory().canUndo());

            // Single undo must restore 100 % and exhaust the undo stack
            fixture.editor.undo();
            assertEquals(1.0, top.getOpacity(), 1e-6);
            assertEquals(100.0, slider.getValue(), 1e-6);
            assertFalse(fixture.editor.getHistory().canUndo(),
                    "Має бути записана рівно одна команда в CommandHistory після перетягування");

            // Redo reapplies 25 %
            fixture.editor.redo();
            assertEquals(0.25, top.getOpacity(), 1e-6);
            assertEquals(25.0, slider.getValue(), 1e-6);

            // Drag away and back to current value (25 %) -> no new command recorded
            fixture.editor.getHistory().clear();
            project.markClean();
            slider.setValueChanging(true);
            slider.setValue(75);
            assertEquals(0.75, top.getOpacity(), 1e-6);
            slider.setValue(25);
            slider.setValueChanging(false);
            assertEquals(0.25, top.getOpacity(), 1e-6);
            assertFalse(fixture.editor.getHistory().canUndo());
            assertFalse(project.isDirty());

            // Switching layer updates slider without creating history commands
            fixture.controller.getLayerList().getSelectionModel().select(1); // "Фон" (opacity 1.0)
            assertEquals(100.0, slider.getValue(), 1e-6);
            assertFalse(fixture.editor.getHistory().canUndo());
            assertFalse(project.isDirty());
            return null;
        });
    }

    @Test
    void redrawRetriesFailedLayerWithoutChangingItsVisibility() throws Exception {
        onFx(() -> {
            Fixture fixture = createFixture();
            Project project = Project.blank(16, 16, Color.WHITE);
            byte[] png = new ImageFileService().encodePng(RasterImage.filled(16, 16, RED).getImage());
            ServerApiClient api = new ServerApiClient() {
                private boolean firstAttempt = true;

                @Override
                public byte[] getLayerContent(UUID layerId) {
                    if (firstAttempt) {
                        firstAttempt = false;
                        throw new ServerUnavailableException(new IOException("Connection closed"));
                    }
                    return png;
                }
            };
            UUID layerId = UUID.randomUUID();
            Layer top = new Layer("Серверний шар", new RemoteImageProxy(layerId, 16, 16, api));
            project.addLayer(1, top);
            project.markClean();
            fixture.editor.setProject(project);

            CanvasView canvas = fixture.controller.getCanvasView();
            assertEquals(1, fixture.errors.size());
            assertEquals(Color.WHITE.toArgb(), snapshotCenterArgb(canvas));
            assertTrue(top.isVisible());
            assertFalse(project.isDirty());

            canvas.redraw();
            assertEquals(1, fixture.errors.size());
            assertEquals(RED.toArgb(), snapshotCenterArgb(canvas));
            return null;
        });
    }

    @Test
    void layerContextMenuSupportsDuplicateRenameDeleteAndDisablesDeleteOnSingleLayer() throws Exception {
        onFx(() -> {
            Fixture fixture = createFixture();
            Project project = fixture.editor.getProject();
            Layer base = project.getActiveLayer();

            layout(fixture.root);
            MainController.LayerCell baseCell = findCell(fixture.controller, base);
            assertNotNull(baseCell);

            ContextMenu menu = baseCell.getContextMenu();
            assertNotNull(menu, "Заповнена комірка шару повинна мати контекстне меню");
            assertEquals(List.of("Дублювати шар", "Перейменувати", "Видалити"),
                    menu.getItems().stream().map(MenuItem::getText).toList());
            assertTrue(baseCell.getDeleteMenuItem().isDisable(),
                    "Пункт «Видалити» має бути неактивним, коли у проєкті один шар");

            // Empty cell must have no context menu
            MainController.LayerCell emptyCell = fixture.controller.getRenderedLayerCells().stream()
                    .filter(MainController.LayerCell::isEmpty)
                    .findFirst()
                    .orElse(null);
            if (emptyCell != null) {
                assertNull(emptyCell.getContextMenu(), "Порожня комірка не повинна мати контекстного меню");
            }

            // 1) Duplicate via context menu
            baseCell.getDuplicateMenuItem().fire();
            assertEquals(2, project.getLayers().size());
            Layer duplicate = project.getActiveLayer();
            assertEquals("Фон (копія)", duplicate.getName());
            assertEquals(1, project.getActiveIndex());

            layout(fixture.root);
            MainController.LayerCell dupCell = findCell(fixture.controller, duplicate);
            assertNotNull(dupCell);
            assertFalse(dupCell.getDeleteMenuItem().isDisable(),
                    "Пункт «Видалити» має активуватися, коли шарів більше одного");

            // 2) Rename via context menu
            dupCell.getRenameMenuItem().fire();
            assertTrue(dupCell.isRenaming(), "Пункт «Перейменувати» має відкривати поле введення");
            dupCell.getNameField().setText("Контур");
            dupCell.getNameField().fireEvent(new ActionEvent());
            assertEquals("Контур", duplicate.getName());

            // 3) Delete via context menu + Undo restores deleted layer
            layout(fixture.root);
            findCell(fixture.controller, duplicate).getDeleteMenuItem().fire();
            assertEquals(1, project.getLayers().size());
            assertEquals("Фон", project.getActiveLayer().getName());

            fixture.editor.undo();
            assertEquals(2, project.getLayers().size());
            assertEquals("Контур", project.getLayers().get(1).getName());
            return null;
        });
    }

    @Test
    void duplicatingLargeLayerCatchesOutOfMemoryErrorWithoutModifyingProjectOrHistory() throws Exception {
        onFx(() -> {
            Fixture fixture = createFixture();
            Project project = new Project(16, 16, Color.WHITE);
            Layer hugeLayer = new Layer("Величезний шар", RasterImage.filled(16, 16, BLUE)) {
                @Override
                public Layer copy() {
                    throw new OutOfMemoryError("Simulated OOM during large layer copy");
                }
            };
            project.addLayer(0, hugeLayer);
            project.markClean();
            fixture.editor.setProject(project);

            layout(fixture.root);
            MainController.LayerCell cell = findCell(fixture.controller, hugeLayer);
            assertNotNull(cell);

            // Trigger duplication via context menu
            cell.getDuplicateMenuItem().fire();

            assertEquals(1, project.getLayers().size(), "Склад шарів не повинен змінюватися при OutOfMemoryError");
            assertEquals(0, project.getActiveIndex());
            assertFalse(project.isDirty(), "Проєкт не повинен позначатися як змінений при збої дублювання");
            assertFalse(fixture.editor.getHistory().canUndo(), "Команда не повинна потрапити до історії");
            assertEquals(1, fixture.errors.size(), "Користувач має отримати повідомлення про нестачу пам'яті");
            assertTrue(fixture.errors.get(0).contains("Недостатньо оперативної пам'яті"));
            assertTrue(fixture.errors.get(0).contains("Величезний шар"));
            return null;
        });
    }

    @Test
    void moveLayerReordersLayersAndSupportsUndoRedo() throws Exception {
        onFx(() -> {
            Fixture fixture = createFixture();
            Project project = new Project(16, 16, Color.WHITE);
            Layer bottom = new Layer("Фон", RasterImage.filled(16, 16, Color.WHITE));
            Layer middle = new Layer("Середній", RasterImage.filled(16, 16, RED));
            Layer top = new Layer("Верхній", RasterImage.filled(16, 16, BLUE));
            project.addLayer(0, bottom);
            project.addLayer(1, middle);
            project.addLayer(2, top);
            project.markClean();
            fixture.editor.setProject(project);

            // View displays top-first: [Верхній, Середній, Фон]
            assertEquals(List.of("Верхній", "Середній", "Фон"),
                    fixture.controller.getLayerList().getItems().stream().map(Layer::getName).toList());

            // Drag bottom layer (model 0) to top (model 2)
            fixture.controller.moveLayer(0, 2);
            assertEquals(List.of("Середній", "Верхній", "Фон"),
                    project.getLayers().stream().map(Layer::getName).toList());
            assertEquals(List.of("Фон", "Верхній", "Середній"),
                    fixture.controller.getLayerList().getItems().stream().map(Layer::getName).toList());
            assertEquals(2, project.getActiveIndex());
            assertTrue(fixture.editor.getHistory().canUndo());

            // Undo restores exact order
            fixture.editor.undo();
            assertEquals(List.of("Фон", "Середній", "Верхній"),
                    project.getLayers().stream().map(Layer::getName).toList());

            // Redo re-applies move
            fixture.editor.redo();
            assertEquals(List.of("Середній", "Верхній", "Фон"),
                    project.getLayers().stream().map(Layer::getName).toList());

            // No-op move (same index) does not create extra history item
            fixture.editor.getHistory().clear();
            fixture.controller.moveLayer(1, 1);
            assertFalse(fixture.editor.getHistory().canUndo());
            return null;
        });
    }

    private Fixture createFixture() throws Exception {
        Editor editor = new Editor();
        ImageFileService files = new ImageFileService();
        FXMLLoader loader = new FXMLLoader(Objects.requireNonNull(
                MainController.class.getResource("main-view.fxml")));
        loader.setControllerFactory(type -> new MainController(editor, files, null));
        Parent root = loader.load();
        MainController controller = loader.getController();
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        controller.setErrorReporter(errors::add);
        controller.setWarningReporter(warnings::add);

        Scene scene = new Scene(root, 1280, 800);
        scene.getStylesheets().add(Objects.requireNonNull(
                MainController.class.getResource("styles.css")).toExternalForm());
        layout(root);
        return new Fixture(editor, controller, root, errors, warnings);
    }

    private static void layout(Parent root) {
        root.applyCss();
        root.layout();
    }

    private static MainController.LayerCell findCell(MainController controller, Layer target) {
        for (MainController.LayerCell cell : controller.getRenderedLayerCells()) {
            if (!cell.isEmpty() && cell.getItem() == target) {
                return cell;
            }
        }
        return null;
    }

    private static MouseEvent doubleClickEvent() {
        return new MouseEvent(
                MouseEvent.MOUSE_CLICKED, 10, 10, 10, 10,
                MouseButton.PRIMARY, 2,
                false, false, false, false,
                true, false, false, true, false, false, null);
    }

    private static int snapshotCenterArgb(CanvasView canvas) {
        WritableImage snap = canvas.getImageCanvas().snapshot(null, null);
        return snap.getPixelReader().getArgb((int) snap.getWidth() / 2, (int) snap.getHeight() / 2);
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        if (Platform.isFxApplicationThread()) {
            return action.call();
        }
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(15, TimeUnit.SECONDS);
    }

    private record Fixture(
            Editor editor,
            MainController controller,
            Parent root,
            List<String> errors,
            List<String> warnings
    ) {
    }
}
