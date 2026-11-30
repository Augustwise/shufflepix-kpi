package com.shufflepix.client.core.history;

import com.shufflepix.client.core.image.LayerImage;
import com.shufflepix.client.core.image.RasterImage;
import com.shufflepix.client.core.model.Layer;
import com.shufflepix.client.core.model.Project;
import com.shufflepix.client.core.shape.LayerPixelRenderer;
import com.shufflepix.client.core.shape.Primitive;

public class DrawCommand implements Command {
    private final Project project;
    private final Layer layer;
    private final Primitive primitive;
    private LayerImage before;
    private LayerImage after;

    public DrawCommand(Project project, Layer layer, Primitive primitive) {
        this.project = project;
        this.layer = layer;
        this.primitive = primitive;
    }

    @Override
    public String getName() {
        return "Малювання";
    }

    @Override
    public void execute() {
        before = layer.getContent();
        RasterImage target = RasterImage.of(before.getImage());
        primitive.setRenderer(new LayerPixelRenderer(target));
        primitive.draw();
        after = target;
        redo();
    }

    @Override
    public void redo() {
        layer.setContent(after);
        project.markDirty();
    }

    @Override
    public void undo() {
        layer.setContent(before);
        project.markDirty();
    }
}
