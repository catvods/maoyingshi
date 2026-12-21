package com.github.maoyingshi.osc.tv.module;

import android.app.Activity;

import androidx.fragment.app.Fragment;

import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.theme.WebHtvAlertDialogBuilder;

/**
 * 模块不可用时的统一可点击提示：按状态区分文案与按钮——未安装「去下载」、
 * 已关闭「去开启」、已损坏/已过期「去重新下载」，点按钮直接打开模块页并
 * 滚动到该模块那一行；取消/关闭后按原有回落走，不反复弹。
 *
 * <p>Python 源等无 Activity 在手的入口走
 * {@link #showUnavailableFromForeground(ModuleUnavailableException)}：
 * 取前台 Activity 弹同一对话框，60 秒内同模块同状态只弹一次（聚合搜索/
 * 预载会连环触发）；无前台页（如隔离预载进程）则不弹，异常文案本身兜底。
 */
public final class ModulePrompt {

    private static final long DEDUP_WINDOW_MS = 60_000L;
    private static String lastPromptKey;
    private static long lastPromptAt;

    private ModulePrompt() {
    }

    public static void showMissingModule(Activity activity, ModuleDefinition definition) {
        showMissingModule(activity, definition, null);
    }

    public static void showMissingModule(Activity activity, ModuleDefinition definition,
                                         Runnable onCancel) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()
                || definition == null) {
            if (onCancel != null) onCancel.run();
            return;
        }
        ModuleUnavailableException.State state =
                ModuleManager.getInstance(activity).unavailableState(definition);
        if (state == null) {
            // 判定与弹窗之间模块已恢复可用：不弹，按取消回落走。
            if (onCancel != null) onCancel.run();
            return;
        }
        show(activity, definition, state, onCancel);
    }

    public static void showMissingModule(Fragment fragment, ModuleDefinition definition) {
        showMissingModule(fragment, definition, null);
    }

    public static void showMissingModule(Fragment fragment, ModuleDefinition definition,
                                         Runnable onCancel) {
        if (fragment == null || !fragment.isAdded() || definition == null) {
            if (onCancel != null) onCancel.run();
            return;
        }
        showMissingModule(fragment.requireActivity(), definition, onCancel);
    }

    /** 入口把关抛出的异常转可点击提示（调用方有 Activity 时用）。 */
    public static void showUnavailable(Activity activity,
                                       ModuleUnavailableException error) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()
                || error == null || error.definition == null) return;
        // 直接用异常携带的状态，不在主线程重跑 getStatus
        // （python_ext 清单上千文件，quickCheck 会卡 UI）。
        show(activity, error.definition, error.state, null);
    }

    /**
     * 无 Activity 在手的入口（.py 源加载、字幕脚本等）转可点击提示：
     * 主线程取前台 Activity 弹框直达模块页；已在模块页或无前台页不弹；
     * 同模块同状态 60 秒内只弹一次，避免连环触发刷屏。
     */
    public static void showUnavailableFromForeground(ModuleUnavailableException error) {
        if (error == null || error.definition == null) return;
        String key = error.definition.id + ":" + error.state;
        long now = System.currentTimeMillis();
        synchronized (ModulePrompt.class) {
            if (key.equals(lastPromptKey) && now - lastPromptAt < DEDUP_WINDOW_MS) return;
            lastPromptKey = key;
            lastPromptAt = now;
        }
        App.post(() -> {
            Activity activity = App.activity();
            if (activity == null || activity instanceof ModuleActivity) return;
            showUnavailable(activity, error);
        });
    }

    /**
     * chaquo 侧 Python 扩展缺失提示（状态编码在文案里）转可点击对话框
     * 直达模块页 Python 扩展行；不重跑 python_ext 上千文件的 quickCheck。
     * 源 init/懒 import 失败时调用，文案不含扩展状态则不弹。
     */
    public static void showPythonExtIfNeeded(Throwable error) {
        ModuleUnavailableException unavailable = pythonExtError(error);
        if (unavailable != null) showUnavailableFromForeground(unavailable);
    }

    /**
     * chaquo 侧扩展缺失提示（IllegalStateException，状态编码在文案里）转
     * 四态异常：沿 cause 链找（懒 import 在 home/player/search/live 方法里
     * 抛出后常被上层包装一层，只看顶层 message 会漏）。找不到返回 null。
     * 点播/直播/搜索的错误处理凭此把提示浮到界面，不再吞成空白。
     */
    public static ModuleUnavailableException pythonExtError(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            String message = current.getMessage();
            if (message != null && message.contains("Python 扩展")) {
                ModuleUnavailableException.State state =
                        message.contains("已关闭") ? ModuleUnavailableException.State.DISABLED
                        : message.contains("已损坏") ? ModuleUnavailableException.State.CORRUPT
                        : message.contains("已过期") ? ModuleUnavailableException.State.OUTDATED
                        : message.contains("未安装") ? ModuleUnavailableException.State.NOT_INSTALLED
                        : null;
                if (state != null) {
                    return new ModuleUnavailableException(ModuleDefinition.PYTHON_EXT, state);
                }
            }
            if (current.getCause() == current) break;
        }
        return null;
    }

    private static void show(Activity activity, ModuleDefinition definition,
                             ModuleUnavailableException.State state, Runnable onCancel) {
        int messageRes = switch (state) {
            case DISABLED -> R.string.module_disabled_prompt;
            case CORRUPT -> R.string.module_corrupt_prompt;
            case OUTDATED -> R.string.module_outdated_prompt;
            default -> R.string.module_missing_prompt;
        };
        int actionRes = switch (state) {
            case DISABLED -> R.string.module_go_enable;
            case CORRUPT, OUTDATED -> R.string.module_go_redownload;
            default -> R.string.module_go_download;
        };
        new WebHtvAlertDialogBuilder(activity)
                .setMessage(activity.getString(messageRes, definition.displayName))
                .setPositiveButton(actionRes,
                        (dialog, which) -> ModuleActivity.start(activity, definition.id))
                .setNegativeButton(android.R.string.cancel,
                        (dialog, which) -> {
                            if (onCancel != null) onCancel.run();
                        })
                .setOnCancelListener(dialog -> {
                    if (onCancel != null) onCancel.run();
                })
                .show();
    }
}
