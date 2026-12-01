package com.shufflepix.client.core.tool;

import java.util.Comparator;
import java.util.List;
import java.util.ServiceLoader;

public final class ToolRegistry {
    private ToolRegistry() {
    }

    public static List<Tool> createTools() {
        return ServiceLoader.load(Tool.class, Tool.class.getClassLoader()).stream()
                .map(ServiceLoader.Provider::get)
                .sorted(Comparator.comparingInt(Tool::getOrder).thenComparing(Tool::getName))
                .toList();
    }
}
