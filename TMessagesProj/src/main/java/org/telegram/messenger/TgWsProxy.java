package org.telegram.messenger;

import android.util.Log;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;

import java.util.List;

/**
 * Мост к нативному движку обхода (libtgwsproxy.so).
 * Движок сам держит WebSocket-пул к дата-центрам Telegram и маршруты через Cloudflare,
 * наружу выставлен локальный MTProto-прокси на 127.0.0.1.
 */
public class TgWsProxy {

    private static final String TAG = "MengramProxy";

    /** Секрету локального прокси нужен префикс dd, иначе Telegram не примет MTProto-схему. */
    private static final String SECRET_PREFIX = "dd";

    /** Порт по умолчанию. Если он занят, движок поднимется на следующем свободном. */
    public static final int DEFAULT_PORT = 1443;
    private static final int PORT_ATTEMPTS = 16;

    private static volatile ProxyLibrary library;
    private static volatile String activeRawSecret = "";
    private static volatile String loadError = "";
    private static volatile int activePort = DEFAULT_PORT;

    static {
        // Библиотека лежит в jniLibs: грузим её сами, чтобы JNA не искала её по путям системы.
        try {
            System.loadLibrary("tgwsproxy");
        } catch (Throwable ignored) {
        }
    }

    public interface ProxyLibrary extends Library {
        int StartMtProtoProxy(String host, int port, String secret, String runtimeConfig, int verbose);

        int StopMtProtoProxy();

        int UpdateMtProtoRoutePolicy(String runtimeConfig);

        Pointer GetMtProtoProxyStatus();

        Pointer GetStats();

        Pointer GetAdaptiveRouteStats();

        void SetPoolSize(int size);

        void SetManualCFDomains(String domains);

        void SetCachedCFDomains(String domains);

        void ResetCFDomainCooldowns();

        void FreeString(Pointer str);
    }

    private static ProxyLibrary library() {
        ProxyLibrary local = library;
        if (local == null) {
            synchronized (TgWsProxy.class) {
                local = library;
                if (local == null) {
                    try {
                        local = Native.load("tgwsproxy", ProxyLibrary.class);
                    } catch (Throwable first) {
                        // По имени JNA ищет библиотеку в системных путях, а .so приложения лежит
                        // в nativeLibraryDir: пробуем загрузить по абсолютному пути.
                        Log.w(TAG, "JNA не нашла tgwsproxy по имени: " + first.getMessage());
                        local = Native.load(absoluteLibraryPath(), ProxyLibrary.class);
                    }
                    library = local;
                    loadError = "";
                }
            }
        }
        return local;
    }

    private static String absoluteLibraryPath() {
        String dir = ApplicationLoader.applicationContext.getApplicationInfo().nativeLibraryDir;
        return dir + "/libtgwsproxy.so";
    }

    public static String getLoadError() {
        return loadError;
    }

    /** Порт, на котором реально слушает локальный прокси (может отличаться от {@link #DEFAULT_PORT}). */
    public static int getActivePort() {
        return activePort;
    }

    public static String getPrefixedSecret(String rawSecret) {
        return SECRET_PREFIX + (rawSecret == null ? "" : rawSecret);
    }

    public static String generateSecret() {
        byte[] bytes = new byte[16];
        new java.security.SecureRandom().nextBytes(bytes);
        StringBuilder sb = new StringBuilder(32);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    /**
     * @return 0 при успешном старте, отрицательный код ошибки движка.
     *         -2 — неверный секрет, -3 — порт занят, -4 — движок отклонил конфиг.
     */
    public static long runEngine(int port, String rawSecret) {
        activeRawSecret = rawSecret == null ? "" : rawSecret;
        try {
            ProxyLibrary lib = library();
            lib.SetPoolSize(4);
            String config = buildRuntimeConfig();
            Log.d(TAG, "Старт движка: " + config);
            // Свой прошлый листенер мог остаться после неудачного перезапуска: снимаем его,
            // иначе движок ответит -3 (порт занят) и будет повторять это бесконечно.
            try {
                lib.StopMtProtoProxy();
            } catch (Throwable ignored) {
            }
            int lastResult = -3;
            for (int offset = 0; offset < PORT_ATTEMPTS; offset++) {
                int candidate = port + offset;
                int result = lib.StartMtProtoProxy("127.0.0.1", candidate, activeRawSecret, config, 0);
                if (result == 0) {
                    activePort = candidate;
                    Log.d(TAG, "Движок слушает 127.0.0.1:" + candidate);
                    return 0;
                }
                lastResult = result;
                if (result != -3) {
                    Log.e(TAG, "Движок вернул код " + result + " на порту " + candidate
                            + ", статус: " + readStatus(lib));
                    return result;
                }
                Log.w(TAG, "Порт " + candidate + " занят, пробуем следующий");
            }
            Log.e(TAG, "Все порты " + port + "-" + (port + PORT_ATTEMPTS - 1) + " заняты, статус: " + readStatus(lib));
            return lastResult;
        } catch (Throwable t) {
            loadError = String.valueOf(t);
            Log.e(TAG, "Не удалось загрузить нативный движок", t);
            return -100;
        }
    }

    public static String getSecret() {
        return SECRET_PREFIX + activeRawSecret;
    }

    public static void stop() {
        try {
            ProxyLibrary local = library;
            if (local != null) {
                local.StopMtProtoProxy();
            }
        } catch (Throwable t) {
            Log.e(TAG, "Ошибка остановки движка", t);
        }
    }

    public static String getStatus() {
        try {
            ProxyLibrary local = library;
            return local == null ? "" : readStatus(local);
        } catch (Throwable t) {
            return "";
        }
    }

    /** Диагностика маршрутов: какой транспорт реально выбран и сколько соединений на нём. */
    public static String getRouteStats() {
        try {
            ProxyLibrary local = library;
            if (local == null) {
                return "";
            }
            Pointer pointer = local.GetAdaptiveRouteStats();
            if (pointer == null) {
                return "";
            }
            String value = pointer.getString(0);
            local.FreeString(pointer);
            return value == null ? "" : value;
        } catch (Throwable t) {
            return "";
        }
    }

    private static String readStatus(ProxyLibrary lib) {
        Pointer pointer = lib.GetMtProtoProxyStatus();
        if (pointer == null) {
            return "";
        }
        try {
            String value = pointer.getString(0);
            return value == null ? "" : value;
        } finally {
            lib.FreeString(pointer);
        }
    }

    /**
     * Конфигурация движка: сначала Cloudflare, затем прямое WS, затем обычный TCP.
     * Домены берутся из списка MengramWssDomains, поэтому один и тот же билд работает
     * с обновляемым набором точек входа.
     */
    private static String buildRuntimeConfig() {
        List<String> domains = MengramWssDomains.getDomains();
        String workerDomain = MengramWssDomains.getWorkerDomain();

        StringBuilder sb = new StringBuilder(512);
        sb.append("@connection_mode=cf_first");
        sb.append(",@cfproxy=1");
        sb.append(",@cfproxy_priority=1");
        if (!MengramWssDomains.isTlsEnabled()) {
            // HTTP/80 без TLS: TLS-хендшейк с SNI фильтруется на части сетей.
            sb.append(",@cfproxy_no_tls=1");
        }

        if (workerDomain.isEmpty()) {
            sb.append(",@route_order=cf_proxy_ws|direct_ws|tcp_fallback");
            sb.append(",@route_worker_ws=0");
        } else {
            sb.append(",@route_order=cf_proxy_ws|worker_ws|direct_ws|tcp_fallback");
            sb.append(",@route_worker_ws=1");
            sb.append(",@worker_enabled=1");
        }
        sb.append(",@route_cf_proxy_ws=1");
        sb.append(",@route_direct_ws=1");
        sb.append(",@route_tcp_fallback=1");
        sb.append(",@route_awg_warp=0");
        sb.append(",@route_fallback=1");

        if (!workerDomain.isEmpty()) {
            sb.append(",@worker_domain=").append(workerDomain);
        }

        if (!domains.isEmpty()) {
            sb.append(",@cf_manual_domains=").append(joinDomains(domains));
            sb.append(",@cfproxy_domain=").append(domains.get(0));
            sb.append(",@cf_use_manual_domain=1");
        }
        return sb.toString();
    }

    private static String joinDomains(List<String> domains) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < domains.size(); i++) {
            if (i > 0) {
                sb.append('|');
            }
            sb.append(domains.get(i));
        }
        return sb.toString();
    }
}
