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
    public static final int LOCAL_PORT = 1443;

    public static volatile boolean isServiceRunning = false;
    private static volatile boolean engineRunning = false;

    private final Handler watchdogHandler = new Handler(Looper.getMainLooper());
    private Runnable watchdogRunnable;
    private ConnectivityManager.NetworkCallback networkCallback;
    private volatile long lastConnectedTime;
    private volatile int watchdogRestartCount;
    private volatile int failedStarts;
    private volatile boolean isRestarting = false;

    private static final long WATCHDOG_INTERVAL = 30_000L;
    private static final int WATCHDOG_TIMEOUT_DEFAULT = 45;
    private static final int WATCHDOG_MAX_RESTARTS = 5;
    private static final long ENGINE_RETRY_DELAY = 5_000L;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (isServiceRunning) {
            if (!engineRunning) startEngine();
            return START_STICKY;
        }
        isServiceRunning = true;

        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildNotification("Запуск движка..."));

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
                SharedPreferences prefs = getMengramPrefs();
                String rawSecret = prefs.getString("wss_secret", "");
                if (rawSecret == null || rawSecret.isEmpty()) {
                    rawSecret = TgWsProxy.generateSecret();
                    prefs.edit().putString("wss_secret", rawSecret).apply();
                }

                long result = TgWsProxy.runEngine(LOCAL_PORT, rawSecret);
                if (result == 0) {
                    engineRunning = true;
                    failedStarts = 0;
                    String engineSecret = TgWsProxy.getSecret();
                    final String finalSecret = engineSecret == null || engineSecret.isEmpty()
                            ? rawSecret : engineSecret;
                    Log.d(TAG, "Движок готов. Secret: " + finalSecret);

                    AndroidUtilities.runOnUIThread(() -> {
                        try {
                            applyProxySettings(finalSecret);
                            startWatchdog();
                            updateNotification("WSS прокси работает");
                            reconnectAccounts();
                        } catch (Exception e) {
                            Log.e(TAG, "Ошибка применения прокси", e);
                            onEngineFailed("ошибка применения прокси");
                        }
                    });
                } else {
                    onEngineFailed("код " + result);
                }
            } catch (Throwable e) {
                Log.e(TAG, "Критическая ошибка запуска движка", e);
                onEngineFailed(e.getMessage());
            } finally {
                isRestarting = false;
            }
        }, "MengramWssEngine").start();
    }

    private void onEngineFailed(String reason) {
        engineRunning = false;
        failedStarts++;
        Log.e(TAG, "Движок не запустился: " + reason + " (попытка " + failedStarts + ")");
        if (failedStarts >= WATCHDOG_MAX_RESTARTS) {
            fallbackToMtProto();
            return;
        }
        updateNotification("Повторный запуск...");
        watchdogHandler.postDelayed(this::startEngine, ENGINE_RETRY_DELAY);
    }

    /**
     * WSS не поднимается (например, сеть режет все WebSocket-маршруты) — не оставляем пользователя
     * без связи, а включаем штатный автоподбор MTProto-прокси.
     */
    private void fallbackToMtProto() {
        Log.e(TAG, "WSS недоступен, переключаемся на автоподбор MTProto");
        stopWatchdog();
        engineRunning = false;
        // Снимаем флаг до включения MTProto-движка, иначе он посчитает, что WSS ещё работает.
        isServiceRunning = false;
        updateNotification("WSS недоступен — включён автоподбор MTProto");
        if (!MengramProxyEngine.isMTProtoEnabled()) {
            MengramProxyEngine.toggleMTProto(true);
        }
        stopSelf();
        AndroidUtilities.runOnUIThread(this::reconnectAccounts);
    }

    private void restartEngine() {
        if (isRestarting) return;
        isRestarting = true;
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

    private void applyProxySettings(String finalSecret) {
        SharedConfig.loadProxyList();

        ProxySettings proxySettings = ProxySettings.builder()
                .setAddress("127.0.0.1")
                .setPort(LOCAL_PORT)
                .setSecret(finalSecret)
                .setType(ProxySettings.Type.MTPROTO)
                .build();
        SharedConfig.ProxyInfo proxy = new SharedConfig.ProxyInfo(proxySettings);

        SharedConfig.proxyList.clear();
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
                    boolean portAlive = isPortOpen("127.0.0.1", LOCAL_PORT, 1500);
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
            Log.e(TAG, "Watchdog: локальный порт " + LOCAL_PORT + " закрыт, перезапуск");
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
                if (watchdogRestartCount > WATCHDOG_MAX_RESTARTS) {
                    fallbackToMtProto();
                } else {
                    restartEngine();
                }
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
                        boolean alive = isPortOpen("127.0.0.1", LOCAL_PORT, 1500);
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
        if (!isWssEnabled() || isServiceRunning) return;
        try {
            Intent intent = new Intent(context, MengramProxyService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Exception e) {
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
        stopForeground(true);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
