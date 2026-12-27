package com.jy.notewatermark;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Build;
import android.util.AttributeSet;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;
import android.widget.CheckBox;

/**
 * A 48dp checkbox that speaks the three states a folder can have: none, some, or all of
 * its selectable notes. MaterialCheckBox has no indeterminate state, so the square,
 * check mark and dash are drawn here with the same primary/outline roles as the rest of
 * the picker.
 */
public final class TriStateCheckBox extends View {
    static final int UNCHECKED = 0, PARTIAL = 1, CHECKED = 2;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyph = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path checkPath = new Path();
    private final RectF box = new RectF();
    private int state = UNCHECKED;
    private int primary, outline, onPrimary;
    private float density;
    private ValueAnimator spring;

    public TriStateCheckBox(Context context) { super(context); init(); }
    public TriStateCheckBox(Context context, AttributeSet attrs) { super(context, attrs); init(); }
    public TriStateCheckBox(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle); init();
    }

    private void init() {
        density = getResources().getDisplayMetrics().density;
        fill.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(2f * density);
        glyph.setStyle(Paint.Style.STROKE);
        glyph.setStrokeWidth(2.2f * density);
        glyph.setStrokeCap(Paint.Cap.ROUND);
        glyph.setStrokeJoin(Paint.Join.ROUND);
        primary = 0xFF74570A;
        outline = 0xFF857A69;
        onPrimary = 0xFFFFFFFF;
        setWillNotDraw(false);
    }

    void setColors(int primary, int outline, int onPrimary) {
        this.primary = primary;
        this.outline = outline;
        this.onPrimary = onPrimary;
        invalidate();
    }

    int state() { return state; }

    void setState(int value, boolean animated) {
        if (value < UNCHECKED || value > CHECKED) value = UNCHECKED;
        if (state == value) return;
        state = value;
        if (animated && ValueAnimator.areAnimatorsEnabled()) {
            if (spring != null) spring.cancel();
            spring = ValueAnimator.ofFloat(0.82f, 1f).setDuration(180L);
            spring.setInterpolator(new DecelerateInterpolator(2f));
            spring.addUpdateListener(a -> {
                float scale = (Float) a.getAnimatedValue();
                setScaleX(scale);
                setScaleY(scale);
                invalidate();
            });
            spring.start();
        } else {
            setScaleX(1f);
            setScaleY(1f);
            invalidate();
        }
    }

    @Override protected void onDetachedFromWindow() {
        if (spring != null) spring.cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float size = 20f * density;
        float left = (getWidth() - size) / 2f;
        float top = (getHeight() - size) / 2f;
        float radius = 6f * density;
        box.set(left, top, left + size, top + size);

        if (state == UNCHECKED) {
            stroke.setColor(isEnabled() ? outline : (outline & 0x00FFFFFF) | 0x66000000);
            fill.setColor(0);
            canvas.drawRoundRect(box, radius, radius, fill);
            RectF inset = new RectF(box.left + density, box.top + density,
                    box.right - density, box.bottom - density);
            canvas.drawRoundRect(inset, radius - density, radius - density, stroke);
            return;
        }

        int ink = primary;
        if (Build.VERSION.SDK_INT >= 29) {
            int alpha = Math.round(255 * getAlpha());
            ink = (ink & 0x00FFFFFF) | (alpha << 24);
        }
        fill.setColor(ink);
        canvas.drawRoundRect(box, radius, radius, fill);
        glyph.setColor(onPrimary);
        if (state == PARTIAL) {
            float y = box.centerY();
            canvas.drawLine(box.left + size * 0.26f, y, box.right - size * 0.26f, y, glyph);
        } else {
            checkPath.reset();
            checkPath.moveTo(box.left + size * 0.23f, box.top + size * 0.52f);
            checkPath.lineTo(box.left + size * 0.42f, box.top + size * 0.71f);
            checkPath.lineTo(box.left + size * 0.78f, box.top + size * 0.30f);
            canvas.drawPath(checkPath, glyph);
        }
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(CheckBox.class.getName());
        info.setCheckable(true);
        info.setChecked(state == CHECKED);
        info.setEnabled(isEnabled());
        String stateText = state == CHECKED ? "已全选" : state == PARTIAL ? "部分已选" : "未选";
        if (Build.VERSION.SDK_INT >= 30) info.setStateDescription(stateText);
        else info.setText(stateText);
    }
}
