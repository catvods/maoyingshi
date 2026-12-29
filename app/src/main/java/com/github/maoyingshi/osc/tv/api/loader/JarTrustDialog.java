package com.github.maoyingshi.osc.tv.api.loader;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import androidx.appcompat.app.AlertDialog;

import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.theme.WebHtvAlertDialogBuilder;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Asks the user before loading an otherwise valid JAR whose digest
 * disagrees with the config. Built through
 * {@link WebHtvAlertDialogBuilder} so the panel, text and buttons
 * follow the active theme tokens (light/dark paired) instead of any
 * fixed palette.
 */
final class JarTrustDialog {

    /** APPROVED / DENIED are explicit user choices; UNAVAILABLE means
     *  nobody could be asked (no foreground activity, main-thread
     *  caller, timeout) and must not be cached as a rejection. */
    enum Result { APPROVED, DENIED, UNAVAILABLE }

    private static final long WAIT_TIMEOUT_MS = TimeUnit.SECONDS.toMillis(120);
    private static final long UI_RETRY_MS = 250L;
    /** One prompt at a time: concurrent mismatched JARs queue here
     *  instead of stacking dialogs. */
    private static final Object PROMPT_LOCK = new Object();

    private JarTrustDialog() {
    }

    static boolean confirm(String expectedMd5, String actualMd5) {
        return confirmResult(expectedMd5, actualMd5, WAIT_TIMEOUT_MS) == Result.APPROVED;
    }

    static boolean confirm(String expectedMd5, String actualMd5, long waitTimeoutMs) {
        return confirmResult(expectedMd5, actualMd5, waitTimeoutMs) == Result.APPROVED;
    }

    static Result confirmResult(String expectedMd5, String actualMd5) {
        return confirmResult(expectedMd5, actualMd5, WAIT_TIMEOUT_MS);
    }

    static Result confirmResult(String expectedMd5, String actualMd5, long waitTimeoutMs) {
        if (Looper.myLooper() == Looper.getMainLooper() || App.get() == null) return Result.UNAVAILABLE;
        synchronized (PROMPT_LOCK) {
            return confirmLocked(expectedMd5, actualMd5, waitTimeoutMs);
        }
    }

    private static Result confirmLocked(String expectedMd5, String actualMd5, long waitTimeoutMs) {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Result> result = new AtomicReference<>(Result.UNAVAILABLE);
        AtomicBoolean decided = new AtomicBoolean();
        AtomicBoolean finished = new AtomicBoolean();
        AtomicReference<AlertDialog> current = new AtomicReference<>();
        Handler handler = new Handler(Looper.getMainLooper());
        Runnable show = new Runnable() {
            @Override
            public void run() {
                if (finished.get() || done.getCount() == 0) return;
                Activity activity = App.get() == null ? null : App.activity();
                if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
                    handler.postDelayed(this, UI_RETRY_MS);
                    return;
                }
                AlertDialog dialog = null;
                try {
                    dialog = build(activity, expectedMd5, actualMd5, value -> {
                        if (!decided.compareAndSet(false, true)) return;
                        result.set(Boolean.TRUE.equals(value) ? Result.APPROVED : Result.DENIED);
                        done.countDown();
                    });
                    if (!current.compareAndSet(null, dialog)) {
                        dialog.dismiss();
                        return;
                    }
                    final AlertDialog shown = dialog;
                    dialog.setOnDismissListener(ignored -> {
                        current.compareAndSet(shown, null);
                        // Rotation (or another config change) dismisses
                        // the dialog without a user decision: re-show
                        // on the new activity instead of failing the
                        // load as if the user had cancelled. The
                        // overall wait timeout still bounds this.
                        if (!finished.get() && !decided.get()
                                && activity.isChangingConfigurations()) {
                            handler.postDelayed(this, UI_RETRY_MS);
                            return;
                        }
                        if (!finished.get() && decided.compareAndSet(false, true)) result.set(Result.DENIED);
                        done.countDown();
                    });
                    dialog.show();
                } catch (RuntimeException unavailable) {
                    // show() can throw when the activity finishes
                    // between the check above and showing. Clear
                    // `current` first: leaving the never-shown
                    // dialog there made every retry build a new
                    // dialog, fail the compareAndSet, dismiss it
                    // and return without reposting — the waiter
                    // then sat out the full timeout with no prompt
                    // ever visible.
                    if (dialog != null) current.compareAndSet(dialog, null);
                    if (!finished.get()) handler.postDelayed(this, UI_RETRY_MS);
                }
            }
        };
        handler.post(show);
        try {
            if (!done.await(waitTimeoutMs, TimeUnit.MILLISECONDS)) {
                // Timed out (never shown, or shown and ignored): not a
                // user decision. Stop the retry loop so no dialog pops
                // up later for a load that already failed closed.
                finished.set(true);
                result.set(Result.UNAVAILABLE);
                App.post(() -> {
                    AlertDialog dialog = current.getAndSet(null);
                    if (dialog != null) dialog.dismiss();
                });
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            finished.set(true);
            result.set(Result.UNAVAILABLE);
            App.post(() -> {
                AlertDialog dialog = current.getAndSet(null);
                if (dialog != null) dialog.dismiss();
            });
        }
        return result.get();
    }

    static AlertDialog build(Activity activity, String expectedMd5, String actualMd5,
                             Consumer<Boolean> onChoice) {
        AlertDialog dialog = new WebHtvAlertDialogBuilder(activity, R.style.Theme_WebHTV_Dialog)
                .setTitle(R.string.jar_md5_mismatch_title)
                .setMessage(activity.getString(R.string.jar_md5_mismatch_message, expectedMd5, actualMd5))
                .setNegativeButton(R.string.dialog_cancel, (ignored, which) -> onChoice.accept(Boolean.FALSE))
                .setPositiveButton(R.string.jar_md5_mismatch_load, (ignored, which) -> onChoice.accept(Boolean.TRUE))
                .setCancelable(true)
                .create();
        // Default focus on 取消, not 加载: on TV the first OK press
        // after the prompt appears (often aimed at whatever was
        // loading) must not approve a mismatched JAR by reflex.
        dialog.setOnShowListener(ignored -> {
            android.widget.Button cancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            if (cancel != null) cancel.requestFocus();
        });
        return dialog;
    }
}
