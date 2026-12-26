package com.zero.livetv;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

/** Shared palette. Default: light warm cream/peach with white cards. Optional dark. */
public class Ui {
    public static boolean dark(Context c) {
        return c.getSharedPreferences("livetv", Context.MODE_PRIVATE).getBoolean("dark", false);
    }
    public static void setDark(Context c, boolean d) {
        c.getSharedPreferences("livetv", Context.MODE_PRIVATE).edit().putBoolean("dark", d).apply();
    }
    public static int bgTop(boolean d)    { return Color.parseColor(d ? "#241a2e" : "#fff3e0"); }
    public static int bgBottom(boolean d) { return Color.parseColor(d ? "#171221" : "#ffe4ec"); }
    public static int card(boolean d)     { return Color.parseColor(d ? "#2e2440" : "#ffffff"); }
    public static int text(boolean d)     { return Color.parseColor(d ? "#f5eefc" : "#33241a"); }
    public static int sub(boolean d)      { return Color.parseColor(d ? "#b9a8cc" : "#8a7364"); }
    public static int accent()            { return Color.parseColor("#ff6b35"); }
    public static int accent2()           { return Color.parseColor("#e91e63"); }
    public static int chipBg(boolean d)   { return Color.parseColor(d ? "#3a2d52" : "#ffffff"); }

    public static GradientDrawable pageBg(boolean d) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{bgTop(d), bgBottom(d)});
        return g;
    }
    public static GradientDrawable headerBg() {
        return new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#ff8a3d"), Color.parseColor("#ff4e7a"),
                        Color.parseColor("#8e44ad")});
    }
    public static GradientDrawable rounded(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(radiusPx);
        return g;
    }
    public static GradientDrawable pill(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(999f);
        return g;
    }
    public static GradientDrawable posterPlaceholder(String name) {
        int[] palettes = {0xFFFF8A3D, 0xFFFF4E7A, 0xFF8E44AD, 0xFF2196F3, 0xFF009688, 0xFFFF5722};
        int c1 = palettes[Math.abs(name == null ? 0 : name.hashCode()) % palettes.length];
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{c1, Color.parseColor("#ffd54f")});
        g.setCornerRadius(28f);
        return g;
    }
    public static void cardStyle(View v, boolean d, float radiusPx) {
        v.setBackground(rounded(card(d), radiusPx));
        v.setElevation(6f);
    }
}
