package com.linuxiso;

import javafx.scene.control.ButtonType;
import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AppTest {
    @Test
    void applicationUsesEnglishControlsWithoutChangingNumberFormat() {
        Locale original = Locale.getDefault();
        Locale display = Locale.getDefault(Locale.Category.DISPLAY);
        Locale format = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(Locale.ITALIAN);
            Locale.setDefault(Locale.Category.FORMAT, Locale.GERMANY);
            new App().init();

            assertEquals(Locale.ENGLISH, Locale.getDefault());
            assertEquals(Locale.GERMANY, Locale.getDefault(Locale.Category.FORMAT));
            assertEquals("Cancel", ButtonType.CANCEL.getText());
            assertEquals("OK", ButtonType.OK.getText());
            assertEquals("1,5", String.format("%.1f", 1.5));
        } finally {
            Locale.setDefault(original);
            Locale.setDefault(Locale.Category.DISPLAY, display);
            Locale.setDefault(Locale.Category.FORMAT, format);
        }
    }
}
