package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Network;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import com.fongmi.vodplus.module.ModuleEntry;
import com.fongmi.vodplus.module.VpnHost;
import com.fongmi.vodplus.module.VpnRestore;
import com.fongmi.vodplus.module.VpnSession;
import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.utils.Notify;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 模块共用 VPN 服务：系统授权、前台生命周期、通知断开与会话释放由宿主管理，
 * 协议与转发由模块 VpnSession 实现。移植自 vodplus-host-integration
 * porting/vpn（ModuleVpnService/Connection/Notification），按本宿主适配。
 * Manifest 注册 BIND_VPN_SERVICE + systemExempted 前台类型。
 */
public final class VpVpnService extends VpnService {

    static final String STOP = "com.github.maoyingshi.osc.tv.vodplus.VPN_STOP";
    private static final String TAG = "VodPlusVpn";
    private static final int NOTIFICATION_ID = 43720;
    private static final String CHANNEL = "vodplus_vpn";
    private static volatile VpVpnService running;
    private volatile Connection connection;
    private NotificationManager notifications;

    /** 校验模块已启用且声明 kind=vpn，返回其注册记录。 */
    static VpStore.Record requireModule(String id) {
        VpStore.Record record = VpRuntime.get().store().record(id);
        if (record == null || !record.enabled) throw new IllegalStateException("VPN 模块未启用");
        if (!record.manifest.hasKind("vpn")) throw new IllegalArgumentException("模块未声明 VPN 能力");
        return record;
    }

    public static void start(Context context, String id, Bundle options) {
        requireModule(id);
        if (prepare(context) != null) throw new IllegalStateException("尚未取得系统 VPN 授权");
        Intent intent = new Intent(context, VpVpnService.class)
                .putExtra("module", id)
                .putExtra("options", options);
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
        else context.startService(intent);
    }

    /** 自动恢复不得覆盖当前会话。 */
    static VpnRestore.Result restore(String id, String signer, Bundle options) {
        try {
            VpVpnService service = running;
            if (service != null && service.connection != null) return VpnRestore.Result.BUSY;
            VpnRestore.Result check = VpVpnPolicy.check(id, signer);
            if (check != VpnRestore.Result.ACCEPTED) return check;
            VpStore.Record record = requireModule(id);
            if (record.manifest.sdk < 12 || !record.fingerprint.equals(signer)) {
                return VpnRestore.Result.DISABLED;
            }
            Intent intent = new Intent(App.get(), VpVpnService.class)
                    .putExtra("restore", true).putExtra("module", id).putExtra("options", options);
            if (Build.VERSION.SDK_INT >= 26) App.get().startForegroundService(intent);
            else App.get().startService(intent);
            return VpnRestore.Result.ACCEPTED;
        } catch (RuntimeException error) {
            Log.e(TAG, "restore " + id, error);
            return VpnRestore.Result.UNAVAILABLE;
        }
    }

    static boolean isRunning(String id) {
        VpVpnService service = running;
        Connection active = service == null ? null : service.connection;
        return active != null && active.id.equals(id) && !active.isClosed();
    }

    static void stop(String id) {
        VpVpnPolicy.clear(id);
        App.post(() -> {
            VpVpnService service = running;
            if (service != null && service.connection != null
                    && service.connection.id.equals(id)) service.disconnect();
        });
    }

    @Override public void onCreate() {
        super.onCreate();
        running = this;
        notifications = getSystemService(NotificationManager.class);
        if (notifications != null) {
            notifications.createNotificationChannel(new NotificationChannel(
                    CHANNEL, "扩展模块 VPN", NotificationManager.IMPORTANCE_LOW));
        }
    }

    private Notification buildNotification(String name, String status) {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent stop = PendingIntent.getService(this, NOTIFICATION_ID,
                new Intent(this, VpVpnService.class).setAction(STOP), flags);
        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(name + " · VPN")
                .setContentText(status)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .addAction(0, "断开", stop)
                .build();
    }

    private void updateNotification(String name, String status) {
        if (notifications != null) notifications.notify(NOTIFICATION_ID, buildNotification(name, status));
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) {
            userDisconnected();
            return START_NOT_STICKY;
        }
        boolean restoring = intent.getBooleanExtra("restore", false);
        if (restoring && connection != null) return START_NOT_STICKY;
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, buildNotification("VPN", "正在连接"),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED);
            } else {
                startForeground(NOTIFICATION_ID, buildNotification("VPN", "正在连接"));
            }
            if (prepare(this) != null) throw new IllegalStateException("系统 VPN 授权已撤销");
            String id = intent.getStringExtra("module");
            VpStore.Record record = requireModule(id);
            if (restoring && VpVpnPolicy.check(id, record.fingerprint) != VpnRestore.Result.ACCEPTED) {
                disconnect();
                return START_NOT_STICKY;
            }
            if (connection != null) connection.close();
            connection = new Connection(this, id, record.manifest.name, record.fingerprint);
            updateNotification(record.manifest.name, "正在连接");
            Bundle options = intent.getBundleExtra("options");
            connection.start(options == null ? new Bundle() : options);
        } catch (Exception error) {
            Log.e(TAG, "start failed", error);
            if (!restoring) Notify.show("VPN 启动失败：" + error.getMessage());
            disconnect();
        }
        return START_NOT_STICKY;
    }

    void status(Connection source, String text) {
        App.post(() -> {
            if (connection == source && !source.isClosed()) updateNotification(source.name, text);
        });
    }

    void failed(Connection source, Throwable error) {
        App.post(() -> {
            if (connection != source || source.isClosed()) return;
            Log.e(TAG, "vpn failed " + source.id, error);
            Notify.show("VPN 连接失败：" + error.getMessage());
            disconnect();
        });
    }

    void stop(Connection source) {
        App.post(() -> { if (connection == source) disconnect(); });
    }

    private void disconnect() {
        if (connection != null) connection.close();
        connection = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void userDisconnected() {
        if (connection != null) {
            connection.closeByUser();
            VpVpnPolicy.clear(connection.id);
        }
        disconnect();
    }

    @Override public void onRevoke() { App.post(this::userDisconnected); }

    @Override public void onDestroy() {
        if (connection != null) connection.close();
        connection = null;
        if (running == this) running = null;
        super.onDestroy();
    }

    /** 单次模块 VPN 连接：后台初始化与释放，停止后拒绝再次建立 TUN。 */
    static final class Connection implements VpnHost, AutoCloseable {
        final String id;
        final String name;
        final String signer;
        private final VpVpnService service;
        private final AtomicBoolean closed = new AtomicBoolean();
        private final ExecutorService worker =
                Executors.newSingleThreadExecutor(task -> new Thread(task, "vodplus-vpn"));
        private Future<?> startup;
        private VpnSession session;
        private ParcelFileDescriptor tunnel;

        Connection(VpVpnService service, String id, String name, String signer) {
            this.service = service;
            this.id = id;
            this.name = name;
            this.signer = signer;
        }

        void start(Bundle options) {
            startup = worker.submit(() -> {
                try {
                    if (closed.get()) return;
                    requireModule(id);
                    VpRuntime.Loaded loaded = VpRuntime.get().loaded(id);
                    ModuleEntry entry = loaded == null ? null : loaded.entry;
                    if (entry == null) throw new IllegalStateException("VPN 模块未启用");
                    Thread.currentThread().setContextClassLoader(entry.getClass().getClassLoader());
                    options.setClassLoader(entry.getClass().getClassLoader());
                    session = entry.createVpn();
                    if (session == null) throw new IllegalStateException("模块未提供 VPN 会话");
                    if (!closed.get()) session.start(this, options);
                } catch (Throwable error) {
                    if (!closed.get()) service.failed(this, error);
                }
            });
        }

        boolean isClosed() { return closed.get(); }

        @Override public Builder builder() {
            if (closed.get()) throw new IllegalStateException("VPN 会话已停止");
            return service.new Builder().setSession(name);
        }

        @Override public synchronized ParcelFileDescriptor establish(Builder builder) throws IOException {
            if (closed.get()) throw new IOException("VPN 会话已停止");
            ParcelFileDescriptor next = builder.establish();
            if (next == null) throw new IOException("系统 VPN 授权已失效");
            closeTunnel();
            tunnel = next;
            VpVpnPolicy.connected(id, signer);
            status("已连接");
            return tunnel;
        }

        @Override public boolean protect(int socket) { return !closed.get() && service.protect(socket); }
        @Override public boolean protect(Socket socket) { return !closed.get() && service.protect(socket); }
        @Override public boolean protect(DatagramSocket socket) { return !closed.get() && service.protect(socket); }

        @Override public boolean setUnderlyingNetworks(Network[] networks) {
            return !closed.get() && service.setUnderlyingNetworks(networks);
        }

        @Override public void status(String text) {
            if (!closed.get()) service.status(this, text == null ? "" : text);
        }

        @Override public void stop() { service.stop(this); }

        void closeByUser() { close(true); }

        @Override public void close() { close(false); }

        private void close(boolean user) {
            if (!closed.compareAndSet(false, true)) return;
            closeTunnel();
            if (startup != null) startup.cancel(true);
            worker.execute(() -> {
                try {
                    if (session != null) {
                        try { if (user) session.onDisconnected(); }
                        finally { session.close(); }
                    }
                } catch (Throwable error) {
                    Log.e(TAG, "vpn cleanup " + id, error);
                } finally {
                    session = null;
                }
            });
            worker.shutdown();
        }

        private synchronized void closeTunnel() {
            if (tunnel == null) return;
            try { tunnel.close(); }
            catch (IOException error) { Log.e(TAG, "tunnel close", error); }
            finally { tunnel = null; }
        }
    }
}
