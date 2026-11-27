package org.telegram.messenger;

import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Build;
import android.util.Log;

import org.telegram.ui.ActionBar.Theme;

/**
 * Оформление Mengram: Material 3 цвета.
 * Акцент берётся из системных обоев (Material You) либо из выбранного пресета
 * и раскладывается на ключи темы, которые отвечают за переключатели, ссылки и кнопки.
 */
public class MengramDesign {

    private static final String TAG = "MengramDesign";
    private static final String PREFS = "mengram_settings";
    private static final String KEY_DYNAMIC = "design_dynamic";
    private static final String KEY_ACCENT = "design_accent";

    public static final int[] ACCENTS = new int[]{
            0xFF6750A4, 0xFF00696D, 0xFF386A20, 0xFF8B5000,
            0xFFB3261E, 0xFF00639B, 0xFF7D5260, 0xFF4A5C92
    };

    public static final String[] ACCENT_NAMES = new String[]{
            "Фиолетовый", "Бирюзовый", "Зелёный", "Янтарный",
            "Красный", "Синий", "Розовый", "Индиго"
    };

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isDynamic() {
        return prefs().getBoolean(KEY_DYNAMIC, false);
    }

    public static void setDynamic(boolean enabled) {
        prefs().edit().putBoolean(KEY_DYNAMIC, enabled).apply();
    }

    public static int getAccentIndex() {
        int index = prefs().getInt(KEY_ACCENT, 0);
        return index < 0 || index >= ACCENTS.length ? 0 : index;
    }

    public static void setAccentIndex(int index) {
        prefs().edit().putInt(KEY_ACCENT, Math.max(0, Math.min(ACCENTS.length - 1, index))).apply();
    }

    public static String getAccentName() {
        return isDynamic() ? "из обоев" : ACCENT_NAMES[getAccentIndex()];
    }

    /** Текущий акцент: из обоев, если включён Material You, иначе выбранный пресет. */
    public static int getAccentColor() {
        if (isDynamic()) {
            int fromWallpaper = readWallpaperAccent();
            if (fromWallpaper != 0) {
                return fromWallpaper;
            }
        }
        return ACCENTS[getAccentIndex()];
    }

    private static int readWallpaperAccent() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) {
            return 0;
        }
        try {
            WallpaperManager manager = WallpaperManager.getInstance(ApplicationLoader.applicationContext);
            WallpaperColors colors =
                    manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
            if (colors == null) {
                return 0;
            }
            return normalize(colors.getPrimaryColor().toArgb());
        } catch (Throwable t) {
            Log.w(TAG, "Обои недоступны: " + t.getMessage());
            return 0;
        }
    }

    /** Material You обычно отдаёт светлый тон — притемняем его до пригодного для акцента. */
    private static int normalize(int color) {
        float[] hsl = new float[3];
        Color.colorToHSV(color, hsl);
        if (hsl[2] > 0.72f) {
            hsl[2] = 0.72f;
        }
        if (hsl[2] < 0.35f) {
            hsl[2] = 0.35f;
        }
        if (hsl[1] < 0.28f) {
            hsl[1] = 0.28f;
        }
        return Color.HSVToColor(new float[]{hsl[0], hsl[1], hsl[2]});
    }

    public static String describe() {
        return isDynamic() ? "Динамические цвета (Material You)" : "Акцент: " + getAccentName();
    }

    /**
     * Раскладывает акцент на ключи темы. Вызывать в UI-потоке после загрузки темы.
     * Цвета живут до перезагрузки темы пользователем, поэтому применяются при каждом запуске.
     */
    public static void applyAccent() {
        try {
            int accent = getAccentColor();
            int accentDark = shade(accent, 0.88f);
            int accentSoft = mix(accent, 0xFF000000, Theme.isCurrentThemeNight() ? 0.55f : 0.88f);

            Theme.setColor(Theme.key_switchTrackChecked, accent, false);
            Theme.setColor(Theme.key_checkbox, accent, false);
            Theme.setColor(Theme.key_checkboxCheck, 0xFFFFFFFF, false);
            Theme.setColor(Theme.key_radioBackgroundChecked, accent, false);
            Theme.setColor(Theme.key_featuredStickers_addButton, accent, false);
            Theme.setColor(Theme.key_featuredStickers_addButtonPressed, accentDark, false);
            Theme.setColor(Theme.key_chats_actionBackground, accent, false);
            Theme.setColor(Theme.key_chats_actionPressedBackground, accentDark, false);
            Theme.setColor(Theme.key_chat_messageLinkIn, accent, false);
            Theme.setColor(Theme.key_chat_messageLinkOut, accent, false);
            Theme.setColor(Theme.key_profile_actionBackground, accent, false);
            Theme.setColor(Theme.key_chats_menuTopBackground, accent, false);
            Theme.setColor(Theme.key_switchTrackChecked, accent, false);
            Theme.setColor(Theme.key_switchTrack, accentSoft, false);
        } catch (Throwable t) {
            Log.e(TAG, "Не удалось применить акцент", t);
        }
    }

    public static int getCardColor() {
        int surface = Theme.getColor(Theme.key_windowBackgroundWhite);
        return Theme.isCurrentThemeNight() ? mix(surface, 0xFFFFFFFF, 0.06f) : surface;
    }

    public static int getOnAccentColor() {
        int accent = getAccentColor();
        double luminance = (0.299 * Color.red(accent) + 0.587 * Color.green(accent) + 0.114 * Color.blue(accent)) / 255.0;
        return luminance > 0.6 ? 0xFF000000 : 0xFFFFFFFF;
    }

    private static int shade(int color, float factor) {
        return Color.argb(Color.alpha(color),
                (int) (Color.red(color) * factor),
                (int) (Color.green(color) * factor),
                (int) (Color.blue(color) * factor));
    }

    private static int mix(int base, int overlay, float ratio) {
        return Color.argb(
                Math.max(Color.alpha(base), Color.alpha(overlay)),
                (int) (Color.red(base) * ratio + Color.red(overlay) * (1 - ratio)),
                (int) (Color.green(base) * ratio + Color.green(overlay) * (1 - ratio)),
                (int) (Color.blue(base) * ratio + Color.blue(overlay) * (1 - ratio)));
    }
}
