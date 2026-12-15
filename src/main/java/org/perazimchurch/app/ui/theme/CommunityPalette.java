package org.perazimchurch.app.ui.theme;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;

/**
 * Colours for the Community tab's spaces, councils and departments.
 * Purple marks leadership and the primary choice; orange marks actions and unread badges
 * (from Levi's "Church community app design"). Surfaces and text follow the app theme.
 */
public final class CommunityPalette {
    private CommunityPalette() { }

    public static final int PURPLE = PerazimTheme.COLOR_PURPLE_BRAND;
    public static final int ORANGE = PerazimTheme.COLOR_ORANGE_BRAND;
    /** Purple that reads on the app's dark surfaces. */
    public static final int PURPLE_TEXT = PerazimTheme.COLOR_PURPLE_SOFT;
    public static final int PURPLE_TINT = PerazimTheme.COLOR_PURPLE_GHOST;
    public static final int ORANGE_TINT = Color.parseColor("#FCEBDD");
    public static final int TEXT = PerazimTheme.COLOR_TEXT_PRIMARY;
    public static final int MUTED = PerazimTheme.COLOR_TEXT_SECONDARY;
    public static final int CARD = PerazimTheme.COLOR_SURFACE_2;
    public static final int STROKE = PerazimTheme.COLOR_STROKE;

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
