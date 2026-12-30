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
 * 播放降级面走 {@link #showUnavailableOncePerProcess} /
 * {@link #showCorruptOnPlaybackDegrade}：同一进程内同模块同状态只弹
 * 一次，用户取消后切集/下一集不再反复弹（重新下载恢复后状态变化，
 * 自然不再触发）。
 */
public final class ModulePrompt {

    private static final long DEDUP_WINDOW_MS = 60_000L;
    private static String lastPromptKey;
    private static long lastPromptAt;
    /** 播放降级提示已弹/待弹的「模块:状态」键，进程内只弹一次。 */
    private static final java.util.Set<String> shownOnceKeys = new java.util.HashSet<>();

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
     * 播放面降级提示：同模块同状态整个进程只弹一次（取消后切集不重弹，
     * 不靠 60 秒窗口——一集远超 60 秒，窗口去重等于每集弹一次）。
     * 无前台页/已在模块页时不消耗这次机会，下次降级再试。
     */
    public static void showUnavailableOncePerProcess(ModuleUnavailableException error) {
        if (error == null || error.definition == null) return;
        String key = error.definition.id + ":" + error.state;
        synchronized (ModulePrompt.class) {
            if (!shownOnceKeys.add(key)) return;
        }
        App.post(() -> {
            Activity activity = App.activity();
            if (activity == null || activity.isFinishing() || activity.isDestroyed()
                    || activity instanceof ModuleActivity) {
                synchronized (ModulePrompt.class) {
                    shownOnceKeys.remove(key);
                }
                return;
            }
            showUnavailable(activity, error);
        });
    }

    /**
     * 播放实际降级（如杜比视界回落 HDR10 基础层）时，若模块是判损坏
     * （旧包关键库缺 SONAME 等）则弹「去重新下载」提示，进程内一次。
     * 只认 CORRUPT：未安装/已关闭是用户选择，不在播放面 nag；过期同理
     * 由模块页/入口提示。判定在主线程做——只用于文件数少的模块
     * （杜比 2 件），python_ext 上千文件不要走这里。
     */
    public static void showCorruptOnPlaybackDegrade(ModuleDefinition definition) {
        if (definition == null) return;
        synchronized (ModulePrompt.class) {
            // 本进程已弹过损坏提示就不再每集重复判定/投递。
            if (shownOnceKeys.contains(
                    definition.id + ":" + ModuleUnavailableException.State.CORRUPT)) return;
        }
        App.post(() -> {
            Activity activity = App.activity();
            if (activity == null || activity.isFinishing() || activity.isDestroyed()
                    || activity instanceof ModuleActivity) return;
            ModuleUnavailableException.State state =
                    ModuleManager.getInstance(activity).unavailableState(definition);
            if (state == ModuleUnavailableException.State.CORRUPT) {
                showUnavailableOncePerProcess(
                        new ModuleUnavailableException(definition, state));
            }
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

    /**
     * 当前真实状态（null=可用）：python_ext 上千文件不在主线程全量
     * stat，只查 SONAME 四件+清单（与下方 others 判定同口径）；
     * 其余模块走 unavailableState 全判定。
     */
    private static ModuleUnavailableException.State currentState(
            Activity activity, ModuleDefinition definition) {
        ModuleManager manager = ModuleManager.getInstance(activity);
        if (ModuleDefinition.PYTHON_EXT.id.equals(definition.id)) {
            if (manager.installedManifest(definition.id) == null) {
                // 与 ModuleManager.getStatus 同口径：空残留目录不是损坏。
                java.io.File dir = manager.moduleDir(definition.id);
                boolean hasFiles = dir.isDirectory()
                        && dir.list() != null && dir.list().length > 0;
                return hasFiles
                        ? ModuleUnavailableException.State.CORRUPT
                        : ModuleUnavailableException.State.NOT_INSTALLED;
            }
            if (manager.statusReason(definition.id) != null) {
                return ModuleUnavailableException.State.CORRUPT;
            }
            return manager.isEnabled(definition.id)
                    ? null : ModuleUnavailableException.State.DISABLED;
        }
        return manager.unavailableState(definition);
    }

    private static void show(Activity activity, ModuleDefinition definition,
                             ModuleUnavailableException.State state, Runnable onCancel) {
        // 显示前复检（2026-12-30）：异常抛出与弹窗投递之间组件可能
        // 已装好/恢复（重装换位窗口、瞬时读失败），此前直接用异常
        // 携带的旧状态弹「已损坏」，原因行甚至为空，用户以为装好
        // 又坏。已恢复就不弹、按取消回落；状态变了按新状态弹。
        ModuleUnavailableException.State current = currentState(activity, definition);
        if (current == null) {
            if (onCancel != null) onCancel.run();
            return;
        }
        state = current;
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
        String message = activity.getString(messageRes, definition.displayName);
        // 损坏/过期带上具体原因（旧包缺 SONAME、文件缺失、ABI 不符…），
        // 不再只说「已损坏」让用户无从判断重下是否有用。
        if (state == ModuleUnavailableException.State.CORRUPT
                || state == ModuleUnavailableException.State.OUTDATED) {
            String reason = ModuleManager.getInstance(activity)
                    .statusReason(definition.id);
            // 原因行永不缺席：判定与复检之间状态刚变化时 statusReason
            // 可能为 null，此前弹窗就只剩「已损坏」无原因（用户截图
            // 正是这种），兜底说清是瞬时不一致、重下或重启可解。
            if (reason == null || reason.isEmpty()) {
                reason = "组件状态刚发生变化（可能正在安装或刚装好），"
                        + "重新下载一次即可；若刚装好，先重启应用再看";
            }
            message = message + "\n（原因：" + reason + "）";
            // 双旧包（如 Python 与杜比同时缺 SONAME）一次说清：
            // 只报当前这个，用户修完一个又被下一个拦下，以为没修
            // 好。列出其余同样损坏/过期的组件，组件页里逐个重下
            // 或下载全部一次修完。判定只查小文件模块的状态快检，
            // python_ext 上千文件不在主线程全量 stat——它只查
            // SONAME 四件（statusReason 同口径），这里用
            // unavailableState 会走 quickCheck，故跳过它、单独用
            // statusReason 判损坏。
            java.util.List<String> others = new java.util.ArrayList<>();
            ModuleManager manager = ModuleManager.getInstance(activity);
            for (ModuleDefinition other : ModuleDefinition.ALL) {
                if (other.id.equals(definition.id)) continue;
                ModuleUnavailableException.State otherState =
                        ModuleDefinition.PYTHON_EXT.id.equals(other.id)
                                ? null : manager.unavailableState(other);
                boolean bad = ModuleDefinition.PYTHON_EXT.id.equals(other.id)
                        ? manager.statusReason(other.id) != null
                                && manager.installedManifest(other.id) != null
                        : otherState == ModuleUnavailableException.State.CORRUPT
                                || otherState
                                == ModuleUnavailableException.State.OUTDATED;
                if (bad) others.add(other.displayName);
            }
            if (!others.isEmpty()) {
                message = message + "\n另外还有组件同样需要重新下载："
                        + String.join("、", others)
                        + "。可在组件页逐个重新下载，或下载全部一次修完。";
            }
        }
        new WebHtvAlertDialogBuilder(activity)
                .setMessage(message)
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
