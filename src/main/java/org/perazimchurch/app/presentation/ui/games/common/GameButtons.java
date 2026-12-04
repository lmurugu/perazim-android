package org.perazimchurch.app.presentation.ui.games.common;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;

import org.perazimchurch.app.ui.theme.GlassKit;
import org.perazimchurch.app.ui.theme.PerazimTheme;
import org.perazimchurch.app.ui.theme.SoftShadow;

/**
 * Drawn game buttons: a rounded gradient pill with a soft glow ring. Drawn in code, not a bitmap, so no
 * dark square shows behind the rounded corners. Matches the hub cards: purple or orange, glow, rounded corners.
 */
public final class GameButtons {

    private GameButtons() { }

    /** A pill for a game button. {@code primary} true is orange with the Give orb's glow, false is purple. */
    public static android.graphics.drawable.Drawable drawn(Context context, boolean primary) {
        float density = context.getResources().getDisplayMetrics().density;
        int top = primary ? 0xFFE88636 : 0xFFB98CFF;
        int bottom = primary ? 0xFFC06119 : 0xFF5B2A86;
        GradientDrawable glow = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{top, bottom});
        glow.setCornerRadius(999f * density);
        glow.setStroke(Math.round(1.5f * density), primary ? 0x66E88636 : 0x66E3CCFF);

        // Lower edge gives the chunky pressed look.
        GradientDrawable edge = new GradientDrawable();
        edge.setCornerRadius(999f * density);
        edge.setColor(primary ? 0xFF8A3600 : 0xFF2D1450);
        LayerDrawable pill = new LayerDrawable(new android.graphics.drawable.Drawable[]{edge, glow});
        pill.setLayerInset(1, 0, 0, 0, Math.round(5 * density));

        ColorStateList ripple = ColorStateList.valueOf(0x33FFFFFF);
        RippleDrawable face = new RippleDrawable(ripple, pill, null);
        return primary ? orangeGlow(context, face, 999f) : face;
    }

    /**
     * The Give orb's orange glow behind a primary game button: MainActivity uses alpha 0.5, 8 dp down and
     * 22 dp blur in light mode, alpha 0.8, no offset and 30 dp blur in dark mode. Wraps the button's face, so
     * the glow follows its rounded corners (a plain shadow of a ripple would come out square).
     */
    public static android.graphics.drawable.Drawable orangeGlow(Context context,
            android.graphics.drawable.Drawable face, float radiusDp) {
        float density = context.getResources().getDisplayMetrics().density;
        boolean light = GlassKit.light();
        int color = GlassKit.withAlpha(GlassKit.ORANGE, light ? 0.5f : 0.8f);
        return new SoftShadow(face, color, (light ? 8f : 0f) * density, (light ? 22f : 30f) * density,
                radiusDp * density);
    }
}
