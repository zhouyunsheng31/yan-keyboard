package com.yan.keyboard;

/** Nine-key design units; widths scale to the measured IME, not to a fixed device density. */
final class KeyboardGeometry {
    static final int WIDTH = 1080;
    static final int HEIGHT = 628;
    static final int SIDE = 181;
    static final int DIGIT = 210;
    static final int SMALL = 140;
    static final int SPACE = 350;
    static final int X_INSET = 12;
    static final int X_GAP = 16;
    static final int Y_INSET = 12;
    static final int Y_GAP = 8;
    static final int ROW_HEIGHT = 140;
    static final int BOTTOM_HEIGHT = 139;
    static final int CORNER = 16;
    static final int SHADOW = 3;

    private KeyboardGeometry() { }

    static int preferredHeight(int width, int displayHeight) {
        // On short screens (landscape / multi-window), leave room for the editor.
        return Math.max(1, Math.round(Math.min(width * (HEIGHT / (float) WIDTH),
                displayHeight * 0.46f)));
    }

    static float rowTop(int row) {
        return Y_INSET + row * (ROW_HEIGHT + Y_GAP);
    }
}
