package com.yan.keyboard;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class KeyboardGeometryTest {
    @Test public void nineKeyRowsAndBottomBarUseTheWholeReferenceWidth() {
        int spaceForCaps = KeyboardGeometry.WIDTH - 2 * KeyboardGeometry.X_INSET
                - 4 * KeyboardGeometry.X_GAP;
        assertEquals(spaceForCaps, 2 * KeyboardGeometry.SIDE + 3 * KeyboardGeometry.DIGIT);
        assertEquals(spaceForCaps, 2 * KeyboardGeometry.SIDE + 2 * KeyboardGeometry.SMALL
                + KeyboardGeometry.SPACE);
    }

    @Test public void rowsAreSeparatedAndTheBottomShadowFits() {
        for (int r = 0; r < 3; r++) {
            assertEquals(KeyboardGeometry.Y_GAP, KeyboardGeometry.rowTop(r + 1)
                    - KeyboardGeometry.rowTop(r) - KeyboardGeometry.ROW_HEIGHT, 0f);
        }
        assertTrue(KeyboardGeometry.rowTop(3) + KeyboardGeometry.BOTTOM_HEIGHT
                + KeyboardGeometry.SHADOW < KeyboardGeometry.HEIGHT);
    }

    @Test public void heightScalesWithMeasuredWidthAndIsCappedOnShortDisplays() {
        assertEquals(628, KeyboardGeometry.preferredHeight(1080, 1920));
        assertEquals(314, KeyboardGeometry.preferredHeight(540, 1920));
        assertEquals(460, KeyboardGeometry.preferredHeight(2000, 1000));
    }
}
