package com.shufflepix.client.ui.dialog;

import com.shufflepix.common.image.BlurPixels;
import com.shufflepix.common.image.PixelEffects;
import javafx.scene.image.Image;
import javafx.stage.Window;

public class BlurDialog extends EffectDialog<Integer> {
    public BlurDialog(Window owner) {
        this(owner, null);
    }

    public BlurDialog(Window owner, Image sourceImage) {
        super(owner, PixelEffects.find(BlurPixels.CODE).orElseThrow(), sourceImage,
                parameters -> (Integer) parameters.get(BlurPixels.PARAM_RADIUS));
    }
}
