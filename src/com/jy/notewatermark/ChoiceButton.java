package com.jy.notewatermark;

import android.content.Context;
import android.util.AttributeSet;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.RadioButton;

import com.google.android.material.button.MaterialButton;

/**
 * A connected-group button that is one option of a single choice, announced as a radio
 * button with its place in the group. MaterialButton's own node is a checked button;
 * the single-choice role belongs here.
 */
public final class ChoiceButton extends MaterialButton {
    private int position;
    private boolean showingIcon;

    public ChoiceButton(Context context) { super(context); }
    public ChoiceButton(Context context, AttributeSet attrs) { super(context, attrs); }
    public ChoiceButton(Context context, AttributeSet attrs, int defStyle) { super(context, attrs, defStyle); }

    void setPosition(int position) { this.position = position; }

    /**
     * The check mark only exists on the chosen option, so the two resting labels stay
     * optically centred instead of reserving room for an invisible glyph.
     */
    @Override public void setChecked(boolean checked) {
        super.setChecked(checked);
        if (showingIcon == checked) return;
        showingIcon = checked;
        setIconResource(checked ? R.drawable.ic_check : 0);
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(RadioButton.class.getName());
        info.setCheckable(true);
        info.setChecked(isChecked());
        info.setCollectionItemInfo(AccessibilityNodeInfo.CollectionItemInfo.obtain(
                position, 1, 0, 1, false, isChecked()));
    }
}
