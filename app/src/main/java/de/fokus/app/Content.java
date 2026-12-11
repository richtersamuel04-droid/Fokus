package de.fokus.app;

import java.time.LocalDate;

/** Akzentfarben. */
final class Content {
    private Content() {}

    // Neue Farben immer hinten anhängen: gespeichert wird nur die Position.
    static final String[] COLOR_NAMES = {"Grün", "Minze", "Ozean", "Lila", "Gold", "Weiß",
            "Neongrün", "Limette", "Türkis", "Blau", "Violett", "Pink", "Rot", "Orange", "Gelb"};
    static final int[] COLORS = {0xFF3DDC84, 0xFF4DD0A8, 0xFF4FC3F7, 0xFFB388FF, 0xFFE6C36A, 0xFFE0E0E0,
            0xFF00E676, 0xFFC6FF00, 0xFF00E5FF, 0xFF2F80FF, 0xFF8C5CFF, 0xFFFF2D95, 0xFFFF3B30, 0xFFFF6D00, 0xFFFFD600};

    static int autoColorIndex() {
        LocalDate d = LocalDate.now();
        return (d.getDayOfYear() + d.getYear() * 3) % COLORS.length;
    }
}
