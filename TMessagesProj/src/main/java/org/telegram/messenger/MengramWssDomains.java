package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Список доменов, через которые движок ходит в Cloudflare.
 * Домены периодически меняются, поэтому список обновляется из публичного источника,
 * а вшитый набор используется как запасной, если сети до источника нет.
 */
public class MengramWssDomains {

    private static final String TAG = "MengramProxy";
    private static final String SOURCE_URL =
            "https://raw.githubusercontent.com/Flowseal/tg-ws-proxy/main/.github/cfproxy-domains.txt";
    private static final String PREFS = "mengram_settings";

    private static final String KEY_DOMAINS = "wss_cf_domains";
    private static final String KEY_LAST_UPDATE = "wss_cf_domains_updated";
    private static final String KEY_TLS = "wss_cf_tls";
    private static final String KEY_CUSTOM_DOMAIN = "wss_cf_custom_domain";
    private static final String KEY_WORKER_DOMAIN = "wss_worker_domain";

    private static final int MAX_DOMAINS = 30;
    private static final Pattern DOMAIN_PATTERN =
            Pattern.compile("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$");

    /** Запасной набор: актуален на момент сборки, обновляется из SOURCE_URL. */
    private static final String[] BUNDLED = new String[]{
            "virkgj.com", "vmmzovy.com", "mkuosckvso.com", "zaewayzmplad.com",
            "twdmbzcm.com", "awzwsldi.com", "clngqrflngqin.com", "tjacxbqtj.com",
            "bxaxtxmrw.com", "dmohrsgmohcrwb.com", "vwbmtmoi.com", "khgrre.com",
            "ulihssf.com", "tmhqsdqmfpmk.com", "xwuwoqbm.com", "orgcnunpj.com",
            "zhkuldz.com", "zypoljnslxa.com", "efabnxaowuzs.com", "zaftuzsftqdq.com"
    };

    private static volatile boolean refreshing = false;

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static List<String> getDomains() {
        List<String> result = new ArrayList<>();
        String custom = getCustomDomain();
        if (!custom.isEmpty()) {
            result.add(custom);
        }
        for (String domain : parse(prefs().getString(KEY_DOMAINS, ""))) {
            if (!result.contains(domain)) {
                result.add(domain);
            }
        }
        if (result.isEmpty()) {
            for (String domain : BUNDLED) {
                result.add(domain);
            }
        }
        return result;
    }

    public static String getCustomDomain() {
        String value = prefs().getString(KEY_CUSTOM_DOMAIN, "");
        return normalize(value == null ? "" : value);
    }

    public static void setCustomDomain(String domain) {
        prefs().edit().putString(KEY_CUSTOM_DOMAIN, normalize(domain == null ? "" : domain)).apply();
    }

    public static String getWorkerDomain() {
        String value = prefs().getString(KEY_WORKER_DOMAIN, "");
        return normalize(value == null ? "" : value);
    }

    public static void setWorkerDomain(String domain) {
        prefs().edit().putString(KEY_WORKER_DOMAIN, normalize(domain == null ? "" : domain)).apply();
    }

    public static long getLastUpdateTime() {
        return prefs().getLong(KEY_LAST_UPDATE, 0L);
    }

    /** TLS поверх 443; выключено — движок идёт по HTTP/80, где нет SNI для фильтрации. */
    public static boolean isTlsEnabled() {
        return prefs().getBoolean(KEY_TLS, false);
    }

    public static void setTlsEnabled(boolean enabled) {
        prefs().edit().putBoolean(KEY_TLS, enabled).apply();
    }

    public static void refreshAsync(Context context) {
        if (refreshing) {
            return;
        }
        refreshing = true;
        new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(SOURCE_URL).openConnection();
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(8000);
                connection.setRequestProperty("User-Agent", "Mengram");
                int code = connection.getResponseCode();
                if (code != 200) {
                    Log.w(TAG, "Список доменов недоступен: HTTP " + code);
                    return;
                }
                try (InputStream in = connection.getInputStream();
                     BufferedReader reader = new BufferedReader(new InputStreamReader(in))) {
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null && sb.length() < 64 * 1024) {
                        sb.append(line).append('\n');
                    }
                    List<String> domains = parse(sb.toString());
                    if (!domains.isEmpty()) {
                        StringBuilder joined = new StringBuilder();
                        for (int i = 0; i < domains.size(); i++) {
                            if (i > 0) {
                                joined.append('|');
                            }
                            joined.append(domains.get(i));
                        }
                        prefs().edit()
                                .putString(KEY_DOMAINS, joined.toString())
                                .putLong(KEY_LAST_UPDATE, System.currentTimeMillis())
                                .apply();
                        Log.d(TAG, "Список доменов обновлён: " + domains.size());
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "Не удалось обновить список доменов: " + t.getMessage());
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
                refreshing = false;
            }
        }, "MengramCfDomains").start();
    }

    private static List<String> parse(String raw) {
        Set<String> domains = new LinkedHashSet<>();
        if (raw == null || raw.isEmpty()) {
            return new ArrayList<>();
        }
        for (String token : raw.split("[\\n\\r|,;\\s]+")) {
            String normalized = normalize(token);
            if (!normalized.isEmpty()) {
                domains.add(normalized);
                if (domains.size() >= MAX_DOMAINS) {
                    break;
                }
            }
        }
        return new ArrayList<>(domains);
    }

    private static String normalize(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.US);
        if (value.startsWith("https://")) {
            value = value.substring(8);
        } else if (value.startsWith("http://")) {
            value = value.substring(7);
        }
        int slash = value.indexOf('/');
        if (slash >= 0) {
            value = value.substring(0, slash);
        }
        int colon = value.indexOf(':');
        if (colon >= 0) {
            value = value.substring(0, colon);
        }
        if (value.isEmpty() || value.length() > 253 || !DOMAIN_PATTERN.matcher(value).matches()) {
            return "";
        }
        return value;
    }
}
