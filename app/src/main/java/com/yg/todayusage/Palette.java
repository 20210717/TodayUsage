package com.yg.todayusage;

import android.content.res.Configuration;

/** 跟随系统明暗模式的配色，不提供应用内开关。 */
final class Palette {

    final boolean dark;
    final int bg;
    final int card;
    final int text;
    final int sub;
    final int accent;
    final int onAccent;
    final int warnBg;
    final int warnText;
    final int onWarn;
    final int track;
    final int barMuted;

    private Palette(boolean dark, int bg, int card, int text, int sub, int accent, int onAccent,
                    int warnBg, int warnText, int onWarn, int track, int barMuted) {
        this.dark = dark;
        this.bg = bg;
        this.card = card;
        this.text = text;
        this.sub = sub;
        this.accent = accent;
        this.onAccent = onAccent;
        this.warnBg = warnBg;
        this.warnText = warnText;
        this.onWarn = onWarn;
        this.track = track;
        this.barMuted = barMuted;
    }

    static Palette of(Configuration config) {
        boolean night = (config.uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        return night ? dark() : light();
    }

    private static Palette light() {
        return new Palette(false,
                0xFFF2F5F8, 0xFFFFFFFF, 0xFF16212C, 0xFF5E6C7A, 0xFF178A52, 0xFFFFFFFF,
                0xFFFFF3D6, 0xFF8A5A00, 0xFFFFFFFF, 0xFFE3E8EE, 0xFFA9D8C2);
    }

    private static Palette dark() {
        return new Palette(true,
                0xFF0E1318, 0xFF18212A, 0xFFE8EEF4, 0xFF8A98A8, 0xFF7BD88F, 0xFF0E1318,
                0xFF2B2416, 0xFFF0C36A, 0xFF1A1408, 0xFF243040, 0xFF2E5B46);
    }
}
