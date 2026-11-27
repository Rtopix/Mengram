package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Клиентские настройки Mengram: работают локально, без серверной поддержки.
 * Все опции работают локально и не требуют серверной поддержки.
 *
 * Значения кэшируются в статических полях: геттеры вызываются на каждый рендер сообщения,
 * и постоянное чтение SharedPreferences там лишнее.
 */
public class MengramCustomization {

    public static final String PREF_GHOST_ONLINE = "custom_ghost_online";
    public static final String PREF_GHOST_TYPING = "custom_ghost_typing";
    public static final String PREF_HIDE_TYPING = "custom_hide_typing";
    public static final String PREF_EXACT_NUMBERS = "custom_exact_numbers";

    private static volatile boolean loaded;
    private static volatile boolean ghostOnline;
    private static volatile boolean ghostTyping;
    private static volatile boolean hideTyping;
    private static volatile boolean exactNumbers;

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("mengram_settings", Context.MODE_PRIVATE);
    }

    private static void ensureLoaded() {
        if (loaded) return;
        synchronized (MengramCustomization.class) {
            if (loaded) return;
            SharedPreferences p = prefs();
            ghostOnline = p.getBoolean(PREF_GHOST_ONLINE, false);
            ghostTyping = p.getBoolean(PREF_GHOST_TYPING, false);
            hideTyping = p.getBoolean(PREF_HIDE_TYPING, false);
            exactNumbers = p.getBoolean(PREF_EXACT_NUMBERS, false);
            loaded = true;
        }
    }

    /** Не отправлять на сервер статус «в сети» / «был(а) недавно». */
    public static boolean isGhostOnline() {
        ensureLoaded();
        return ghostOnline;
    }

    public static void setGhostOnline(boolean enabled) {
        ghostOnline = enabled;
        loaded = true;
        prefs().edit().putBoolean(PREF_GHOST_ONLINE, enabled).apply();
    }

    /** Не отправлять собеседнику «печатает…» / «записывает…». */
    public static boolean isGhostTyping() {
        ensureLoaded();
        return ghostTyping;
    }

    public static void setGhostTyping(boolean enabled) {
        ghostTyping = enabled;
        loaded = true;
        prefs().edit().putBoolean(PREF_GHOST_TYPING, enabled).apply();
    }

    /** Не показывать «печатает…» других пользователей. */
    public static boolean isHideTyping() {
        ensureLoaded();
        return hideTyping;
    }

    public static void setHideTyping(boolean enabled) {
        hideTyping = enabled;
        loaded = true;
        prefs().edit().putBoolean(PREF_HIDE_TYPING, enabled).apply();
    }

    /** Показывать точные значения вместо «12.3K», «4.5M». */
    public static boolean isExactNumbers() {
        ensureLoaded();
        return exactNumbers;
    }

    public static void setExactNumbers(boolean enabled) {
        exactNumbers = enabled;
        loaded = true;
        prefs().edit().putBoolean(PREF_EXACT_NUMBERS, enabled).apply();
    }
}
