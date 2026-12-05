package com.slowdns.connect;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.widget.Button;

/** Keeps the power glyph on the button's own drawing layer, including disabled/pressed states. */
final class PowerButton extends Button {
    private final Drawable power;
    private final int iconSize;
    private final int iconOffset;

    PowerButton(Context context) {
        super(context);
        power = context.getDrawable(R.drawable.ic_power).mutate();
        float density = getResources().getDisplayMetrics().density;
        iconSize = Math.round(36 * density);
        iconOffset = Math.round(16 * density);
        setStateListAnimator(null);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int left = (getWidth() - iconSize) / 2;
        int top = (getHeight() - iconSize) / 2 - iconOffset;
        power.setBounds(left, top, left + iconSize, top + iconSize);
        power.draw(canvas);
    }
}
