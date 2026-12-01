package com.shufflepix.client.core.shape;

import com.shufflepix.client.core.style.Style;
import javafx.scene.Group;
import javafx.scene.paint.Color;
import javafx.scene.shape.Ellipse;
import javafx.scene.shape.Line;
import javafx.scene.shape.Polyline;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.Shape;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.Text;

public class CanvasPreviewRenderer implements ShapeRenderer {
    private final Group overlay;

    public CanvasPreviewRenderer(Group overlay) {
        this.overlay = overlay;
    }

    public void clear() {
        overlay.getChildren().clear();
    }

    @Override
    public void drawLine(double x1, double y1, double x2, double y2, Style style) {
        addShape(new Line(x1, y1, x2, y2), null, style.strokeColor().toFx(), style.lineWidth());
    }

    @Override
    public void drawRectangle(double x, double y, double width, double height, Style style) {
        addFilledShape(new Rectangle(x, y, width, height), style);
    }

    @Override
    public void drawEllipse(double x, double y, double width, double height, Style style) {
        double radiusX = width / 2;
        double radiusY = height / 2;
        addFilledShape(new Ellipse(x + radiusX, y + radiusY, radiusX, radiusY), style);
    }

    @Override
    public void drawPolyline(double[] xs, double[] ys, Style style) {
        addShape(polyline(xs, ys), null, style.strokeColor().toFx(), style.lineWidth());
    }

    @Override
    public void drawText(double x, double y, String text, Style style) {
        Text label = new Text(x, y, text);
        label.setFont(Font.font(style.fontFamily(), style.fontSize()));
        label.setFill(style.strokeColor().toFx());
        overlay.getChildren().add(label);
    }

    @Override
    public void erasePolyline(double[] xs, double[] ys, double width) {
        addShape(polyline(xs, ys), null, Color.rgb(128, 128, 128, 0.5), width);
    }

    private void addFilledShape(Shape shape, Style style) {
        Color fill = style.isFilled() ? style.fillColor().toFx() : null;
        addShape(shape, fill, style.strokeColor().toFx(), style.lineWidth());
    }

    private void addShape(Shape shape, Color fill, Color stroke, double width) {
        shape.setFill(fill);
        shape.setStroke(stroke);
        shape.setStrokeWidth(width);
        shape.setStrokeLineCap(StrokeLineCap.ROUND);
        overlay.getChildren().add(shape);
    }

    private static Polyline polyline(double[] xs, double[] ys) {
        double[] points = new double[xs.length * 2];
        for (int i = 0; i < xs.length; i++) {
            points[2 * i] = xs[i];
            points[2 * i + 1] = ys[i];
        }
        return new Polyline(points);
    }
}
