package com.shufflepix.client.ui;

import com.shufflepix.client.config.ClientConfig;
import com.shufflepix.client.core.Editor;
import com.shufflepix.client.core.model.Project;
import com.shufflepix.client.io.ImageFileService;
import com.shufflepix.client.remote.ProjectStorage;
import com.shufflepix.client.remote.RemoteException;
import com.shufflepix.client.remote.RestClient;
import com.shufflepix.client.remote.ServerApiClient;
import com.shufflepix.common.dto.ProjectDto;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Point2D;
import javafx.geometry.Point3D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.DialogPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MainControllerEditingTest {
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
                Canvas canvas = (Canvas) view.getImageCanvas().getParent().getChildrenUnmodifiable().getLast();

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

                choose(fixture.stage(), "Зберегти на сервері");
                assertFalse(controller.confirmLeavingProject());
                assertEquals(1, errors.size());
                assertTrue(project.isDirty());

                choose(fixture.stage(), "Зберегти на сервері");
                assertTrue(controller.confirmLeavingProject());
                assertFalse(project.isDirty());
                assertTrue(controller.confirmLeavingProject());
            } finally {
                fixture.stage().hide();
            }
            return null;
        });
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
        Point2D point = node.localToScene(x, y);
        node.fireEvent(new MouseEvent(MouseEvent.MOUSE_PRESSED, point.getX(), point.getY(), 0, 0,
                MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, false, false, true,
                new PickResult(node, new Point3D(x, y, 0), 1)));
    }

    private static void key(TextField input, KeyCode code) {
        input.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }

    private record Fixture(Stage stage, MainController controller) {
    }
}
