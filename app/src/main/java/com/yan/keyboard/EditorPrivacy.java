package com.yan.keyboard;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;

final class EditorPrivacy {
    private EditorPrivacy() {}

    static boolean permitsPersonalization(EditorInfo info) {
        return info != null && permitsPersonalization(info.inputType, info.imeOptions);
    }

    static boolean permitsPersonalization(int inputType, int imeOptions) {
        if ((inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT
                || (imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0) return false;
        switch (inputType & InputType.TYPE_MASK_VARIATION) {
            case InputType.TYPE_TEXT_VARIATION_PASSWORD:
            case InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:
            case InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD:
            case InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS:
            case InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS:
            case InputType.TYPE_TEXT_VARIATION_URI:
                return false;
            default:
                return true;
        }
    }
}
