package org.telegram.messenger;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import androidx.core.app.NotificationCompat;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.utils.proxy.ProxySettings;

public class MengramProxyService extends Service {
    private static final String TAG = "MengramProxy";
    private static final String CHANNEL_ID = "MengramWssChannel";
    private static final int NOTIFICATION_ID = 101;
    public static final int LOCAL_PORT = TgWsProxy.DEFAULT_PORT;

    public static volatile boolean isServiceRunning = false;
    private static volatile boolean engineRunning = false;
    /** Короткое человекочитаемое состояние для экрана настроек. */
    private static volatile String status = "выключен";

    private final Handler watchdogHandler = new Handler(Looper.getMainLooper());
    private Runnable watchdogRunnable;
    private ConnectivityManager.NetworkCallback networkCallback;
    private volatile long lastConnectedTime;
    private volatile int watchdogRestartCount;
    private volatile int failedStarts;
    private volatile boolean isRestarting = false;

    private static final long WATCHDOG_INTERVAL = 30_000L;
    private static final int WATCHDOG_TIMEOUT_DEFAULT = 45;
    private static final long ENGINE_RETRY_DELAY = 5_000L;
    private static final long ENGINE_RETRY_DELAY_MAX = 60_000L;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (isServiceRunning) {
            if (!engineRunning) startEngine();
            return START_STICKY;
        }
        isServiceRunning = true;
        setStatus("запуск");

        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildNotification("Запуск движка..."));

        // Запись в списке прокси Telegram нужна сразу, не дожидаясь старта движка:
        // иначе пользователь включает обход и не видит добавленного прокси.
        applyLocalProxyEnabled(true);

        MengramWssDomains.refreshAsync(this);
        registerNetworkCallback();
        startEngine();

        return START_STICKY;
    }

    // ---------------------------------------------------------------------------------------------
    // Engine lifecycle
    // ---------------------------------------------------------------------------------------------

    private void startEngine() {
        if (engineRunning || isRestarting) return;
        isRestarting = true;

        new Thread(() -> {
            try {
                Log.d(TAG, "Запуск движка...");
                String rawSecret = getRawSecret();

                long result = TgWsProxy.runEngine(LOCAL_PORT, rawSecret);
                if (result == 0) {
                    engineRunning = true;
                    failedStarts = 0;
                    setStatus("работает");
                    Log.d(TAG, "Движок готов, секрет: " + TgWsProxy.getSecret());

                    AndroidUtilities.runOnUIThread(() -> {
                        try {
                            applyLocalProxyEnabled(true);
                            Log.i(TAG, "Маршруты: " + TgWsProxy.getRouteStats());
                            startWatchdog();
                            updateNotification("WSS прокси работает");
                            reconnectAccounts();
                        } catch (Exception e) {
                            Log.e(TAG, "Ошибка применения прокси", e);
                            onEngineFailed("ошибка применения прокси");
                        }
                    });
                } else {
                    String detail = TgWsProxy.getLoadError();
                    onEngineFailed(detail == null || detail.isEmpty()
                            ? describeEngineResult(result) : describeEngineResult(result) + ", " + detail);
                }
            } catch (Throwable e) {
                Log.e(TAG, "Критическая ошибка запуска движка", e);
                onEngineFailed(e.getMessage());
            } finally {
                isRestarting = false;
            }
        }, "MengramWssEngine").start();
    }

    /** Коды нативного движка: -2 неверный секрет, -3 порт занят, -4 отказ по конфигу. */
    private static String describeEngineResult(long result) {
        if (result == -2) {
            return "неверный секрет";
        }
        if (result == -3) {
            return "порты " + LOCAL_PORT + "-" + (LOCAL_PORT + 15) + " заняты";
        }
        if (result == -4) {
            return "движок отклонил настройки";
        }
        return "код " + result;
    }

    private void onEngineFailed(String reason) {
        engineRunning = false;
        failedStarts++;
        setStatus("ошибка: " + reason);
        Log.e(TAG, "Движок не запустился: " + reason + " (попытка " + failedStarts + ")");
        // WSS остаётся единственным каналом: никаких автоматических переключений, просто повторяем
        // запуск с нарастающей паузой, пока движок не поднимется.
        long delay = Math.min(ENGINE_RETRY_DELAY * Math.max(1, failedStarts), ENGINE_RETRY_DELAY_MAX);
        updateNotification("Повторный запуск...");
        watchdogHandler.postDelayed(this::startEngine, delay);
    }

    private void restartEngine() {
        if (isRestarting) return;
        isRestarting = true;
        setStatus("перезапуск");
        updateNotification("Перезапуск WSS прокси...");
        new Thread(() -> {
            try {
                engineRunning = false;
                TgWsProxy.stop();
                Thread.sleep(2000);
            } catch (Exception e) {
                Log.e(TAG, "Ошибка перезапуска", e);
            } finally {
                isRestarting = false;
                startEngine();
            }
        }, "MengramWssRestart").start();
    }

    // ---------------------------------------------------------------------------------------------
    // Proxy settings
    // ---------------------------------------------------------------------------------------------

    /**
     * Прописывает (или убирает) наш туннель в списке прокси Telegram.
     * Вызывается сразу при включении, не дожидаясь готовности движка: запись должна
     * появиться в списке прокси даже если нативный движок ещё поднимается.
     */
    public static void applyLocalProxyEnabled(boolean enabled) {
        try {
            SharedConfig.loadProxyList();
            for (int i = SharedConfig.proxyList.size() - 1; i >= 0; i--) {
                if (isLocalProxy(SharedConfig.proxyList.get(i))) {
                    SharedConfig.proxyList.remove(i);
                }
            }
            if (isLocalProxy(SharedConfig.currentProxy)) {
                SharedConfig.currentProxy = null;
            }

            if (!enabled) {
                SharedConfig.saveProxyList();
                MessagesController.getGlobalMainSettings().edit()
                        .putBoolean("proxy_enabled", false)
                        .commit();
                NotificationCenter.getGlobalInstance()
                        .postNotificationName(NotificationCenter.proxySettingsChanged);
                ConnectionsManager.setProxySettings(false, null);
                setStatus("выключен");
                return;
            }

            ProxySettings proxySettings = ProxySettings.builder()
                    .setAddress("127.0.0.1")
                    .setPort(TgWsProxy.getActivePort())
                    .setSecret(TgWsProxy.getPrefixedSecret(getRawSecret()))
                    .setType(ProxySettings.Type.MTPROTO)
                    .build();
            SharedConfig.ProxyInfo proxy = new SharedConfig.ProxyInfo(proxySettings);
            SharedConfig.proxyList.add(0, proxy);
            SharedConfig.currentProxy = proxy;
            SharedConfig.saveProxyList();

            SharedPreferences.Editor editor = MessagesController.getGlobalMainSettings().edit();
            editor.putBoolean("proxy_enabled", true);
            proxySettings.toSharedPreferences(editor);
            editor.commit();

            NotificationCenter.getGlobalInstance()
                    .postNotificationName(NotificationCenter.proxySettingsChanged);
            ConnectionsManager.setProxySettings(true, proxySettings);
        } catch (Throwable t) {
            setStatus("ошибка списка прокси");
            FileLog.e(t);
        }
    }

    private static boolean isLocalProxy(SharedConfig.ProxyInfo info) {
        return info != null && info.settings != null
                && "127.0.0.1".equals(info.settings.getAddress())
                && (info.settings.getPort() == TgWsProxy.getActivePort()
                || info.settings.getPort() == LOCAL_PORT);
    }

    private void reconnectAccounts() {
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                ConnectionsManager.getInstance(a).checkConnection();
            }
        }
        NotificationCenter.getGlobalInstance()
                .postNotificationName(NotificationCenter.didUpdateConnectionState);
    }

    // ---------------------------------------------------------------------------------------------
    // Watchdog
    // ---------------------------------------------------------------------------------------------

    private void startWatchdog() {
        if (!isAutoRestartEnabled()) return;
        stopWatchdog();
        lastConnectedTime = System.currentTimeMillis();
        watchdogRestartCount = 0;

        watchdogRunnable = new Runnable() {
            @Override
            public void run() {
                if (!isServiceRunning || !isAutoRestartEnabled()) return;
                if (isRestarting) {
                    watchdogHandler.postDelayed(this, WATCHDOG_INTERVAL);
                    return;
                }

                final int account = UserConfig.selectedAccount;
                final int state = ConnectionsManager.getInstance(account).getConnectionState();
                final boolean connected = state == ConnectionsManager.ConnectionStateConnected
                        || state == ConnectionsManager.ConnectionStateUpdating;

                // Проверка порта блокирующая, поэтому выносим её в отдельный поток.
                new Thread(() -> {
                    boolean portAlive = isPortOpen("127.0.0.1", TgWsProxy.getActivePort(), 1500);
                    AndroidUtilities.runOnUIThread(() -> handleWatchdogResult(portAlive, state, connected));
                }, "MengramWssWatchdog").start();

                watchdogHandler.postDelayed(this, WATCHDOG_INTERVAL);
            }
        };

        watchdogHandler.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL);
        Log.d(TAG, "Watchdog запущен");
    }

    private void handleWatchdogResult(boolean portAlive, int state, boolean connected) {
        if (!isServiceRunning || !isAutoRestartEnabled() || isRestarting) return;

        if (!portAlive) {
            Log.e(TAG, "Watchdog: локальный порт " + TgWsProxy.getActivePort() + " закрыт, перезапуск");
            engineRunning = false;
            restartEngine();
            return;
        }

        if (connected) {
            lastConnectedTime = System.currentTimeMillis();
            watchdogRestartCount = 0;
        } else if (state == ConnectionsManager.ConnectionStateWaitingForNetwork) {
            lastConnectedTime = System.currentTimeMillis();
        } else {
            long elapsed = System.currentTimeMillis() - lastConnectedTime;
            if (elapsed > getWatchdogTimeout() * 1000L) {
                watchdogRestartCount++;
                Log.d(TAG, "Watchdog: соединение зависло " + (elapsed / 1000) + "s, перезапуск #" + watchdogRestartCount);
                lastConnectedTime = System.currentTimeMillis();
                restartEngine();
            }
        }
    }

    private void stopWatchdog() {
        if (watchdogRunnable != null) {
            watchdogHandler.removeCallbacks(watchdogRunnable);
            watchdogRunnable = null;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Network changes
    // ---------------------------------------------------------------------------------------------

    private void registerNetworkCallback() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    // После смены сети (Wi-Fi -> LTE) старый туннель часто мёртв: проверяем порт.
                    new Thread(() -> {
                        boolean alive = isPortOpen("127.0.0.1", TgWsProxy.getActivePort(), 1500);
                        if (!alive) {
                            AndroidUtilities.runOnUIThread(() -> {
                                if (!engineRunning) startEngine();
                                else restartEngine();
                            });
                        }
                    }, "MengramWssNetwork").start();
                }
            };
            cm.registerDefaultNetworkCallback(networkCallback);
        } catch (Exception e) {
            Log.e(TAG, "Не удалось зарегистрировать сетевой callback", e);
        }
    }

    private void unregisterNetworkCallback() {
        if (networkCallback == null) return;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) cm.unregisterNetworkCallback(networkCallback);
        } catch (Exception ignored) {
        }
        networkCallback = null;
    }

    private boolean isPortOpen(String host, int port, int timeoutMs) {
        try {
            java.net.Socket socket = new java.net.Socket();
            socket.connect(new java.net.InetSocketAddress(host, port), timeoutMs);
            socket.close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Public helpers
    // ---------------------------------------------------------------------------------------------

    public static void startIfNeeded(Context context) {
        if (!isWssEnabled()) return;
        if (isServiceRunning) {
            // Сервис уже жив, а записи прокси может не быть (например после перезапуска процесса).
            applyLocalProxyEnabled(true);
            return;
        }
        try {
            setStatus("запуск");
            Intent intent = new Intent(context, MengramProxyService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Exception e) {
            setStatus("ошибка запуска сервиса");
            FileLog.e(e);
        }
    }

    public static void stop(Context context) {
        try {
            context.stopService(new Intent(context, MengramProxyService.class));
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    public static String getStatus() {
        return status;
    }

    private static void setStatus(String value) {
        status = value;
    }

    /** Секрет движка хранится в prefs: он нужен и движку, и записи прокси в списке Telegram. */
    public static String getRawSecret() {
        SharedPreferences prefs = getMengramPrefs();
        String secret = prefs.getString("wss_secret", "");
        if (secret == null || secret.isEmpty()) {
            secret = TgWsProxy.generateSecret();
            prefs.edit().putString("wss_secret", secret).apply();
        }
        return secret;
    }

    public static boolean isWssEnabled() {
        return getMengramPrefs().getBoolean("wss_proxy_enabled", false);
    }

    public static void setWssEnabled(boolean enabled) {
        getMengramPrefs().edit().putBoolean("wss_proxy_enabled", enabled).apply();
    }

    public static boolean isAutoRestartEnabled() {
        return getMengramPrefs().getBoolean("wss_auto_restart", true);
    }

    public static void setAutoRestartEnabled(boolean enabled) {
        getMengramPrefs().edit().putBoolean("wss_auto_restart", enabled).apply();
    }

    public static int getWatchdogTimeout() {
        return getMengramPrefs().getInt("wss_watchdog_timeout", WATCHDOG_TIMEOUT_DEFAULT);
    }

    public static void setWatchdogTimeout(int seconds) {
        getMengramPrefs().edit().putInt("wss_watchdog_timeout", seconds).apply();
    }

    private static SharedPreferences getMengramPrefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("mengram_settings", Context.MODE_PRIVATE);
    }

    private Notification buildNotification(String text) {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Mengram WSS")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .build();
    }

    private void updateNotification(String text) {
        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification(text));
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Mengram Proxy", NotificationManager.IMPORTANCE_LOW
            );
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    @Override
    public void onDestroy() {
        Log.d(TAG, "onDestroy()");
        stopWatchdog();
        unregisterNetworkCallback();
        TgWsProxy.stop();
        engineRunning = false;
        isServiceRunning = false;
        setStatus(isWssEnabled() ? "остановлен" : "выключен");
        stopForeground(true);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
