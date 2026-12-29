package com.yan.keyboard;

import java.util.LinkedHashMap;
import java.util.Map;

/** Reverse a single slip on the keypad (orthogonal neighbors of the 1–9 grid). */
final class SlipModel {
    static final double NEIGHBOR = 3.2;
    static final double MISSING = 3.0;
    static final double REPEAT = 2.4;

    private SlipModel() {}

    static Map<String, Double> reverse(String observed) {
        Map<String, Double> codes = new LinkedHashMap<>();
        switch (observed.length()) {
            case 3:
                for (int i = 0; i <= 3; i++) {
                    for (char d = '1'; d <= '9'; d++) {
                        codes.put(observed.substring(0, i) + d + observed.substring(i), MISSING);
                    }
                }
                break;
            case 4:
                for (int i = 0; i < 4; i++) {
                    int k = observed.charAt(i) - '1';
                    for (int d = 0; d < 9; d++) {
                        if (Math.abs(k / 3 - d / 3) + Math.abs(k % 3 - d % 3) == 1) {
                            codes.put(observed.substring(0, i) + (char) ('1' + d)
                                    + observed.substring(i + 1), NEIGHBOR);
                        }
                    }
                }
                break;
            case 5:
                for (int i = 1; i < 5; i++) {
                    if (observed.charAt(i) == observed.charAt(i - 1)) {
                        codes.put(observed.substring(0, i) + observed.substring(i + 1), REPEAT);
                    }
                }
                break;
            default:
                break;
        }
        return codes;
    }
}
