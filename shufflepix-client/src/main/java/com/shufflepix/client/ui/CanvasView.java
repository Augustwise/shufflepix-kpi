package com.shufflepix.client.ui;

import com.shufflepix.client.core.Editor;
import com.shufflepix.client.core.model.Layer;
import com.shufflepix.client.core.model.Project;
import com.shufflepix.client.core.shape.CanvasPreviewRenderer;
import com.shufflepix.client.core.shape.TextLabel;
import com.shufflepix.client.core.style.Style;
import javafx.event.EventHandler;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.scene.Group;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.paint.ImagePattern;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.Rectangle;
import javafx.scene.transform.Scale;

import java.util.function.Consumer;

public class CanvasView extends StackPane {
    public static final double MIN_ZOOM = 0.1;
    public static final double MAX_ZOOM = 8.0;
    private static final int CHECKER_SIZE = 8;
    private static final int[] GRID_STEPS = {10, 50, 100, 500};
    private static final double MIN_GRID_CELL_ON_SCREEN = 25;
    public static final ImagePattern CHECKERBOARD = checkerboard(CHECKER_SIZE, 0xFFDCDCDC);

    private final Editor editor;
    private final ScrollPane scrollPane;
    private final Canvas imageCanvas = new Canvas();
    private final Path grid = new Path();
    private final Scale scale = new Scale(1, 1);
    private final EventHandler<MouseEvent> outsideTextPress = this::onScenePressed;
    private Consumer<RuntimeException> errorHandler = e -> { throw e; };
    private Runnable onHiddenLayer = () -> { };
    private double zoom = 1.0;
    private int redrawCount;
    private TextInput textInput;
    private Point2D dragOffset;

    public CanvasView(Editor editor, ScrollPane scrollPane) {
        this.editor = editor;
        this.scrollPane = scrollPane;
        Group previewOverlay = new Group();
        previewOverlay.setMouseTransparent(true);
        previewOverlay.setClip(canvasClip());
        grid.setMouseTransparent(true);
        grid.setStroke(Color.gray(0.5, 0.5));
        grid.setClip(canvasClip());
        Group group = new Group(imageCanvas, previewOverlay, grid);
        group.getTransforms().add(scale);
        getChildren().add(new Group(group));
        editor.setPreview(new CanvasPreviewRenderer(previewOverlay));
        editor.setTextInputHandler(this::showTextInput);

        sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (oldScene != null) {
                oldScene.removeEventFilter(MouseEvent.MOUSE_PRESSED, outsideTextPress);
                cancelTextInput();
            }
            if (newScene != null) {
                newScene.addEventFilter(MouseEvent.MOUSE_PRESSED, outsideTextPress);
            }
        });

        imageCanvas.addEventHandler(MouseEvent.MOUSE_PRESSED, this::onPressed);
        imageCanvas.addEventHandler(MouseEvent.MOUSE_DRAGGED, this::onDragged);
        imageCanvas.addEventHandler(MouseEvent.MOUSE_RELEASED, this::onReleased);
        resizeToProject();
    }

    public void redraw() {
        Project project = editor.getProject();
        if (textInput != null && textInput.project() != project) {
            cancelTextInput();
        }
        if (imageCanvas.getWidth() != project.getWidth() || imageCanvas.getHeight() != project.getHeight()) {
            resizeToProject();
        }
        GraphicsContext gc = imageCanvas.getGraphicsContext2D();
        gc.setGlobalAlpha(1.0);
        gc.setFill(CHECKERBOARD);
        gc.fillRect(0, 0, imageCanvas.getWidth(), imageCanvas.getHeight());
        for (Layer layer : project.getLayers()) {
            if (layer.isVisible()) {
                try {
                    Image rendered = layer.getRendered().getImage();
                    gc.setGlobalAlpha(layer.getOpacity());
                    gc.drawImage(rendered, 0, 0);
                } catch (RuntimeException ex) {
                    gc.setGlobalAlpha(1.0);
                    errorHandler.accept(ex);
                }
            }
        }
        gc.setGlobalAlpha(1.0);
        redrawCount++;
    }

    int getRedrawCount() {
        return redrawCount;
    }

    Canvas getImageCanvas() {
        return imageCanvas;
    }

    public double getZoom() {
        return zoom;
    }

    public void setZoom(double zoom) {
        this.zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom));
        scale.setX(this.zoom);
        scale.setY(this.zoom);
        updateGrid();
    }

    public void setGridVisible(boolean visible) {
        grid.setVisible(visible);
    }

    public int getGridStep() {
        for (int step : GRID_STEPS) {
            if (step * zoom >= MIN_GRID_CELL_ON_SCREEN) {
                return step;
            }
        }
        return GRID_STEPS[GRID_STEPS.length - 1];
    }

    Path getGrid() {
        return grid;
    }

    private void updateGrid() {
        double width = imageCanvas.getWidth();
        double height = imageCanvas.getHeight();
        int step = getGridStep();
        // Keep lines one screen pixel wide and aligned to the pixel grid at any zoom.
        double lineWidth = 1 / zoom;
        double offset = lineWidth / 2;
        grid.setStrokeWidth(lineWidth);
        grid.getElements().clear();
        for (int x = step; x < width; x += step) {
            grid.getElements().addAll(new MoveTo(x + offset, 0), new LineTo(x + offset, height));
        }
        for (int y = step; y < height; y += step) {
            grid.getElements().addAll(new MoveTo(0, y + offset), new LineTo(width, y + offset));
        }
    }

    private Rectangle canvasClip() {
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(imageCanvas.widthProperty());
        clip.heightProperty().bind(imageCanvas.heightProperty());
        return clip;
    }

    public void setErrorHandler(Consumer<RuntimeException> errorHandler) {
        this.errorHandler = errorHandler;
    }

    public void setOnHiddenLayer(Runnable onHiddenLayer) {
        this.onHiddenLayer = onHiddenLayer;
    }

    private void showTextInput(double x, double y) {
        cancelTextInput();
        TextField field = new TextField();
        field.setAccessibleText("Текст на полотні");
        field.setPrefColumnCount(14);
        field.setManaged(false);
        field.setOnAction(e -> {
            commitTextInput();
            e.consume();
        });
        field.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                cancelTextInput();
                e.consume();
            }
        });
        Project project = editor.getProject();
        Label handle = new Label("✥");
        handle.setAccessibleText("Перемістити підпис");
        handle.setTooltip(new Tooltip("Перетягніть, щоб перемістити підпис"));
        handle.setCursor(Cursor.MOVE);
        handle.setManaged(false);
        handle.setStyle("-fx-background-color: -fx-control-inner-background; -fx-padding: 0 5;");
        handle.setOnMousePressed(e -> {
            if (e.getButton() == MouseButton.PRIMARY) {
                dragOffset = imageCanvas.sceneToLocal(e.getSceneX(), e.getSceneY()).subtract(textInput.anchor());
                field.requestFocus();
                e.consume();
            }
        });
        handle.setOnMouseDragged(e -> {
            if (dragOffset != null && e.isPrimaryButtonDown()) {
                Point2D point = imageCanvas.sceneToLocal(e.getSceneX(), e.getSceneY()).subtract(dragOffset);
                Point2D anchor = new Point2D(Math.clamp(point.getX(), 0, project.getWidth() - 1),
                        Math.clamp(point.getY(), 0, project.getHeight() - 1));
                textInput = textInput.at(anchor);
                positionTextInput();
                e.consume();
            }
        });
        handle.setOnMouseReleased(e -> {
            dragOffset = null;
            e.consume();
        });
        textInput = new TextInput(field, handle, project, project.getActiveLayer(), editor.getCurrentStyle(),
                new Point2D(x, y));
        getChildren().addAll(field, handle);
        field.applyCss();
        handle.applyCss();
        positionTextInput();
        field.requestFocus();
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        if (textInput != null) {
            positionTextInput();
        }
    }

    private void positionTextInput() {
        TextField field = textInput.field();
        Label handle = textInput.handle();
        double handleWidth = handle.prefWidth(-1);
        Point2D anchor = sceneToLocal(imageCanvas.localToScene(textInput.anchor()));
        double width = field.prefWidth(-1);
        double height = field.prefHeight(-1);
        double x = anchor.getX();
        double y = anchor.getY() - field.getBaselineOffset();

        Bounds viewport = scrollPane.getViewportBounds();
        if (viewport.getWidth() > 0 && viewport.getHeight() > 0) {
            Insets insets = scrollPane.getInsets();
            Point2D origin = sceneToLocal(scrollPane.localToScene(insets.getLeft(), insets.getTop()));
            handleWidth = Math.min(handleWidth, viewport.getWidth());
            width = Math.min(width, viewport.getWidth() - handleWidth);
            height = Math.min(height, viewport.getHeight());
            x = Math.clamp(x, origin.getX(), origin.getX() + (viewport.getWidth() - handleWidth - width));
            y = Math.clamp(y, origin.getY(), origin.getY() + (viewport.getHeight() - height));
        }
        field.resizeRelocate(x, y, width, height);
        handle.resizeRelocate(x + width, y, handleWidth, height);
    }

    private void onScenePressed(MouseEvent e) {
        if (textInput == null) {
            return;
        }
        Node target = e.getTarget() instanceof Node node ? node : null;
        for (Node node = target; node != null; node = node.getParent()) {
            if (node == textInput.field() || node == textInput.handle()) {
                return;
            }
        }
        if (target == imageCanvas && e.getButton() == MouseButton.PRIMARY) {
            e.consume();
        }
        commitTextInput();
    }

    void commitTextInput() {
        TextInput input = textInput;
        if (input == null) {
            return;
        }
        String text = input.field().getText();
        cancelTextInput();
        if (!text.isBlank() && editor.getProject() == input.project()
                && input.project().getActiveLayer() == input.layer() && input.layer().isVisible()) {
            safely(() -> editor.commit(new TextLabel(editor.getPreview(), input.style(),
                    input.anchor().getX(), input.anchor().getY(), text)));
        }
    }

    void cancelTextInput() {
        if (textInput != null) {
            TextInput input = textInput;
            textInput = null;
            dragOffset = null;
            getChildren().removeAll(input.field(), input.handle());
        }
    }

    private void resizeToProject() {
        Project project = editor.getProject();
        imageCanvas.setWidth(project.getWidth());
        imageCanvas.setHeight(project.getHeight());
        updateGrid();
        editor.getPreview().clear();
    }

    private void onPressed(MouseEvent e) {
        if (e.getButton() != MouseButton.PRIMARY) {
            return;
        }
        if (!editor.canDrawOnActiveLayer()) {
            onHiddenLayer.run();
            return;
        }
        safely(() -> editor.getTool().onPress(editor, e.getX(), e.getY()));
        if (textInput != null) {
            // Keep the scroll pane from taking focus back from the text field.
            e.consume();
        }
    }

    private void onDragged(MouseEvent e) {
        if (e.isPrimaryButtonDown() && editor.canDrawOnActiveLayer()) {
            safely(() -> editor.getTool().onDrag(editor, e.getX(), e.getY()));
        }
    }

    private void onReleased(MouseEvent e) {
        if (e.getButton() == MouseButton.PRIMARY && editor.canDrawOnActiveLayer()) {
            safely(() -> editor.getTool().onRelease(editor, e.getX(), e.getY()));
        }
    }

    private void safely(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException ex) {
            editor.getPreview().clear();
            errorHandler.accept(ex);
        }
    }

    private record TextInput(TextField field, Label handle, Project project, Layer layer, Style style, Point2D anchor) {
        TextInput at(Point2D point) {
            return new TextInput(field, handle, project, layer, style, point);
        }
    }

    public static ImagePattern checkerboard(int cellSize, int darkArgb) {
        int tile = cellSize * 2;
        WritableImage img = new WritableImage(tile, tile);
        PixelWriter writer = img.getPixelWriter();
        for (int y = 0; y < tile; y++) {
            for (int x = 0; x < tile; x++) {
                boolean light = ((x / cellSize) + (y / cellSize)) % 2 == 0;
                writer.setArgb(x, y, light ? 0xFFFFFFFF : darkArgb);
            }
        }
        return new ImagePattern(img, 0, 0, tile, tile, false);
    }
}
