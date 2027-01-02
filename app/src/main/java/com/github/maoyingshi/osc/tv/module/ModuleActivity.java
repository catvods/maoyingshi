package com.github.maoyingshi.osc.tv.module;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.chaquo.Loader;
import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.databinding.ActivityModuleBinding;
import com.github.maoyingshi.osc.tv.databinding.ItemModuleBinding;
import com.github.maoyingshi.osc.tv.player.lut.LutStore;
import com.github.maoyingshi.osc.tv.setting.Setting;
import com.github.maoyingshi.osc.tv.subtitle.RealtimeSubtitleController;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.WebHtvAlertDialogBuilder;
import com.github.maoyingshi.osc.tv.ui.dialog.DialogControlTheme;
import com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme;
import com.github.maoyingshi.osc.tv.utils.Notify;
import com.github.maoyingshi.osc.tv.utils.Task;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 设置里的“模块”页：列出模块（名称、大小、版本、状态），操作是在线下载 / 本地导入 /
 * 删除 / 重新下载；顶部有“下载全部（总包）”。
 *
 * <p>在线下载走 GitHub 代理（见 ModuleDownloader），移动网络下先弹确认；下载中有进度、可取消，
 * 失败可重试。本地导入照实验室导入抄：SAF 选 zip → 拷缓存 → 同一套校验/安装，分包与总包都能导。
 * 手机端与 TV 端共用同一页（TV 上由“请到模块里面下载”提示的按钮进来；TV 设置页本身
 * 是固定三列瓷砖网格，加不进这一行，见任务文档）。
 */
public class ModuleActivity extends AppCompatActivity {

    public static final String EXTRA_MODULE_ID = "module_id";

    public static void start(Context context) {
        start(context, null);
    }

    /** 打开模块页；moduleId 非空时尽量滚动到该模块那一行。 */
    public static void start(Context context, String moduleId) {
        Intent intent = new Intent(context, ModuleActivity.class);
        if (moduleId != null) intent.putExtra(EXTRA_MODULE_ID, moduleId);
        context.startActivity(intent);
    }

    private ActivityModuleBinding binding;
    private ModuleManager modules;
    private com.github.maoyingshi.osc.tv.theme.ThemeTokens panelTokens;
    private ModuleAdapter adapter;

    /**
     * 全量判定缓存（状态/清单/占用/开关）：getStatus 对合并 Python 查关键文件
     * 上千文件、installedSizeBytes 递归整棵目录，此前 refresh() 在主线程
     * 全量跑、下载进度回调还反复触发，进页与下载中都卡。现判定移后台线程
     * 填缓存，UI 先渲染（空列表/旧缓存），进度刷新只拼缓存行不重判定。
     */
    private volatile List<BaseRow> baseRows;
    private volatile int refreshSeq;

    private record BaseRow(ModuleDefinition definition, ModuleStatus status,
                           ModuleManifest manifest, long sizeBytes, boolean enabled,
                           boolean updateAvailable) {
    }

    /** 进行中的下载状态：应用级单例（见 ModuleDownloadState），Activity 重建不丢进度。 */
    private final ModuleDownloadState downloadState = ModuleDownloadState.get();

    /** 本地导入：SAF 文件选择器选 zip（照 LabActivity 的 launcher 抄）。 */
    private final ActivityResultLauncher<Intent> importLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getData() == null || result.getData().getData() == null) return;
                importArchive(result.getData().getData());
            });

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(Setting.wrapDisplay(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ThemeController.applyFromPreferences(this);
        binding = ActivityModuleBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        ThemeController.bindTheme(binding.getRoot());
        panelTokens = PlaybackPanelTheme.tokens(this);
        if (binding.downloadAll instanceof com.google.android.material.button.MaterialButton button) {
            DialogControlTheme.applyPrimaryButton(button, DialogControlTheme.tokens());
        }
        setSupportActionBar(binding.toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setTitle(R.string.setting_module);
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }
        modules = ModuleManager.getInstance(this);
        adapter = new ModuleAdapter();
        binding.list.setLayoutManager(new LinearLayoutManager(this));
        binding.list.setAdapter(adapter);
        binding.downloadAll.setOnClickListener(v -> onDownloadAll());
        refreshFull();
        // 向当前 release 核对各分包 asset 实际大小，回来刷新（离线保留实测兜底值）。
        Task.execute(() -> {
            if (modules.refreshRemoteSizes()) App.post(this::refreshFull);
        });
        String targetId = getIntent().getStringExtra(EXTRA_MODULE_ID);
        if (targetId != null) {
            int position = indexOf(targetId);
            if (position >= 0) {
                // post 到列表布局完成后滚动，不在布局前调 scroll（LabActivity 的教训）。
                binding.list.post(() -> binding.list.scrollToPosition(position));
            }
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_module, menu);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshFull();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        if (item.getItemId() == R.id.action_import) {
            if (!downloadState.isEmpty()) {
                Notify.show(R.string.module_busy);
                return true;
            }
            startLocalImport();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private int indexOf(String moduleId) {
        List<ModuleDefinition> visible = visibleDefinitions();
        for (int i = 0; i < visible.size(); i++) {
            if (visible.get(i).id.equals(moduleId)) return i;
        }
        return -1;
    }

    /** 页面实际列出的模块：全部 11 个（含 VLC、Python 合并组件、Node 与 Exo 软解）。 */
    private static List<ModuleDefinition> visibleDefinitions() {
        return new ArrayList<>(ModuleDefinition.ALL);
    }

    /** 只拼缓存行 + 下载进度（主线程零 IO）：进度/阶段回调走这里。 */
    private void refresh() {
        binding.downloadAll.setEnabled(downloadState.isEmpty());
        List<BaseRow> base = baseRows;
        if (base == null) return;
        List<Row> rows = new ArrayList<>(base.size());
        for (BaseRow row : base) {
            ModuleDownloadState.State state = downloadState.snapshot(row.definition().id);
            // 总包下载时进度记在 "all" 键上，各行都显示同一进度。
            if (state == null) state = downloadState.snapshot("all");
            rows.add(new Row(row.definition(), row.status(), row.manifest(),
                    row.sizeBytes(), state, row.enabled(),
                    !downloadState.isEmpty(), row.updateAvailable()));
        }
        adapter.setRows(rows);
    }

    /** 全量判定移后台线程，结果回来填缓存再渲染；旧一轮结果作废。 */
    private void refreshFull() {
        int seq = ++refreshSeq;
        refresh();
        Task.execute(() -> {
            List<BaseRow> base = buildBaseRows();
            App.post(() -> {
                if (seq != refreshSeq || isFinishing() || isDestroyed()) return;
                baseRows = base;
                refresh();
            });
        });
    }

    private List<BaseRow> buildBaseRows() {
        List<BaseRow> rows = new ArrayList<>();
        for (ModuleDefinition definition : visibleDefinitions()) {
            ModuleStatus status = modules.getStatus(definition.id);
            ModuleManifest manifest = status == ModuleStatus.NOT_INSTALLED
                    ? null : modules.installedManifest(definition.id);
            // 未安装显示分包 zip 真实下载大小，已安装显示磁盘实际占用，两口径分开标注。
            long size = status == ModuleStatus.NOT_INSTALLED
                    ? modules.downloadSizeBytes(definition)
                    : modules.installedSizeBytes(definition.id);
            rows.add(new BaseRow(definition, status, manifest, size,
                    modules.isEnabled(definition.id),
                    modules.hasContentUpdate(definition.id)));
        }
        return rows;
    }

    private static final class Row {
        final ModuleDefinition definition;
        final ModuleStatus status;
        final ModuleManifest manifest;
        final long sizeBytes;
        final Integer downloadingPercent;
        final long downloadDone;
        final long downloadTotal;
        final ModuleProgress.Stage downloadStage;
        final boolean enabled;
        /** 有下载/导入在跑：开关禁用，行操作由各入口忙碌守卫拦。 */
        final boolean busy;
        /** 已装内容版本低于本版期望：状态显示「可更新」，点行一键更新。 */
        final boolean updateAvailable;

        Row(ModuleDefinition definition, ModuleStatus status, ModuleManifest manifest,
            long sizeBytes, ModuleDownloadState.State state, boolean enabled,
            boolean busy, boolean updateAvailable) {
            this.definition = definition;
            this.status = status;
            this.manifest = manifest;
            this.sizeBytes = sizeBytes;
            this.downloadingPercent = state == null ? null : state.percent;
            this.downloadDone = state == null ? 0L : state.done;
            this.downloadTotal = state == null ? 0L : state.total;
            this.downloadStage = state == null ? null : state.stage;
            this.enabled = enabled;
            this.busy = busy;
            this.updateAvailable = updateAvailable;
        }
    }

    private static String formatSize(long bytes) {
        return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
    }

    private String statusText(ModuleStatus status) {
        return switch (status) {
            case INSTALLED -> getString(R.string.module_status_installed);
            case OUTDATED -> getString(R.string.module_status_outdated);
            case CORRUPT -> getString(R.string.module_status_corrupt);
            default -> getString(R.string.module_status_not_installed);
        };
    }

    // ---------- 行操作 ----------

    private void onRowClick(Row row) {
        // 未安装时开关显示关且禁用（见 onBindViewHolder），但行本身要能点开下载，
        // 不能被启用偏好挡住。损坏/过期同理：getStatus 不看开关、入口弹窗
        // （ModulePrompt）也按损坏/过期优先于开关引导「去重新下载」直达此行，
        // 若这里再以开关关着拦下，用户不自己先拨开关就走不通重新下载。
        // 只有完好安装（INSTALLED）被关掉的才提示先打开开关，行为不变。
        if (!row.enabled && row.status == ModuleStatus.INSTALLED
                && !row.updateAvailable) {
            Notify.show(R.string.module_disabled_hint);
            return;
        }
        List<String> actions = new ArrayList<>();
        List<Runnable> handlers = new ArrayList<>();
        if (row.downloadingPercent != null) {
            actions.add(getString(android.R.string.cancel));
            handlers.add(() -> cancelDownload(row.definition));
        } else {
            // 损坏/过期与完好安装一样是「重新下载」，与入口弹窗文案一致；
            // 只有未安装是「下载」。
            boolean hasExisting = row.status != ModuleStatus.NOT_INSTALLED;
            actions.add(getString(row.updateAvailable
                    ? R.string.module_update
                    : hasExisting
                    ? R.string.module_redownload : R.string.module_download));
            // 关着的损坏/过期模块点重新下载即修复意图：下载真正开始时
            // 自动打开开关，装好直接可用，不用再回来拨一次（见
            // startOnlineDownload）。导入是通用选包（未必含本模块），
            // 不自动开启，装好后拨开关即可；删除更不动开关。
            boolean enableForRepair = !row.enabled
                    && (row.status == ModuleStatus.CORRUPT
                    || row.status == ModuleStatus.OUTDATED);
            handlers.add(() -> startOnlineDownload(row.definition, enableForRepair));
            actions.add(getString(R.string.module_import));
            handlers.add(this::startLocalImport);
            if (row.status != ModuleStatus.NOT_INSTALLED) {
                actions.add(getString(R.string.module_delete));
                handlers.add(() -> confirmDelete(row.definition));
            }
        }
        String[] items = actions.toArray(new String[0]);
        new WebHtvAlertDialogBuilder(this)
                .setTitle(row.definition.displayName)
                .setItems(items, (dialog, which) -> handlers.get(which).run())
                .show();
    }

    /**
     * 启用开关：只改开关本身，不删文件、不动下载逻辑。关掉的内核下次播放由现有回落路径
     * 回到 EXO（PlayerSetting.isPlayerAvailable），再打开直接恢复可用，不用重新下载。
     * Python 关掉后当前进程立即回到提示态：PyLoader 每次取源重新把关，
     * PythonExt 下次加载源时摘掉 sys.path，不用重启 App。
     * 关掉时立即停能停的（实时字幕识别器、LUT 预设缓存）；已载入的原生库
     * 无法卸载、正在播放的不打断，入口把关保证下次进入按新状态走，并如实提示。
     */
    private void onToggleEnabled(ModuleDefinition definition, boolean enabled) {
        modules.setEnabled(definition.id, enabled);
        // 先更新缓存里的开关态，免得后台判定回来前开关被旧缓存弹回去。
        List<BaseRow> base = baseRows;
        if (base != null) {
            List<BaseRow> updated = new ArrayList<>(base.size());
            for (BaseRow row : base) {
                updated.add(row.definition().id.equals(definition.id)
                        ? new BaseRow(row.definition(), row.status(), row.manifest(),
                                row.sizeBytes(), enabled, row.updateAvailable())
                        : row);
            }
            baseRows = updated;
        }
        if (!enabled) {
            afterModuleDisabledOrDeleted(definition);
        } else {
            // 重新开启算修复：重置提示记忆，之后再关/再坏重新提示。
            ModulePrompt.onModuleRepaired(definition.id);
        }
        refreshFull();
    }

    /** 关/删模块的即时副作用 + 无法即时卸载时的如实提示。 */
    private void afterModuleDisabledOrDeleted(ModuleDefinition definition) {
        if (ModuleDefinition.SHERPA.id.equals(definition.id)) {
            // 正在运行的实时字幕立即停，不等下次开启才发现关了还在识别。
            RealtimeSubtitleController.get().disable();
            return;
        }
        afterModuleChanged(definition.id);
        if (ModuleDefinition.PYTHON.id.equals(definition.id)
                && pythonStartedInProcess()) {
            // Python 已在本进程启动（解释器无法卸载/重启）：
            // 关/删后新取源立即回提示态，但已打开的源可能仍在
            // 跑，如实提示重启后完全生效，不假装已彻底停掉。
            Notify.show("Python 已在本进程启动，关/删后新打开的 Python 源"
                    + "立即回到提示态；重启应用后完全生效");
            return;
        }
        boolean nativeLoaded = !definition.loadOrder.isEmpty()
                && modules.wasLoadedInProcess(definition.id);
        boolean fontsRegistered = ModuleDefinition.FONTS.id.equals(definition.id)
                && modules.wasLoadedInProcess(definition.id);
        if (nativeLoaded || fontsRegistered) {
            // .so / 已注册字体无法从本进程卸载：当前画面/播放不打断，
            // 下次进入（新播放/新页面）起按关/删后状态回落或提示。
            Notify.show(getString(R.string.module_disable_next_entry,
                    definition.displayName));
        }
    }

    private void confirmDelete(ModuleDefinition definition) {
        // 下载/导入忙碌时不给删：删与装同一组件并发会互相踩
        // 目录（deleteModule 已取 per-module 锁串行，这里先在
        // UI 层明确拦下，不让用户点了没反应地排队）。
        if (!downloadState.isEmpty()) {
            Notify.show(R.string.module_busy);
            return;
        }
        new WebHtvAlertDialogBuilder(this)
                .setMessage(getString(R.string.module_delete) + " " + definition.displayName + "?")
                .setPositiveButton(R.string.module_delete, (dialog, which) -> {
                    if (!downloadState.isEmpty()) {
                        Notify.show(R.string.module_busy);
                        return;
                    }
                    Task.execute(() -> {
                            // 递归删整棵目录（合并 Python 上千文件）不在主线程做。
                            if (modules.deleteModule(definition.id)) {
                                App.post(() -> {
                                    afterModuleDisabledOrDeleted(definition);
                                    refreshFull();
                                });
                            }
                    });
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void cancelDownload(ModuleDefinition definition) {
        ModuleProgress.CancellationToken token = downloadState.token(definition.id);
        // 总包下载时令牌记在 "all" 键上。
        if (token == null) token = downloadState.token("all");
        if (token != null) token.cancel();
    }

    // ---------- 在线下载 ----------

    private void onDownloadAll() {
        if (!downloadState.isEmpty()) {
            Notify.show(R.string.module_busy);
            return;
        }
        final long totalBytes = modules.totalDownloadSizeBytes();
        confirmMobile(totalBytes, () -> Task.execute(() -> {
            ModuleProgress.CancellationToken token = new ModuleProgress.CancellationToken();
            if (!registerDownload("all", token)) {
                App.post(() -> Notify.show(R.string.module_busy));
                return;
            }
            modules.downloadAndInstallAll(token, new ModuleManager.DownloadCallback() {
                @Override
                public void onProgress(long done, long total) {
                    postProgress("all", done, total);
                }

                @Override
                public void onStage(ModuleProgress.Stage stage) {
                    postStage("all", stage);
                }

                @Override
                public void onFinished(List<ModuleInstaller.InstallResult> results,
                                       String downloadError) {
                    unregisterDownload("all");
                    App.post(() -> onDownloadFinished(results, downloadError));
                }
            });
        }));
    }

    private void startOnlineDownload(ModuleDefinition definition,
                                     boolean enableForRepair) {
        if (!downloadState.isEmpty()) {
            Notify.show(R.string.module_busy);
            return;
        }
        confirmMobile(modules.downloadSizeBytes(definition), () -> {
            // 移动网络确认通过、下载真正开始才自动开启：忙碌被拦或
            // 用户在确认框取消时都不动开关偏好。
            if (enableForRepair) onToggleEnabled(definition, true);
            startOnlineDownloadInternal(definition);
        });
    }

    private void startOnlineDownloadInternal(ModuleDefinition definition) {
        Task.execute(() -> {
            ModuleProgress.CancellationToken token = new ModuleProgress.CancellationToken();
            if (!registerDownload(definition.id, token)) {
                App.post(() -> Notify.show(R.string.module_busy));
                return;
            }
            modules.downloadAndInstall(definition, token, new ModuleManager.DownloadCallback() {
                @Override
                public void onProgress(long done, long total) {
                    postProgress(definition.id, done, total);
                }

                @Override
                public void onStage(ModuleProgress.Stage stage) {
                    postStage(definition.id, stage);
                }

                @Override
                public void onFinished(List<ModuleInstaller.InstallResult> results,
                                       String downloadError) {
                    unregisterDownload(definition.id);
                    App.post(() -> onDownloadFinished(results, downloadError));
                }
            });
        });
    }

    /** 移动网络下先弹确认；Wi-Fi 或无网判断失败时直接下（下载失败再报）。 */
    private void confirmMobile(long bytes, Runnable start) {
        if (modules.isWifi()) {
            start.run();
            return;
        }
        new WebHtvAlertDialogBuilder(this)
                .setMessage(getString(R.string.module_mobile_confirm, formatSize(bytes)))
                .setPositiveButton(R.string.module_download, (dialog, which) -> start.run())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** 原子登记忙碌态（下载/导入共用）：已有任务在跑返回 false。 */
    private boolean registerDownload(String key, ModuleProgress.CancellationToken token) {
        boolean registered = downloadState.tryRegister(key, token);
        if (registered) App.post(this::refresh);
        return registered;
    }

    private void unregisterDownload(String key) {
        downloadState.unregister(key);
    }

    private void postProgress(String key, long done, long total) {
        downloadState.updateProgress(key, done, total);
        App.post(this::refresh);
    }

    private void postStage(String key, ModuleProgress.Stage stage) {
        downloadState.updateStage(key, stage);
        App.post(this::refresh);
    }

    /** 当前下载阶段：代理 host / 直连，第 2 次尝试起标第几次重试。 */
    private String stageText(ModuleProgress.Stage stage) {
        String text = stage.kind == ModuleProgress.Stage.Kind.PROBING
                ? getString(R.string.module_download_stage_probing)
                : stage.kind == ModuleProgress.Stage.Kind.DIRECT
                ? getString(R.string.module_download_stage_direct)
                : getString(R.string.module_download_stage_proxy, stage.host);
        if (stage.attempt > 1) {
            text += " · " + getString(R.string.module_download_stage_retry,
                    stage.attempt - 1, stage.maxAttempts - 1);
        }
        return text;
    }

    private void onDownloadFinished(List<ModuleInstaller.InstallResult> results,
                                    String downloadError) {
        if (downloadError != null) {
            Notify.show(getString(R.string.module_download_failed, downloadError));
            refreshFull();
            return;
        }
        int ok = 0;
        boolean pythonInstalled = false;
        List<String> failures = new ArrayList<>();
        List<String> skippedNotes = new ArrayList<>();
        for (ModuleInstaller.InstallResult result : results) {
            if (result.skipped) {
                // 跳过不计数、不算失败：总包里的旧扩展分包静默
                // 跳过；单独导入时下方凭说明明确提示，不报成功。
                if (result.note != null && !result.note.isEmpty()) {
                    skippedNotes.add(result.note);
                }
                continue;
            }
            if (result.success) {
                ok++;
                afterModuleChanged(result.moduleId);
                if (ModuleDefinition.PYTHON.id.equals(result.moduleId)) {
                    pythonInstalled = true;
                }
            } else {
                // 每个失败都点名带原因：总包/本地导入部分失败时
                // 此前只要有一个成功就只弹「安装成功」，失败的
                // 几个被吞掉，用户以为全装好了。
                ModuleDefinition definition =
                        ModuleDefinition.byId(result.moduleId);
                String name = definition != null ? definition.displayName
                        : result.moduleId != null ? result.moduleId : "组件包";
                failures.add(name + "："
                        + (result.error != null ? result.error : "未知原因"));
            }
        }
        if (failures.isEmpty() && ok > 0) {
            if (pythonInstalled && pythonStartedInProcess()) {
                // Python 已在本进程启动：新装组件的原生库/扩展
                // 无法热替换进已启动解释器，如实提示重启后完全
                // 生效，不只报「安装成功」让用户以为立即全好。
                Notify.show("Python 组件已安装；Python 已在本进程启动，"
                        + "重启应用后完全生效");
            } else {
                Notify.show(getString(R.string.module_install_success));
            }
        } else {
            StringBuilder message = new StringBuilder();
            if (ok > 0) {
                message.append("已成功安装 ").append(ok).append(" 个组件。\n\n");
            }
            if (failures.isEmpty() && !skippedNotes.isEmpty()) {
                // 单独导入旧扩展包等全跳过情形：明确说明已并入
                // 请下 Python 组件，绝不报安装成功。
                for (String note : skippedNotes) {
                    if (message.length() > 0) message.append("\n");
                    message.append(note);
                }
            } else if (failures.isEmpty()) {
                message.append("没有组件被安装（安装包为空或不含组件）。");
            } else {
                message.append(failures.size()).append(" 个组件安装失败：");
                for (String failure : failures) {
                    message.append("\n· ").append(failure);
                }
                for (String note : skippedNotes) {
                    message.append("\n· ").append(note);
                }
            }
            if (!isFinishing() && !isDestroyed()) {
                new WebHtvAlertDialogBuilder(this)
                        .setMessage(message.toString())
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
            } else {
                Notify.show(message.toString());
            }
        }
        refreshFull();
    }

    // ---------- 本地导入 ----------

    private void startLocalImport() {
        // 下载/导入忙碌时拦再导入（菜单与行内入口共用此守卫）。
        if (!downloadState.isEmpty()) {
            Notify.show(R.string.module_busy);
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        importLauncher.launch(intent);
    }

    private void importArchive(Uri uri) {
        // 导入登记忙碌态：选包期间下载可能已开始，这里原子登记，
        // 登记不上明确报忙不并发装；登记后下载/删除/再导入都
        // 被 downloadState 守卫拦下，结束必注销（见各出口）。
        ModuleProgress.CancellationToken token =
                new ModuleProgress.CancellationToken();
        if (!registerDownload("import", token)) {
            Notify.show(R.string.module_busy);
            return;
        }
        Notify.show(R.string.module_importing);
        Task.execute(() -> {
            File cache = new File(getCacheDir(), "module_" + System.currentTimeMillis() + ".zip");
            try (InputStream in = getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(cache)) {
                if (in == null) throw new IOException("无法读取文件");
                byte[] buffer = new byte[16384];
                int length;
                while ((length = in.read(buffer)) != -1) out.write(buffer, 0, length);
            } catch (Exception e) {
                cache.delete();
                unregisterDownload("import");
                String message = e.getMessage() == null
                        ? e.getClass().getSimpleName() : e.getMessage();
                App.post(() -> {
                    Notify.show(getString(R.string.module_install_failed, message));
                    refresh();
                });
                return;
            }
            List<ModuleInstaller.InstallResult> results;
            try {
                results = modules.installZip(cache);
            } catch (RuntimeException e) {
                // 安装抛运行时异常也要注销忙碌态，否则导入登记
                // 残留、此后下载/删除/导入全被误拦。
                cache.delete();
                unregisterDownload("import");
                String message = e.getMessage() == null
                        ? e.getClass().getSimpleName() : e.getMessage();
                App.post(() -> {
                    Notify.show(getString(R.string.module_install_failed, message));
                    refresh();
                });
                return;
            }
            cache.delete();
            unregisterDownload("import");
            App.post(() -> onDownloadFinished(results, null));
        });
    }

    /**
     * Python 是否已在本进程启动：PyLoader/字幕运行时启动后经
     * markLoadedInProcess 标记；经其他 Loader 入口（如 JsLoader）
     * 启动的由 chaquo 侧进程标志兜底，两边任一为真即已启动。
     */
    private boolean pythonStartedInProcess() {
        return modules.wasLoadedInProcess(ModuleDefinition.PYTHON.id)
                || Loader.isPythonStartedInProcess();
    }

    /** LUT 模块装/关/删后清预设缓存，否则列表不更新（见 LutStore.clearCache）。 */
    private void afterModuleChanged(String moduleId) {
        if (ModuleDefinition.LUT.id.equals(moduleId)) LutStore.clearCache();
    }

    // ---------- 列表 ----------

    private class ModuleAdapter extends RecyclerView.Adapter<ModuleAdapter.Holder> {

        private List<Row> rows = new ArrayList<>();

        void setRows(List<Row> rows) {
            this.rows = rows;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(ItemModuleBinding.inflate(
                    LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            if (ThemeController.glassEnabled()) {
                PlaybackPanelTheme.applyRow(holder.itemView, panelTokens);
            }
            Row row = rows.get(position);
            holder.binding.title.setText(row.definition.displayName);
            String subtitle = getString(row.status == ModuleStatus.NOT_INSTALLED
                    ? R.string.module_download_size : R.string.module_installed_size,
                    formatSize(row.sizeBytes));
            if (row.manifest != null && row.manifest.moduleVersion != null) {
                subtitle += " · " + row.manifest.moduleVersion;
            }
            if (row.updateAvailable) {
                subtitle += " · " + getString(R.string.module_update_available_hint);
            }
            if (row.downloadingPercent != null) {
                subtitle = getString(R.string.module_downloading,
                        Math.max(0, row.downloadingPercent));
                if (row.downloadTotal > 0) {
                    subtitle += " · " + getString(R.string.module_downloading_size,
                            formatSize(row.downloadDone), formatSize(row.downloadTotal));
                } else if (row.downloadDone > 0) {
                    subtitle += " · " + getString(R.string.module_downloading_size_unknown,
                            formatSize(row.downloadDone));
                }
                if (row.downloadStage != null) {
                    subtitle += " · " + stageText(row.downloadStage);
                }
            }
            holder.binding.subtitle.setText(subtitle);
            holder.binding.status.setText(row.updateAvailable
                    ? getString(R.string.module_status_update_available)
                    : statusText(row.status));
            boolean notInstalled = row.status == ModuleStatus.NOT_INSTALLED;
            boolean needsRepair = row.status == ModuleStatus.CORRUPT
                    || row.status == ModuleStatus.OUTDATED;
            // 关了只留名字和开关：下载箭头、大小/版本、状态都藏起来，行点开也不再给下载/导入。
            // 未安装例外：大小和“未安装”状态要留着，行点开给下载。
            // 损坏/过期例外：开关关着也要显示“已损坏/已过期”状态与大小/版本，
            // 行点开给重新下载——入口弹窗正是引导用户来这里重新下载，
            // 藏掉状态就是“不显示损坏”、再拦行点击就是死路（旧 SONAME
            // 缺失的 Python/杜比模块关着时即此情形）。开关本身仍显示关、
            // 可拨，图形样式不变；完好安装被关掉的显示不变。
            int restVisibility = row.enabled || notInstalled || needsRepair
                    || row.updateAvailable
                    ? View.VISIBLE : View.GONE;
            holder.binding.icon.setVisibility(restVisibility);
            holder.binding.subtitle.setVisibility(restVisibility);
            holder.binding.status.setVisibility(restVisibility);
            // 先清监听再设选中态，避免复用时误触发；下载进行中不让拨开关。
            // 未安装不能显示为已启用：开关关且禁用，装好后按启用偏好显示；
            // 启用偏好本身不动，下载入口走行点击。开关形态跟随界面风格
            // （UiStyleSwitchView，与外面 Flutter 页的图形开关一致），
            // 禁用态不淡化，未安装的关态也看得清。
            holder.binding.enableSwitch.refreshStyle();
            holder.binding.enableSwitch.setOnCheckedChangeListener(null);
            holder.binding.enableSwitch.setChecked(row.enabled && !notInstalled);
            holder.binding.enableSwitch.setEnabled(
                    row.downloadingPercent == null && !row.busy && !notInstalled);
            holder.binding.enableSwitch.setOnCheckedChangeListener(
                    (button, checked) -> onToggleEnabled(row.definition, checked));
            holder.binding.getRoot().setOnClickListener(v -> onRowClick(row));
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }

        final class Holder extends RecyclerView.ViewHolder {
            final ItemModuleBinding binding;

            Holder(ItemModuleBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
                // 下载图标 drawable 是写死的白色（给彩色徽标用），浅色背景上看不见；
                // 这里按主题 colorOnSurface 染色，浅深色都看得见。
                TypedValue value = new TypedValue();
                if (itemView.getContext().getTheme().resolveAttribute(
                        com.google.android.material.R.attr.colorOnSurface, value, true)) {
                    binding.icon.setImageTintList(ColorStateList.valueOf(value.data));
                }
            }
        }
    }
}
