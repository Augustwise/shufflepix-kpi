package com.shufflepix.client.core.tool;

import com.shufflepix.client.core.shape.EllipseShape;
import com.shufflepix.client.core.shape.LineShape;
import com.shufflepix.client.core.shape.Primitive;
import com.shufflepix.client.core.shape.RectangleShape;
import com.shufflepix.client.core.shape.ShapeRenderer;
import com.shufflepix.client.core.style.Style;

import java.util.Objects;

public class ShapeTool implements Tool {
    @FunctionalInterface
    public interface ShapeCreator {
        Primitive create(ShapeRenderer renderer, Style style, double x1, double y1, double x2, double y2);
    }

    private final String name;
    private final ShapeCreator creator;
    private double startX;
    private double startY;
    private Primitive current;
    private boolean active;

    public ShapeTool(String name, ShapeCreator creator) {
        this.name = Objects.requireNonNull(name, "name");
        this.creator = Objects.requireNonNull(creator, "creator");
    }

    public static ShapeTool line() {
        return new ShapeTool("Лінія", LineShape::new);
    }

    public static ShapeTool rectangle() {
        return new ShapeTool("Прямокутник", RectangleShape::between);
    }

    public static ShapeTool ellipse() {
        return new ShapeTool("Еліпс", EllipseShape::between);
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public void onPress(ToolContext ctx, double x, double y) {
        startX = x;
        startY = y;
        current = null;
        active = true;
    }

    @Override
    public void onDrag(ToolContext ctx, double x, double y) {
        if (!active) {
            return;
        }
        current = creator.create(ctx.getPreview(), ctx.getCurrentStyle(), startX, startY, x, y);
        ctx.getPreview().clear();
        current.draw();
    }

    @Override
    public void onRelease(ToolContext ctx, double x, double y) {
        if (!active) {
            return;
        }
        onDrag(ctx, x, y);
        active = false;
        ctx.getPreview().clear();
        ctx.commit(current);
        current = null;
    }

    @Override
    public void onCancel(ToolContext ctx) {
        active = false;
        current = null;
        Tool.super.onCancel(ctx);
    }
}
