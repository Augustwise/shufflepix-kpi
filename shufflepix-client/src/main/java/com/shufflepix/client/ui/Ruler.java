package com.shufflepix.client.ui;

import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

/**
 * Шкала в пікселях зображення вздовж краю полотна. Поділки збігаються з лініями сітки.
 */
class Ruler extends Region {
    static final double HEIGHT = 20;
    static final double WIDTH = 34;
    private static final int MINOR_TICKS_PER_STEP = 5;
    private static final double MINOR_TICK_LENGTH = 5;
    private static final double MIN_LABEL_SPACING = 40;
    private static final Color BACKGROUND = Color.web("#f4f4f4");
    private static final Color TICK = Color.web("#777777");
    private static final Color TEXT = Color.web("#333333");
    private static final Font LABEL_FONT = Font.font(10);

    private final boolean horizontal;
    private final CanvasView view;
    private final Canvas canvas = new Canvas();

    Ruler(Orientation orientation, CanvasView view) {
        this.horizontal = orientation == Orientation.HORIZONTAL;
        this.view = view;
        setMinSize(horizontal ? 0 : WIDTH, horizontal ? HEIGHT : 0);
        setPrefSize(horizontal ? 0 : WIDTH, horizontal ? HEIGHT : 0);
        canvas.setManaged(false);
        canvas.widthProperty().bind(widthProperty());
        canvas.heightProperty().bind(heightProperty());
        getChildren().add(canvas);

        // The transform changes on zoom, scrolling and layout
        Canvas image = view.getImageCanvas();
        image.localToSceneTransformProperty().addListener((o, a, b) -> redraw());
        localToSceneTransformProperty().addListener((o, a, b) -> redraw());
        image.widthProperty().addListener((o, a, b) -> redraw());
        image.heightProperty().addListener((o, a, b) -> redraw());
        widthProperty().addListener((o, a, b) -> redraw());
        heightProperty().addListener((o, a, b) -> redraw());
    }

    private void redraw() {
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.setFill(BACKGROUND);
        gc.fillRect(0, 0, getWidth(), getHeight());
        gc.setStroke(TICK);
        gc.setLineWidth(1);
        gc.setFont(LABEL_FONT);
        gc.setTextBaseline(VPos.TOP);

        Canvas image = view.getImageCanvas();
        Point2D start = sceneToLocal(image.localToScene(0, 0));
        double origin = horizontal ? start.getX() : start.getY();
        double visible = horizontal ? getWidth() : getHeight();
        double thickness = horizontal ? getHeight() : getWidth();
        double imageSize = horizontal ? image.getWidth() : image.getHeight();
        double zoom = view.getZoom();
        int step = view.getGridStep();
        int minorStep = step / MINOR_TICKS_PER_STEP;
        int labelStep = step * zoom >= MIN_LABEL_SPACING ? step : step * 2;

        int first = (int) Math.max(0, Math.floor(-origin / zoom / labelStep)) * labelStep;
        for (int value = first; value <= imageSize; value += minorStep) {
            double position = Math.floor(origin + value * zoom) + 0.5;
            if (position > visible) {
                break;
            }
            boolean labelled = value % labelStep == 0;
            double length = labelled ? thickness : value % step == 0 ? thickness / 2 : MINOR_TICK_LENGTH;
            if (horizontal) {
                gc.strokeLine(position, thickness - length, position, thickness);
            } else {
                gc.strokeLine(thickness - length, position, thickness, position);
            }
            if (labelled) {
                gc.setFill(TEXT);
                gc.fillText(Integer.toString(value), horizontal ? position + 2.5 : 2, horizontal ? 1 : position + 1.5);
            }
        }
    }
}
