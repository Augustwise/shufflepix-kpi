package com.shufflepix.common.image;

import java.util.Map;

/** An effect that transforms each visible pixel independently. */
public abstract class PointEffect implements PixelEffect {
    @Override
    public final void apply(int[] argb, int width, int height, Map<String, Object> parameters) {
        for (int i = 0; i < argb.length; i++) {
            if ((argb[i] >>> 24) != 0) {
                argb[i] = transform(argb[i], parameters);
            }
        }
    }

    protected abstract int transform(int argb, Map<String, Object> parameters);
}
