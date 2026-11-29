package com.shufflepix.client.core;

import com.shufflepix.client.core.style.Color;
import com.shufflepix.client.core.style.Style;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StyleTest {
    @Test
    void tracksFillStateAndValidatesRequiredFields() {
        Style strokeOnly = new Style(Color.BLACK, null, 2, "System", 16);
        Style filled = new Style(Color.BLACK, Color.WHITE, 2, "System", 16);

        assertFalse(strokeOnly.isFilled());
        assertTrue(filled.isFilled());
        assertEquals(new Style(new Color(0, 0, 0, 255), null, 2, "System", 16), strokeOnly);

        assertThrows(NullPointerException.class, () -> new Style(null, null, 2, "System", 16));
        assertThrows(NullPointerException.class, () -> new Style(Color.BLACK, null, 2, null, 16));
    }

    @Test
    void colorHexRoundTrip() {
        Color c = Color.fromHex("#12AB34CD");
        assertEquals(new Color(0x12, 0xAB, 0x34, 0xCD), c);
        assertEquals("#12AB34CD", c.toHex());
    }
}
