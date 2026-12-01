package com.shufflepix.client.core.tool;

/**
 * A stateful drawing tool. Register a public no-argument implementation in
 * META-INF/services/com.shufflepix.client.core.tool.Tool.
 */
public interface Tool {
    String getName();

    default String getId() {
        return getClass().getName();
    }

    default int getOrder() {
        return 1000;
    }

    void onPress(ToolContext ctx, double x, double y);

    void onDrag(ToolContext ctx, double x, double y);

    void onRelease(ToolContext ctx, double x, double y);

    default void onCancel(ToolContext ctx) {
        ctx.getPreview().clear();
    }
}
