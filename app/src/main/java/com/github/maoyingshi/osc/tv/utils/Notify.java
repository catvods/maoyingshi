package com.github.maoyingshi.osc.tv.utils;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.LayoutInflater;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.app.NotificationChannelCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.databinding.ViewProgressBinding;
import com.github.maoyingshi.osc.tv.theme.WebHtvAlertDialogBuilder;

public class Notify {

    public static final String DEFAULT = "default";
    public static final int ID = 9527;
    private AlertDialog mDialog;
    private Toast mToast;

    private static class Loader {
        static volatile Notify INSTANCE = new Notify();
    }

    private static Notify get() {
        return Loader.INSTANCE;
    }

    private static Context notificationContext() {
        Context base = App.get().getBaseContext();
        // A fresh context keeps the notification service from caching App's hooked identity.
        return base.createConfigurationContext(base.getResources().getConfiguration());
    }

    public static void createChannel() {
        try {
            NotificationManagerCompat notifyMgr = NotificationManagerCompat.from(notificationContext());
            notifyMgr.createNotificationChannel(new NotificationChannelCompat.Builder(DEFAULT, NotificationManagerCompat.IMPORTANCE_LOW).setName("TV").build());
        } catch (SecurityException e) {
            Log.w("Notify", "Notification channel creation denied", e);
        }
    }

    public static String getError(int resId, Throwable e) {
        if (TextUtils.isEmpty(e.getMessage())) return ResUtil.getString(resId);
        return ResUtil.getString(resId) + "\n" + e.getMessage();
    }

    public static void show(Notification notification) {
        try {
            Context context = notificationContext();
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
            NotificationManagerCompat.from(context).notify(ID, notification);
        } catch (SecurityException e) {
            Log.w("Notify", "Notification posting denied", e);
        }
    }

    public static void show(int resId) {
        if (resId != 0) show(ResUtil.getString(resId));
    }

    public static void show(String text) {
        if (TextUtils.isEmpty(text)) return;
        // Toast 必须在主线程弹：分类/详情等错误回调跑在后台执行器线程，
        // 直接弹会失败被吞、只剩空状态（2026-12-22 真机分类空无提示）。
        // 在入口统一切回主线程，全部调用方受益，不再逐处 App.post。
        if (Looper.myLooper() == Looper.getMainLooper()) get().makeText(text);
        else App.post(() -> get().makeText(text));
    }

    public static void progress(Context context) {
        if (context == null) return;
        // 异步回调回来时 Activity 可能已销毁：此时 show() 抛 BadTokenException 崩溃，
        // 进度框直接不弹（结果提示走 Toast，不受影响）。
        Activity activity = findActivity(context);
        if (activity != null && (activity.isFinishing() || activity.isDestroyed())) return;
        dismiss();
        get().create(context);
    }

    private static Activity findActivity(Context context) {
        Context cursor = context;
        while (cursor != null) {
            if (cursor instanceof Activity activity) return activity;
            cursor = cursor instanceof ContextWrapper wrapper ? wrapper.getBaseContext() : null;
        }
        return null;
    }

    public static void dismiss() {
        try {
            if (get().mDialog != null) get().mDialog.dismiss();
        } catch (Exception ignored) {
        }
    }

    public static void dismissToast() {
        try {
            if (get().mToast != null) get().mToast.cancel();
        } catch (Exception ignored) {
        }
    }

    private void create(Context context) {
        try {
            ViewProgressBinding binding = ViewProgressBinding.inflate(LayoutInflater.from(context));
            mDialog = new WebHtvAlertDialogBuilder(context).setView(binding.getRoot()).create();
            if (mDialog.getWindow() != null) {
                mDialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            }
            mDialog.show();
        } catch (RuntimeException e) {
            // 含 BadTokenException：检查与 show 之间 Activity 被销毁的竞态，吞掉不崩。
            mDialog = null;
        }
    }

    private void makeText(String text) {
        try {
            if (mToast != null) mToast.cancel();
            mToast = Toast.makeText(App.get(), text, Toast.LENGTH_LONG);
            mToast.show();
        } catch (RuntimeException ignored) {
        }
    }
}
