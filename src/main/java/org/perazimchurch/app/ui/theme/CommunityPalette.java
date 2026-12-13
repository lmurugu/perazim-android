package org.perazimchurch.app.ui.theme;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;

/**
 * Colours for the Community tab, from Levi's "Church community app design".
 * Purple marks leadership and the primary choice; orange marks actions and unread badges.
 */
public final class CommunityPalette {
    private CommunityPalette() { }

    public static final int BACKGROUND = Color.parseColor("#FBF8F5");
    public static final int TEXT = Color.parseColor("#1E1523");
    public static final int MUTED = Color.parseColor("#5E5263");
    public static final int PURPLE = Color.parseColor("#681A7D");
    public static final int ORANGE = Color.parseColor("#E17D2F");
    public static final int CARD = Color.WHITE;
    public static final int STROKE = Color.parseColor("#EAE2EC");
    public static final int PURPLE_TINT = Color.parseColor("#F1E6F4");
    public static final int ORANGE_TINT = Color.parseColor("#FCEBDD");

    /** Rounded card (18 to 20 dp radius in the design). */
    public static GradientDrawable rounded(int fill, int radiusPx, int strokeColor, int strokePx) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(radiusPx);
        if (strokePx > 0) shape.setStroke(strokePx, strokeColor);
        return shape;
    }

    public static GradientDrawable circle(int fill, int strokeColor, int strokePx) {
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(fill);
        if (strokePx > 0) shape.setStroke(strokePx, strokeColor);
        return shape;
    }
}
