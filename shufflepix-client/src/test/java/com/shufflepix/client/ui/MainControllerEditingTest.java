package com.shufflepix.client.ui;

import com.shufflepix.client.config.ClientConfig;
import com.shufflepix.client.core.Editor;
import com.shufflepix.client.core.image.RasterImage;
import com.shufflepix.client.core.model.Project;
import com.shufflepix.client.core.render.LayerCompositor;
import com.shufflepix.client.core.shape.LineShape;
import com.shufflepix.client.core.style.Color;
import com.shufflepix.client.core.tool.ShapeTool;
import com.shufflepix.client.core.tool.Tool;
import com.shufflepix.client.core.tool.ToolContext;
import com.shufflepix.client.io.ImageFileService;
import com.shufflepix.client.io.ImageFormat;
import com.shufflepix.client.remote.ProjectStorage;
import com.shufflepix.client.remote.RemoteException;
import com.shufflepix.client.remote.RestClient;
import com.shufflepix.client.remote.ServerApiClient;
import com.shufflepix.common.api.Limits;
import com.shufflepix.common.dto.ProjectDto;
import com.shufflepix.common.image.PixelEffects;
import com.shufflepix.common.image.PointEffect;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventType;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Point2D;
import javafx.geometry.Point3D;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.DialogPane;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.PixelReader;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.input.ScrollEvent;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.DoubleSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class MainControllerEditingTest {
    @BeforeAll
    static void initJavaFx() throws Exception {
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException alreadyInitialized) {
            // Another test has started JavaFX.
        }
        onFx(() -> {
            Platform.setImplicitExit(false);
            return null;
        });
    }

    @Test
    void serviceProvidersAppearInTheEditorAndParticipateInEditingHistory() throws Exception {
        onFx(() -> {
            Editor editor = new Editor();
            editor.setProject(Project.blank(100, 80, Color.WHITE));
            var layer = editor.getProject().getActiveLayer();
            Color red = new Color(255, 0, 0, 255);
            layer.setContent(RasterImage.filled(100, 80, red));
            Fixture fixture = openEditor(editor, new ImageFileService(), null);
            try {
                MenuItem effect = findEffect(fixture.stage(), RegisteredEffect.CODE);
                assertEquals("Вилучення червоного", effect.getText());
                effect.fire();
                assertEquals(RegisteredEffect.CODE, layer.getEffects().getFirst().getCode());
                assertEquals(Color.BLACK.toArgb(), layer.getRendered().getImage().getPixelReader().getArgb(0, 0));
                editor.undo();
                assertEquals(red.toArgb(), layer.getRendered().getImage().getPixelReader().getArgb(0, 0));
                editor.redo();
                assertEquals(Color.BLACK.toArgb(), layer.getRendered().getImage().getPixelReader().getArgb(0, 0));

                fixture.stage().getScene().getRoot().lookupAll(".toggle-button").stream()
                        .map(ToggleButton.class::cast)
                        .filter(button -> RegisteredTool.class.getName().equals(button.getUserData()))
                        .findFirst().orElseThrow().fire();
                assertInstanceOf(RegisteredTool.class, editor.getTool());
                press(fixture.controller().getCanvasView().getImageCanvas(), 12, 12);
                assertEquals(Color.BLACK.toArgb(), layer.getContent().getImage().getPixelReader().getArgb(15, 12));
                editor.undo();
                assertEquals(red.toArgb(), layer.getContent().getImage().getPixelReader().getArgb(15, 12));
            } finally {
                fixture.stage().hide();
            }
            return null;
        });
    }

    @Test
    void blurMenuAcceptsAndCancelsTheParameterDialog() throws Exception {
        onFx(() -> {
            Editor editor = new Editor();
            Fixture fixture = openEditor(editor, new ImageFileService(), null);
            try {
                MenuItem blur = findEffect(fixture.stage(), PixelEffects.CODE_BLUR);
                assertEquals("Розмиття…", blur.getText());
                choose(fixture.stage(), "Скасувати");
                blur.fire();
                assertFalse(editor.getHistory().canUndo());

                choose(fixture.stage(), "Застосувати");
                blur.fire();
                var effect = editor.getProject().getActiveLayer().getEffects().getFirst();
                assertEquals(PixelEffects.CODE_BLUR, effect.getCode());
                assertEquals(Map.of(PixelEffects.PARAM_RADIUS, PixelEffects.DEFAULT_BLUR_RADIUS), effect.getParameters());
            } finally {
                fixture.stage().hide();
            }
            return null;
        });
    }

    @Test
    void textInputFollowsZoomAndCommitsOnlyWithEnterOrOutsideClick() throws Exception {
        onFx(() -> {
            Editor editor = new Editor();
            Fixture fixture = openEditor(editor, new ImageFileService(), null);
            try {
                fixture.stage().getScene().getRoot().lookupAll(".toggle-button").stream()
                        .map(ToggleButton.class::cast)
                        .filter(button -> "text".equals(button.getUserData()))
                        .findFirst().orElseThrow().fire();
                CanvasView view = fixture.controller().getCanvasView();
                view.setZoom(2.0);
                fixture.stage().getScene().getRoot().layout();
                Canvas canvas = view.getImageCanvas();

                press(canvas, 60, 40);
                TextField input = textInput(view);
                assertNotNull(input);
                assertEquals(input, fixture.stage().getScene().getFocusOwner());
                assertEquals(canvas.localToScene(60, 40).getX(), input.localToScene(0, 0).getX(), 1.0);
                assertEquals(canvas.localToScene(60, 40).getY(),
                        input.localToScene(0, input.getBaselineOffset()).getY(), 1.0);
                assertFalse(editor.getProject().isDirty());

                input.setText("Скасовано");
                key(input, KeyCode.ESCAPE);
                assertNull(textInput(view));
                assertFalse(editor.getHistory().canUndo());

                press(canvas, 60, 40);
                input = textInput(view);
                input.setText("   ");
                key(input, KeyCode.ENTER);
                assertNull(textInput(view));
                assertFalse(editor.getHistory().canUndo());

                press(canvas, 60, 40);
                input = textInput(view);
                input.setText("Перший напис");
                Node handle = view.getChildrenUnmodifiable().stream()
                        .filter(node -> "Перемістити підпис".equals(node.getAccessibleText())).findFirst().orElseThrow();
                press(handle, 3, 3);
                mouse(handle, MouseEvent.MOUSE_DRAGGED, 23, 63);
                mouse(handle, MouseEvent.MOUSE_RELEASED, 3, 3);
                assertEquals(canvas.localToScene(70, 70).getX(), input.localToScene(0, 0).getX(), 1.0);
                assertEquals(canvas.localToScene(70, 70).getY(),
                        input.localToScene(0, input.getBaselineOffset()).getY(), 1.0);
                assertFalse(editor.getHistory().canUndo());
                key(input, KeyCode.ENTER);
                assertNull(textInput(view));
                assertTrue(editor.getProject().isDirty());
                assertTrue(fixture.stage().getTitle().startsWith("*"));
                assertTrue(editor.getHistory().canUndo());

                press(canvas, 60, 80);
                textInput(view).setText("Другий напис");
                press(canvas, 60, 120);
                assertNull(textInput(view));
                editor.getProject().markClean();
                editor.undo();
                assertTrue(editor.getProject().isDirty());
                assertTrue(editor.getHistory().canUndo());
                editor.undo();
                assertFalse(editor.getHistory().canUndo());
            } finally {
                fixture.stage().hide();
            }
            return null;
        });
    }

    @Test
    void rectanglePreviewStaysSharpAtHighZoomAndCommitsOnRelease() throws Exception {
        onFx(() -> {
            Editor editor = new Editor();
            Fixture fixture = openEditor(editor, new ImageFileService(), null);
            try {
                editor.setTool(ShapeTool.rectangle());
                CanvasView view = fixture.controller().getCanvasView();
                view.setZoom(7.45);
                fixture.stage().getScene().getRoot().layout();
                Canvas canvas = view.getImageCanvas();
                Parent drawing = canvas.getParent();
                SnapshotParameters snapshot = new SnapshotParameters();
                snapshot.setViewport(new Rectangle2D(100, 64, 20, 16));

                press(canvas, 10.25, 10.25);
                mouse(canvas, MouseEvent.MOUSE_DRAGGED, 25.75, 25.75);

                // The top edge starts at (10.25 - 1) * 7.45 screen pixels.
                PixelReader preview = drawing.snapshot(snapshot, null).getPixelReader();
                assertEquals(Color.WHITE.toArgb(), preview.getArgb(10, 2));
                assertEquals(Color.BLACK.toArgb(), preview.getArgb(10, 7));
                assertFalse(editor.getProject().isDirty());
                assertFalse(editor.getHistory().canUndo());

                mouse(canvas, MouseEvent.MOUSE_RELEASED, 28.25, 28.25);

                PixelReader layer = editor.getProject().getActiveLayer().getContent().getImage().getPixelReader();
                assertEquals(Color.BLACK.toArgb(), layer.getArgb(16, 28));
                assertTrue(editor.getHistory().canUndo());
                editor.undo();
                assertEquals(Color.WHITE.toArgb(), drawing.snapshot(snapshot, null).getPixelReader().getArgb(10, 7));
            } finally {
                fixture.stage().hide();
            }
            return null;
        });
    }

    @Test
    void leavingDirtyProjectRequiresExplicitDiscardOrSuccessfulSave() throws Exception {
        onFx(() -> {
            Editor editor = new Editor();
            ImageFileService files = new ImageFileService();
            Project project = editor.getProject();
            project.markSaved(UUID.randomUUID(), 1);
            project.markDirty();
            var errors = new ArrayList<String>();
            ProjectStorage storage = new ProjectStorage(new ServerApiClient(new RestClient(ClientConfig.load())), files) {
                @Override
                public ProjectDto save(Project current) {
                    if (errors.isEmpty()) {
                        throw new RemoteException(500, "TEST_ERROR", "Помилка збереження");
                    }
                    current.markSaved(current.getServerId(), 2);
                    return new ProjectDto(current.getServerId(), current.getName(), current.getWidth(),
                            current.getHeight(), current.getBackgroundColor().toHex(), 2L, null, null);
                }
            };
            Fixture fixture = openEditor(editor, files, storage);
            try {
                MainController controller = fixture.controller();
                controller.setErrorReporter(errors::add);
                choose(fixture.stage(), "Скасувати");
                assertFalse(controller.confirmLeavingProject());
                assertTrue(project.isDirty());

                choose(fixture.stage(), "Відмовитися від змін");
                assertTrue(controller.confirmLeavingProject());
                assertTrue(project.isDirty());

                choose(fixture.stage(), "Зберегти проєкт");
                assertFalse(controller.confirmLeavingProject());
                assertEquals(1, errors.size());
                assertTrue(project.isDirty());

                choose(fixture.stage(), "Зберегти проєкт");
                assertTrue(controller.confirmLeavingProject());
                assertFalse(project.isDirty());
                assertTrue(controller.confirmLeavingProject());
            } finally {
                fixture.stage().hide();
            }
            return null;
        });
    }

    @Test
    void controlWheelZoomsCanvasAndUpdatesStatusWhilePlainWheelScrolls() throws Exception {
        onFx(() -> {
            Editor editor = new Editor();
            editor.setProject(Project.blank(900, 900, Color.WHITE));
            Fixture fixture = openEditor(editor, new ImageFileService(), null);
            try {
                MainController controller = fixture.controller();
                CanvasView view = controller.getCanvasView();
                Canvas canvas = view.getImageCanvas();
                ScrollPane scrollPane = (ScrollPane) fixture.stage().getScene().lookup("#canvasScroll");

                scroll(canvas, false, -40);
                double scrollPosition = scrollPane.getVvalue();
                assertTrue(scrollPosition > scrollPane.getVmin());
                assertEquals(1.0, view.getZoom(), 1e-6);

                scroll(canvas, true, 40);
                assertEquals(1.25, view.getZoom(), 1e-6);
                assertEquals("125 %", controller.getZoomLabel().getText());
                assertEquals(scrollPosition, scrollPane.getVvalue(), 1e-6);

                scroll(canvas, true, -40);
                assertEquals(1.0, view.getZoom(), 1e-6);
                assertEquals("100 %", controller.getZoomLabel().getText());
            } finally {
                fixture.stage().hide();
            }
            return null;
        });
    }

    @Test
    void gridIsDrawnOverCanvasAdaptsToZoomAndCanBeHidden() throws Exception {
        onFx(() -> {
            Editor editor = new Editor();
            editor.setProject(Project.blank(120, 80, Color.WHITE));
            Fixture fixture = openEditor(editor, new ImageFileService(), null);
            try {
                MainController controller = fixture.controller();
                CanvasView view = controller.getCanvasView();
                Node drawing = view.getImageCanvas().getParent();

                PixelReader shown = drawing.snapshot(null, null).getPixelReader();
                assertNotEquals(Color.WHITE.toArgb(), shown.getArgb(50, 20));
                assertNotEquals(Color.WHITE.toArgb(), shown.getArgb(20, 50));
                assertEquals(Color.WHITE.toArgb(), shown.getArgb(20, 20));
                assertEquals("Сітка: 50 пікселів", controller.getGridLabel().getText());
                assertEquals(Color.WHITE.toArgb(), new LayerCompositor()
                        .compose(editor.getProject(), Color.TRANSPARENT).getPixelReader().getArgb(50, 20));

                controller.setZoom(4.0);
                assertEquals("Сітка: 10 пікселів", controller.getGridLabel().getText());
                assertEquals(0.25, view.getGrid().getStrokeWidth(), 1e-6);
                controller.setZoom(0.1);
                assertEquals("Сітка: 500 пікселів", controller.getGridLabel().getText());
                controller.setZoom(1.0);

                controller.getGridItem().setSelected(false);
                assertFalse(controller.getGridLabel().isVisible());
                assertEquals(Color.WHITE.toArgb(), drawing.snapshot(null, null).getPixelReader().getArgb(50, 20));
                assertFalse(editor.getProject().isDirty());
            } finally {
                fixture.stage().close();
            }
            return null;
        });
    }

    @Test
    void rulersFollowZoomAndScrollingAndCanBeHidden() throws Exception {
        onFx(() -> {
            Editor editor = new Editor();
            editor.setProject(Project.blank(3000, 2000, Color.WHITE));
            Fixture fixture = openEditor(editor, new ImageFileService(), null);
            try {
                MainController controller = fixture.controller();
                Parent root = fixture.stage().getScene().getRoot();
                ScrollPane scroll = (ScrollPane) controller.getCanvasArea().getCenter();
                root.layout();
                assertLabelledTick(controller, 100);

                scroll.setHvalue(0.5);
                scroll.setVvalue(0.5);
                root.layout();
                assertLabelledTick(controller, 1500, 1000);

                scroll.setHvalue(0);
                scroll.setVvalue(0);
                controller.setZoom(4.0);
                root.layout();
                assertLabelledTick(controller, 30);

                controller.getRulersItem().setSelected(false);
                root.layout();
                assertFalse(controller.getCanvasArea().getTop().isVisible());
                assertEquals(controller.getCanvasArea().getWidth(), scroll.getWidth(), 1e-6);
                assertEquals(controller.getCanvasArea().getHeight(), scroll.getHeight(), 1e-6);
                assertFalse(editor.getProject().isDirty());
            } finally {
                fixture.stage().close();
            }
            return null;
        });
    }

    private static void assertLabelledTick(MainController controller, double value) {
        assertLabelledTick(controller, value, value);
    }

    private static void assertLabelledTick(MainController controller, double x, double y) {
        Node top = controller.getCanvasArea().getTop();
        Node left = controller.getCanvasArea().getLeft();
        Point2D onScene = controller.getCanvasView().getImageCanvas().localToScene(x, y);
        int column = (int) Math.floor(top.sceneToLocal(onScene).getX());
        int row = (int) Math.floor(left.sceneToLocal(onScene).getY());
        // Only labelled ticks reach the outer edge of a ruler.
        PixelReader topPixels = top.snapshot(null, null).getPixelReader();
        PixelReader leftPixels = left.snapshot(null, null).getPixelReader();
        assertNotEquals(topPixels.getArgb(column - 4, 0), topPixels.getArgb(column, 0));
        assertNotEquals(leftPixels.getArgb(0, row - 2), leftPixels.getArgb(0, row));
    }

    @Test
    void newImageResetsBothCanvasZoomAndStatusBarLabel() throws Exception {
        onFx(() -> {
            Editor editor = new Editor();
            Fixture fixture = openEditor(editor, new ImageFileService(), null);
            try {
                MainController controller = fixture.controller();
                controller.setZoom(2.0);
                assertEquals(2.0, controller.getCanvasView().getZoom(), 1e-6);
                assertEquals("200 %", controller.getZoomLabel().getText());

                choose(fixture.stage(), "Створити");
                controller.onNewImage();

                assertEquals(1.0, controller.getCanvasView().getZoom(), 1e-6);
                assertEquals("100 %", controller.getZoomLabel().getText());
            } finally {
                fixture.stage().hide();
            }
            return null;
        });
    }

    @Test
    void resolveExportPathAppendsFilterExtensionWhenFileNameContainsDotWithoutSupportedExtension() {
        FileChooser.ExtensionFilter png = new FileChooser.ExtensionFilter(ImageFormat.PNG.getDisplayName(), "*.png");
        FileChooser.ExtensionFilter jpg = new FileChooser.ExtensionFilter(ImageFormat.JPG.getDisplayName(), "*.jpg", "*.jpeg");
        FileChooser.ExtensionFilter bmp = new FileChooser.ExtensionFilter(ImageFormat.BMP.getDisplayName(), "*.bmp");

        assertEquals(Path.of("Ілюстрація 1.2.png"),
                MainController.resolveExportPath(Path.of("Ілюстрація 1.2"), png));
        assertEquals(Path.of("Ілюстрація 1.2.jpg"),
                MainController.resolveExportPath(Path.of("Ілюстрація 1.2"), jpg));
        assertEquals(Path.of("Ілюстрація 1.2.bmp"),
                MainController.resolveExportPath(Path.of("Ілюстрація 1.2"), bmp));
        assertEquals(Path.of("Ілюстрація 1.2.png"),
                MainController.resolveExportPath(Path.of("Ілюстрація 1.2"), null));
        assertEquals(Path.of("Ілюстрація 1.2.png"),
                MainController.resolveExportPath(Path.of("Ілюстрація 1.2.png"), jpg));
        assertEquals(Path.of("photo.JPEG"),
                MainController.resolveExportPath(Path.of("photo.JPEG"), png));
        assertEquals(Path.of("image.bmp"),
                MainController.resolveExportPath(Path.of("image"), bmp));
    }

    @Test
    void firstServerSaveValidatesProjectNameLengthLocallyBeforeUploadingLayers() throws Exception {
        onFx(() -> {
            Editor editor = new Editor();
            ImageFileService files = new ImageFileService();
            AtomicInteger uploadAttempts = new AtomicInteger();
            List<String> warnings = new ArrayList<>();
            List<String> seenDefaults = new ArrayList<>();
            String tooLong = "А".repeat(Limits.MAX_NAME_LENGTH + 1);
            String validName = "Ілюстрація 1.2";

            ProjectStorage storage = new ProjectStorage(new ServerApiClient(new RestClient(ClientConfig.load())), files) {
                @Override
                public ProjectDto saveAsNew(Project current, String name) {
                    uploadAttempts.incrementAndGet();
                    assertEquals(validName, name);
                    UUID id = UUID.randomUUID();
                    current.setName(name);
                    current.markSaved(id, 0L);
                    return new ProjectDto(id, name, current.getWidth(), current.getHeight(),
                            current.getBackgroundColor().toHex(), 0L, null, null);
                }
            };

            Fixture fixture = openEditor(editor, files, storage);
            try {
                MainController controller = fixture.controller();
                controller.setWarningReporter(warnings::add);
                Deque<String> inputs = new ArrayDeque<>(List.of("   ", tooLong, validName));
                controller.setProjectNamePrompter(initial -> {
                    seenDefaults.add(initial);
                    return Optional.ofNullable(inputs.pollFirst());
                });

                assertTrue(controller.saveToServer());
                assertEquals(1, uploadAttempts.get());
                assertEquals(2, warnings.size());
                assertTrue(warnings.get(0).contains("порожньою"));
                assertTrue(warnings.get(1).contains(String.valueOf(Limits.MAX_NAME_LENGTH)));
                assertEquals(List.of(Project.DEFAULT_NAME, Project.DEFAULT_NAME, tooLong), seenDefaults);
                assertEquals(validName, editor.getProject().getName());
            } finally {
                fixture.stage().hide();
            }
            return null;
        });
    }

    @Test
    void drawingOnHiddenLayerOffersToMakeLayerVisibleViaUndoableCommand() throws Exception {
        onFx(() -> {
            Editor editor = new Editor();
            Project project = Project.blank(80, 60, Color.WHITE);
            var layer = project.getActiveLayer();
            layer.setVisible(false);
            project.markClean();
            editor.setProject(project);

            Fixture fixture = openEditor(editor, new ImageFileService(), null);
            try {
                Canvas canvas = fixture.controller().getCanvasView().getImageCanvas();

                // Declining keeps the layer hidden and does not modify project or history.
                choose(fixture.stage(), "Ні");
                press(canvas, 20, 20);
                mouse(canvas, MouseEvent.MOUSE_DRAGGED, 40, 20);
                mouse(canvas, MouseEvent.MOUSE_RELEASED, 40, 20);
                assertFalse(layer.isVisible());
                assertFalse(project.isDirty());
                assertFalse(editor.getHistory().canUndo());

                // Confirming makes the active layer visible via an undoable ChangeLayerCommand.
                choose(fixture.stage(), "Так");
                press(canvas, 20, 20);
                mouse(canvas, MouseEvent.MOUSE_RELEASED, 20, 20);
                assertTrue(layer.isVisible());
                assertTrue(project.isDirty());
                assertTrue(editor.getHistory().canUndo());
                assertEquals(Color.WHITE.toArgb(), layer.getContent().getImage().getPixelReader().getArgb(20, 20));

                // Undo hides the layer again; redo shows it again.
                editor.undo();
                assertFalse(layer.isVisible());
                editor.redo();
                assertTrue(layer.isVisible());

                // Subsequent drawing works immediately on the now-visible layer.
                editor.setTool(ShapeTool.line());
                press(canvas, 10, 30);
                mouse(canvas, MouseEvent.MOUSE_RELEASED, 50, 30);
                assertEquals(Color.BLACK.toArgb(), layer.getContent().getImage().getPixelReader().getArgb(30, 30));
            } finally {
                fixture.stage().hide();
            }
            return null;
        });
    }

    @Test
    void editableSpinnersRecoverFromInvalidOrBlankInputAndClampOutOfRangeValues() throws Exception {
        onFx(() -> {
            Editor editor = new Editor();
            Fixture fixture = openEditor(editor, new ImageFileService(), null);
            try {
                MainController controller = fixture.controller();
                verifySafeIntegerSpinner(controller.getLineWidthSpinner(), 1, 100, 2, 24, editor::getLineWidth);
                verifySafeIntegerSpinner(controller.getFontSizeSpinner(), 6, 200, 16, 32, editor::getFontSize);
            } finally {
                fixture.stage().hide();
            }
            return null;
        });
    }

    @Test
    void newImageCatchesOutOfMemoryErrorWithoutModifyingCurrentProject() throws Exception {
        onFx(() -> {
            Editor editor = new Editor();
            Project original = editor.getProject();
            List<String> errors = new ArrayList<>();
            Fixture fixture = openEditor(editor, new ImageFileService(), null);
            try {
                MainController controller = fixture.controller();
                controller.setErrorReporter(errors::add);
                controller.setNewProjectFactory(params -> {
                    throw new OutOfMemoryError("Simulated OOM for 8192x8192 canvas");
                });
                controller.setZoom(2.0);

                choose(fixture.stage(), "Створити");
                controller.onNewImage();

                assertSame(original, editor.getProject());
                assertEquals(2.0, controller.getCanvasView().getZoom(), 1e-6);
                assertEquals("200 %", controller.getZoomLabel().getText());
                assertEquals(1, errors.size());
                assertTrue(errors.getFirst().contains("Недостатньо оперативної пам'яті"));
            } finally {
                fixture.stage().hide();
            }
            return null;
        });
    }

    private static void verifySafeIntegerSpinner(Spinner<Integer> spinner, int min, int max,
                                                 int initial, int validSample, DoubleSupplier editorValue) {
        assertEquals(initial, spinner.getValue());
        assertEquals(initial, editorValue.getAsDouble(), 1e-6);

        // Valid trimmed input updates both spinner and editor.
        spinner.getEditor().setText("  " + validSample + "  ");
        spinner.getEditor().fireEvent(new ActionEvent());
        assertEquals(validSample, spinner.getValue());
        assertEquals(String.valueOf(validSample), spinner.getEditor().getText());
        assertEquals(validSample, editorValue.getAsDouble(), 1e-6);

        // Non-numeric, blank, fractional, and huge-overflow inputs revert cleanly without throwing.
        for (String invalid : List.of("abc", "", "   ", "12.5", "99999999999999999999999")) {
            spinner.getEditor().setText(invalid);
            spinner.commitValue();
            assertEquals(validSample, spinner.getValue());
            assertEquals(String.valueOf(validSample), spinner.getEditor().getText());
            assertEquals(validSample, editorValue.getAsDouble(), 1e-6);
        }

        // Below-min and above-max values clamp cleanly, including repeated commits at the boundary.
        spinner.getEditor().setText("0");
        spinner.commitValue();
        assertEquals(min, spinner.getValue());
        assertEquals(String.valueOf(min), spinner.getEditor().getText());
        assertEquals(min, editorValue.getAsDouble(), 1e-6);

        spinner.getEditor().setText("-9999999999");
        spinner.commitValue();
        assertEquals(min, spinner.getValue());
        assertEquals(String.valueOf(min), spinner.getEditor().getText());
        assertEquals(min, editorValue.getAsDouble(), 1e-6);

        spinner.getEditor().setText("9999999999");
        spinner.commitValue();
        assertEquals(max, spinner.getValue());
        assertEquals(String.valueOf(max), spinner.getEditor().getText());
        assertEquals(max, editorValue.getAsDouble(), 1e-6);

        spinner.getEditor().setText("abc");
        spinner.getEditor().fireEvent(new ActionEvent());
        assertEquals(max, spinner.getValue());
        assertEquals(String.valueOf(max), spinner.getEditor().getText());

        // Null value assignment must not trigger NullPointerException in listener.
        spinner.getValueFactory().setValue(null);
        assertEquals(max, editorValue.getAsDouble(), 1e-6);
    }

    private static Fixture openEditor(Editor editor, ImageFileService files, ProjectStorage storage) throws Exception {
        FXMLLoader loader = new FXMLLoader(MainController.class.getResource("main-view.fxml"));
        loader.setControllerFactory(type -> new MainController(editor, files, storage));
        Parent root = loader.load();
        Stage stage = new Stage();
        stage.setScene(new Scene(root, 1000, 700));
        MainController controller = loader.getController();
        controller.setStage(stage);
        stage.show();
        return new Fixture(stage, controller);
    }

    private static MenuItem findEffect(Stage stage, String code) {
        MenuBar menuBar = (MenuBar) stage.getScene().getRoot().lookup(".menu-bar");
        return menuBar.getMenus().stream()
                .flatMap(menu -> menu.getItems().stream())
                .filter(item -> code.equals(item.getUserData()))
                .findFirst().orElseThrow();
    }

    private static void choose(Stage owner, String label) {
        Platform.runLater(() -> Window.getWindows().stream()
                .filter(window -> window instanceof Stage stage && stage.getOwner() == owner)
                .findFirst()
                .ifPresent(window -> {
                    DialogPane pane = (DialogPane) window.getScene().getRoot();
                    pane.getButtonTypes().stream().filter(button -> label.equals(button.getText())).findFirst()
                            .ifPresentOrElse(button -> ((Button) pane.lookupButton(button)).fire(), window::hide);
                }));
    }

    private static TextField textInput(CanvasView view) {
        return view.getChildrenUnmodifiable().stream().filter(TextField.class::isInstance)
                .map(TextField.class::cast).findFirst().orElse(null);
    }

    private static void press(Node node, double x, double y) {
        mouse(node, MouseEvent.MOUSE_PRESSED, x, y);
    }

    private static void mouse(Node node, EventType<MouseEvent> type, double x, double y) {
        Point2D point = node.localToScene(x, y);
        node.fireEvent(new MouseEvent(type, point.getX(), point.getY(), 0, 0,
                MouseButton.PRIMARY, 1, false, false, false, false, type != MouseEvent.MOUSE_RELEASED,
                false, false, false, false, type == MouseEvent.MOUSE_PRESSED,
                new PickResult(node, new Point3D(x, y, 0), 1)));
    }

    private static void key(TextField input, KeyCode code) {
        input.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }

    private static void scroll(Node node, boolean controlDown, double deltaY) {
        Point2D point = node.localToScene(100, 100);
        node.fireEvent(new ScrollEvent(ScrollEvent.SCROLL, point.getX(), point.getY(), 0, 0,
                false, controlDown, false, false, false, false, 0, deltaY, 0, deltaY,
                ScrollEvent.HorizontalTextScrollUnits.NONE, 0, ScrollEvent.VerticalTextScrollUnits.NONE, 0,
                0, new PickResult(node, point.getX(), point.getY())));
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }

    private record Fixture(Stage stage, MainController controller) {
    }

    public static final class RegisteredEffect extends PointEffect {
        private static final String CODE = "TEST_REMOVE_RED";

        @Override
        public String code() {
            return CODE;
        }

        @Override
        public String name() {
            return "Вилучення червоного";
        }

        @Override
        protected int transform(int argb, Map<String, Object> parameters) {
            return argb & 0xFF00FFFF;
        }
    }

    public static final class RegisteredTool implements Tool {
        @Override
        public String getName() {
            return "Штрих";
        }

        @Override
        public void onPress(ToolContext ctx, double x, double y) {
            ctx.commit(new LineShape(ctx.getPreview(), ctx.getCurrentStyle(), x, y, x + 8, y));
        }

        @Override
        public void onDrag(ToolContext ctx, double x, double y) {
        }

        @Override
        public void onRelease(ToolContext ctx, double x, double y) {
        }
    }
}
