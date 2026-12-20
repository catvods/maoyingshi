package com.github.maoyingshi.osc.tv.watch;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;

import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.api.SiteApi;
import com.github.maoyingshi.osc.tv.bean.Result;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.theme.WebHtvAlertDialogBuilder;
import com.github.maoyingshi.osc.tv.utils.Notify;
import com.github.maoyingshi.osc.tv.utils.Util;
import com.github.maoyingshi.osc.tv.utils.Task;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 一起看房间页（手机/TV 共用，main 包）。EXO 内核独立播放，
 * 房主控制同步，客人跟随（进度条只读）。聊天 + 弹幕飘屏 + 成员列表。
 */
public class WatchRoomActivity extends AppCompatActivity implements WatchSession.Listener {

    /** 建房参数：由播放页组装，经入口弹窗传入。 */
    public static final class CreateParams {
        public String title = "";
        public String epName = "";
        public int epIndex = -1;
        public String url = "";
        public Map<String, String> headers = new HashMap<>();
        public long pos;
        public String siteKey = "";
        public String flag = "";
        public List<String> episodeNames = new ArrayList<>();
        public List<String> episodeUrls = new ArrayList<>();
    }

    private static final String EXTRA_HOST = "host";
    private static final String EXTRA_CODE = "code";
    private static final String EXTRA_NICKNAME = "nickname";
    private static final String EXTRA_PASSWORD = "password";
    private static final String EXTRA_PARAMS = "params";
    private static final long SYNC_INTERVAL_MS = 3_000;
    private static final long CORRECT_THRESHOLD_MS = 1_500;

    public static void startHost(Context context, String roomCode, String nickname, String password, CreateParams params) {
        Intent intent = new Intent(context, WatchRoomActivity.class);
        intent.putExtra(EXTRA_HOST, true);
        intent.putExtra(EXTRA_CODE, roomCode);
        intent.putExtra(EXTRA_NICKNAME, nickname);
        intent.putExtra(EXTRA_PASSWORD, password);
        intent.putExtra(EXTRA_PARAMS, paramsToJson(params));
        context.startActivity(intent);
    }

    public static void startGuest(Context context, String roomCode, String nickname, String password) {
        Intent intent = new Intent(context, WatchRoomActivity.class);
        intent.putExtra(EXTRA_HOST, false);
        intent.putExtra(EXTRA_CODE, roomCode);
        intent.putExtra(EXTRA_NICKNAME, nickname);
        intent.putExtra(EXTRA_PASSWORD, password);
        context.startActivity(intent);
    }

    private final Handler handler = new Handler(Looper.getMainLooper());

    private boolean host;
    private String roomCode = "";
    private String password = "";
    private CreateParams params = new CreateParams();
    private WatchSession session;
    private ExoPlayer player;
    private DefaultHttpDataSource.Factory httpFactory;

    private LinearLayout rootView;
    private View controlsView;
    private View topBar;
    private TextView titleView;
    private TextView subTitleView;
    private TextView membersCountView;
    private TextView statusView;
    private View playerFrame;
    private View episodesScroll;
    private View membersScroll;
    private View inputRow;
    private TextView fullscreenButton;
    private boolean fullscreen;
    // System-bar colours from before fullscreen forced them black,
    // restored on exit (Integer.MIN_VALUE = not captured).
    private int savedStatusBarColor = Integer.MIN_VALUE;
    private int savedNavigationBarColor = Integer.MIN_VALUE;
    private boolean statusWanted;
    private PlayerView playerView;
    private DanmakuOverlayView danmakuView;
    private ProgressBar loadingView;
    private View errorView;
    private TextView errorText;
    private TextView playPauseButton;
    private TextView positionView;
    private TextView durationView;
    private SeekBar seekBar;
    private LinearLayout episodesView;
    private LinearLayout membersView;
    private ScrollView chatScroll;
    private LinearLayout chatList;
    private EditText chatInput;

    private String currentUrl = "";
    private Map<String, String> currentHeaders = new HashMap<>();
    private String currentTitle = "";
    private String currentEpName = "";
    private int currentEpIndex = -1;
    private List<String> episodeNames = new ArrayList<>();
    private boolean gotState;
    private boolean hostGone;
    private boolean seeking;
    private boolean resolving;
    private int loadToken;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            handler.postDelayed(this, 500);
        }
    };

    private final Runnable syncLoop = new Runnable() {
        @Override
        public void run() {
            if (host && session != null && session.isConnected()) session.broadcastSync(currentState());
            handler.postDelayed(this, SYNC_INTERVAL_MS);
        }
    };

    /** 全屏控制浮层自动隐藏；点按画面重新唤出。 */
    private final Runnable hideControls = () -> {
        if (fullscreen) controlsView.setVisibility(View.GONE);
    };

    private final Runnable waitingTimeout = () -> {
        if (!host && !gotState) showStatus(getString(R.string.watch_room_maybe_empty), true);
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_watch_room);
        // 布局用基线 token 色，bindTheme 改写到当前自定义主题；本页不走
        // BaseActivity，须自己 bind。视频面（黑底/弹幕）不跟主题。
        ThemeController.bindTheme(findViewById(R.id.watchRoot));
        host = getIntent().getBooleanExtra(EXTRA_HOST, false);
        roomCode = getIntent().getStringExtra(EXTRA_CODE);
        if (roomCode == null) roomCode = "";
        password = getIntent().getStringExtra(EXTRA_PASSWORD);
        if (password == null) password = "";
        String nickname = getIntent().getStringExtra(EXTRA_NICKNAME);
        String paramsJson = getIntent().getStringExtra(EXTRA_PARAMS);
        if (paramsJson != null) params = paramsFromJson(paramsJson);

        bindViews();
        applyLayout();
        appendChat("", getString(R.string.watch_chat_empty_hint), true);
        buildPlayer();
        session = new WatchSession(this, host, roomCode, nickname, password);
        if (host) {
            currentTitle = params.title;
            currentEpName = params.epName;
            currentEpIndex = params.epIndex;
            episodeNames = new ArrayList<>(params.episodeNames);
            renderTitle();
            renderEpisodes();
            loadStream(params.url, params.headers, params.pos, true);
        } else {
            renderTitle();
            showStatus(getString(R.string.watch_connecting), true);
            seekBar.setEnabled(false);
        }
        session.start();
        handler.postDelayed(ticker, 500);
        if (host) handler.postDelayed(syncLoop, SYNC_INTERVAL_MS);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (fullscreen) toggleFullscreen();
                else confirmExit();
            }
        });
    }

    private void bindViews() {
        rootView = findViewById(R.id.watchRoot);
        controlsView = findViewById(R.id.watchControls);
        topBar = findViewById(R.id.watchTopBar);
        titleView = findViewById(R.id.watchTitle);
        subTitleView = findViewById(R.id.watchSubTitle);
        playerFrame = findViewById(R.id.watchPlayerFrame);
        episodesScroll = findViewById(R.id.watchEpisodesScroll);
        membersScroll = findViewById(R.id.watchMembersScroll);
        inputRow = findViewById(R.id.watchInputRow);
        fullscreenButton = findViewById(R.id.watchFullscreen);
        membersCountView = findViewById(R.id.watchMembersCount);
        statusView = findViewById(R.id.watchStatus);
        playerView = findViewById(R.id.watchPlayerView);
        danmakuView = findViewById(R.id.watchDanmaku);
        loadingView = findViewById(R.id.watchLoading);
        errorView = findViewById(R.id.watchError);
        errorText = findViewById(R.id.watchErrorText);
        playPauseButton = findViewById(R.id.watchPlayPause);
        positionView = findViewById(R.id.watchPosition);
        durationView = findViewById(R.id.watchDuration);
        seekBar = findViewById(R.id.watchSeek);
        episodesView = findViewById(R.id.watchEpisodes);
        membersView = findViewById(R.id.watchMembers);
        chatScroll = findViewById(R.id.watchChatScroll);
        chatList = findViewById(R.id.watchChatList);
        chatInput = findViewById(R.id.watchChatInput);

        findViewById(R.id.watchCopy).setOnClickListener(v -> copyCode());
        findViewById(R.id.watchShare).setOnClickListener(v -> shareRoom());
        findViewById(R.id.watchExit).setOnClickListener(v -> confirmExit());
        findViewById(R.id.watchRetry).setOnClickListener(v -> {
            errorView.setVisibility(View.GONE);
            if (!TextUtils.isEmpty(currentUrl)) loadStream(currentUrl, currentHeaders, player == null ? 0 : player.getCurrentPosition(), true);
        });
        playPauseButton.setOnClickListener(v -> {
            togglePlayPause();
            scheduleControlsHide();
        });
        // 全屏时点按画面显隐控制浮层；非全屏点按无动作（原行为不变）。
        View.OnClickListener playerTap = v -> toggleControlsOverlay();
        playerFrame.setOnClickListener(playerTap);
        playerView.setOnClickListener(playerTap);
        seekBar.setMax(1000);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                seeking = true;
                handler.removeCallbacks(hideControls);
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                seeking = false;
                if (player == null || (!host && !hostGone)) return;
                long duration = player.getDuration();
                if (duration <= 0) return;
                long target = duration * bar.getProgress() / 1000;
                player.seekTo(target);
                if (host) session.broadcastSeek(target);
                scheduleControlsHide();
            }
        });
        applyThemedSurfaces();
        fullscreenButton.setOnClickListener(v -> toggleFullscreen());
        if (Util.isLeanback()) fullscreenButton.setVisibility(View.GONE);
        findViewById(R.id.watchSend).setOnClickListener(v -> sendChat());
        chatInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendChat();
                return true;
            }
            return false;
        });
    }

    private void buildPlayer() {
        httpFactory = new DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(15_000);
        DefaultDataSource.Factory dataFactory = new DefaultDataSource.Factory(this, httpFactory);
        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(dataFactory))
                .build();
        playerView.setPlayer(player);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                loadingView.setVisibility(state == Player.STATE_BUFFERING ? View.VISIBLE : View.GONE);
                if (state == Player.STATE_READY) errorView.setVisibility(View.GONE);
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                playPauseButton.setText(isPlaying ? "⏸" : "▶");
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                loadingView.setVisibility(View.GONE);
                errorText.setText(R.string.watch_play_failed);
                errorView.setVisibility(View.VISIBLE);
            }
        });
    }

    private void loadStream(String url, Map<String, String> headers, long pos, boolean play) {
        if (TextUtils.isEmpty(url) || player == null) return;
        currentUrl = url;
        currentHeaders = headers == null ? new HashMap<>() : new HashMap<>(headers);
        Map<String, String> requestHeaders = new HashMap<>(currentHeaders);
        String userAgent = null;
        for (Map.Entry<String, String> entry : currentHeaders.entrySet()) {
            if ("User-Agent".equalsIgnoreCase(entry.getKey())) userAgent = entry.getValue();
        }
        if (userAgent != null) {
            httpFactory.setUserAgent(userAgent);
            requestHeaders.keySet().removeIf(key -> "User-Agent".equalsIgnoreCase(key));
        }
        httpFactory.setDefaultRequestProperties(requestHeaders);
        errorView.setVisibility(View.GONE);
        loadingView.setVisibility(View.VISIBLE);
        player.setMediaItem(MediaItem.fromUri(url), Math.max(0, pos));
        player.prepare();
        player.setPlayWhenReady(play);
    }

    private WatchSession.RemoteState currentState() {
        WatchSession.RemoteState state = new WatchSession.RemoteState();
        state.url = currentUrl;
        state.title = currentTitle;
        state.epName = currentEpName;
        state.epIndex = currentEpIndex;
        state.pos = player == null ? 0 : Math.max(0, player.getCurrentPosition());
        state.playing = player != null && player.getPlayWhenReady();
        state.headers = currentHeaders;
        state.episodes = episodeNames;
        return state;
    }

    private void togglePlayPause() {
        if (player == null) return;
        if (!host && !hostGone) {
            Notify.show(R.string.watch_guest_readonly);
            return;
        }
        if (player.getPlayWhenReady()) {
            player.pause();
            if (host) session.broadcastPause(player.getCurrentPosition());
        } else {
            player.play();
            if (host) session.broadcastResume(player.getCurrentPosition());
        }
    }

    private void updateProgress() {
        if (player == null) return;
        long pos = Math.max(0, player.getCurrentPosition());
        long duration = player.getDuration();
        positionView.setText(formatTime(pos));
        durationView.setText(formatTime(Math.max(0, duration)));
        if (!seeking && duration > 0) seekBar.setProgress((int) (pos * 1000 / duration));
    }

    private static String formatTime(long ms) {
        long totalSec = ms / 1000;
        long h = totalSec / 3600;
        long m = (totalSec % 3600) / 60;
        long s = totalSec % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, s)
                : String.format(Locale.US, "%02d:%02d", m, s);
    }

    // ---- UI 渲染 ----


    /**
     * 胶囊底（上游 shape_watch_* 几何）：常态 fill，聚焦/按下加 2dp 描边。
     * 颜色走主题 token 且与字色成对，selector drawable 静态色不跟自定义
     * 主题（ThemeBinder 跳过状态 selector），故这里代码生成。
     */
    private StateListDrawable pillBackground(int fill, int focusStroke, int radiusDp) {
        float density = getResources().getDisplayMetrics().density;
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(fill);
        focused.setCornerRadius(radiusDp * density);
        focused.setStroke(Math.max(1, Math.round(2 * density)), focusStroke);
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(fill);
        normal.setCornerRadius(radiusDp * density);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[]{}, normal);
        return states;
    }

    /** 房间页按钮/卡片/输入框底字成对走主题 token（几何照上游胶囊）。 */
    private void applyThemedSurfaces() {
        ThemeTokens tokens = ThemeController.current();
        int tonalFill = tokens.colorSurfaceContainerHigh();
        for (int id : new int[]{R.id.watchCopy, R.id.watchShare, R.id.watchFullscreen}) {
            TextView button = findViewById(id);
            button.setBackground(pillBackground(tonalFill, tokens.colorFocus(), 20));
            button.setTextColor(tokens.colorOnSurface());
        }
        TextView exit = findViewById(R.id.watchExit);
        exit.setBackground(pillBackground(tokens.colorErrorContainer(), tokens.colorError(), 20));
        exit.setTextColor(tokens.colorOnErrorContainer());
        for (int id : new int[]{R.id.watchRetry, R.id.watchSend, R.id.watchPlayPause}) {
            TextView button = findViewById(id);
            button.setBackground(pillBackground(tokens.colorPrimary(), tokens.colorOnPrimary(), 22));
            button.setTextColor(tokens.colorOnPrimary());
        }
        GradientDrawable card = new GradientDrawable();
        card.setColor(tokens.colorSurfaceContainer());
        card.setCornerRadius(16 * getResources().getDisplayMetrics().density);
        chatScroll.setBackground(card);
        chatInput.setBackground(pillBackground(
                tokens.colorSurfaceContainerHighest(), tokens.colorPrimary(), 20));
        chatInput.setTextColor(tokens.colorOnSurface());
        chatInput.setHintTextColor(tokens.colorOnSurfaceVariant());
        seekBar.setProgressTintList(android.content.res.ColorStateList.valueOf(tokens.colorPrimary()));
        seekBar.setThumbTintList(android.content.res.ColorStateList.valueOf(tokens.colorPrimary()));
        loadingView.setIndeterminateTintList(
                android.content.res.ColorStateList.valueOf(tokens.colorPrimary()));
        errorText.setTextColor(Color.WHITE); // 叠在视频黑面上，不跟主题
    }

    private void renderTitle() {
        titleView.setText(getString(R.string.watch_room, roomCode));
        StringBuilder builder = new StringBuilder();
        if (!TextUtils.isEmpty(currentTitle)) builder.append(currentTitle);
        if (!TextUtils.isEmpty(currentEpName)) {
            if (builder.length() > 0) builder.append(" · ");
            builder.append(currentEpName);
        }
        subTitleView.setText(builder.toString());
        subTitleView.setVisibility(!fullscreen && builder.length() > 0 ? View.VISIBLE : View.GONE);
    }

    /** 竖屏播放区固定 16:9 不留大黑边；横屏/全屏占满剩余高度，全屏隐藏房间其它区。 */
    private void applyLayout() {
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        int chrome = fullscreen ? View.GONE : View.VISIBLE;
        topBar.setVisibility(chrome);
        episodesScroll.setVisibility(chrome);
        membersScroll.setVisibility(chrome);
        chatScroll.setVisibility(chrome);
        inputRow.setVisibility(chrome);
        statusView.setVisibility(!fullscreen && statusWanted ? View.VISIBLE : View.GONE);
        if (fullscreen) subTitleView.setVisibility(View.GONE);
        else renderTitleVisibilityOnly();
        // 全屏根底纯黑（视频 fit 的黑边与画面一体），退出恢复主题 surface。
        rootView.setBackgroundColor(fullscreen ? Color.BLACK : ThemeController.current().colorSurface());
        applyControlsPlacement();
        LinearLayout.LayoutParams playerParams = (LinearLayout.LayoutParams) playerFrame.getLayoutParams();
        if (fullscreen || landscape) {
            playerParams.height = 0;
            playerParams.weight = landscape && !fullscreen ? 2 : 1;
        } else {
            playerParams.height = getResources().getDisplayMetrics().widthPixels * 9 / 16;
            playerParams.weight = 0;
        }
        playerFrame.setLayoutParams(playerParams);
    }

    private void renderTitleVisibilityOnly() {
        subTitleView.setVisibility(subTitleView.getText().length() > 0 ? View.VISIBLE : View.GONE);
    }

    /**
     * 控制行归属：非全屏是根布局里播放框下方的普通行（原样）；全屏移进
     * 播放框做底部半透明浮层，播放框才占满整屏——此前控制行留在根布局
     * 占高、底下垫 surface 白底，画面被压在上方不算真全屏。
     * 只在父容器变化时改样式/显隐，横屏翻转的 onConfigurationChanged
     * 重跑 applyLayout 不会把已自动隐藏的浮层顶回来。
     */
    private void applyControlsPlacement() {
        if (fullscreen) {
            if (controlsView.getParent() == playerFrame) return;
            rootView.removeView(controlsView);
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM);
            ((FrameLayout) playerFrame).addView(controlsView, params);
            styleControlsOverlay(true);
            controlsView.setVisibility(View.VISIBLE);
            scheduleControlsHide();
        } else {
            handler.removeCallbacks(hideControls);
            if (controlsView.getParent() == rootView) return;
            ((FrameLayout) playerFrame).removeView(controlsView);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rootView.addView(controlsView, rootView.indexOfChild(playerFrame) + 1, params);
            styleControlsOverlay(false);
            controlsView.setVisibility(View.VISIBLE);
        }
    }

    /** 浮层态：黑渐变 scrim + 白字（叠视频面）；普通态恢复主题 token 底字成对。 */
    private void styleControlsOverlay(boolean overlay) {
        float density = getResources().getDisplayMetrics().density;
        if (overlay) {
            controlsView.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{Color.TRANSPARENT, Color.argb(166, 0, 0, 0)}));
            controlsView.setPadding(Math.round(12 * density), Math.round(24 * density),
                    Math.round(12 * density), Math.round(16 * density));
            positionView.setTextColor(Color.WHITE);
            durationView.setTextColor(Color.WHITE);
            seekBar.setProgressTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
            seekBar.setThumbTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
            fullscreenButton.setBackground(pillBackground(Color.argb(89, 0, 0, 0), Color.WHITE, 20));
            fullscreenButton.setTextColor(Color.WHITE);
        } else {
            controlsView.setBackground(null);
            controlsView.setPadding(Math.round(12 * density), Math.round(8 * density),
                    Math.round(12 * density), Math.round(4 * density));
            ThemeTokens tokens = ThemeController.current();
            positionView.setTextColor(tokens.colorOnSurfaceVariant());
            durationView.setTextColor(tokens.colorOnSurfaceVariant());
            applyThemedSurfaces();
        }
    }

    private void scheduleControlsHide() {
        handler.removeCallbacks(hideControls);
        if (fullscreen) handler.postDelayed(hideControls, 3_000);
    }

    private void toggleControlsOverlay() {
        if (!fullscreen) return;
        if (controlsView.getVisibility() == View.VISIBLE) {
            handler.removeCallbacks(hideControls);
            controlsView.setVisibility(View.GONE);
        } else {
            controlsView.setVisibility(View.VISIBLE);
            scheduleControlsHide();
        }
    }

    /**
     * 全屏窗口边到边：关 decorFitsSystemWindows + cutout ALWAYS，内容才占满
     * 整屏。此前只藏系统栏 + SHORT_EDGES，内容仍被左侧 cutout/导航栏 inset
     * 顶偏（左侧露白条、左右黑边不对称、画面不居中）。退出全部恢复。
     */
    private void applyFullscreenWindow(boolean enter) {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), !enter);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams attrs = getWindow().getAttributes();
            if (!enter) {
                attrs.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT;
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                attrs.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            } else {
                attrs.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
            getWindow().setAttributes(attrs);
        }
        if (enter) {
            // 万一系统仍留 inset 区，底色纯黑与视频黑边一体，不露白条。
            if (savedStatusBarColor == Integer.MIN_VALUE) {
                savedStatusBarColor = getWindow().getStatusBarColor();
                savedNavigationBarColor = getWindow().getNavigationBarColor();
            }
            getWindow().setStatusBarColor(Color.BLACK);
            getWindow().setNavigationBarColor(Color.BLACK);
            Util.hideSystemUI(this);
        } else {
            // Restore the pre-fullscreen bar colours; leaving them
            // black kept a black status bar over the light room UI.
            if (savedStatusBarColor != Integer.MIN_VALUE) {
                getWindow().setStatusBarColor(savedStatusBarColor);
                getWindow().setNavigationBarColor(savedNavigationBarColor);
                savedStatusBarColor = Integer.MIN_VALUE;
                savedNavigationBarColor = Integer.MIN_VALUE;
            } else {
                int surface = ThemeController.current().colorSurface();
                getWindow().setStatusBarColor(surface);
                getWindow().setNavigationBarColor(surface);
            }
            Util.showSystemUI(this);
        }
    }

    private void toggleFullscreen() {
        if (Util.isLeanback()) return;
        fullscreen = !fullscreen;
        if (fullscreen) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            applyFullscreenWindow(true);
            fullscreenButton.setText(R.string.watch_exit_fullscreen);
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            applyFullscreenWindow(false);
            fullscreenButton.setText(R.string.watch_fullscreen);
        }
        applyLayout();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // 旋转/瞬态系统栏后重藏，避免 inset 回来把画面顶偏。
        if (fullscreen && hasFocus) Util.hideSystemUI(this);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (fullscreen) applyFullscreenWindow(true);
        applyLayout();
    }

    private void renderEpisodes() {
        episodesView.removeAllViews();
        int limit = Math.min(episodeNames.size(), 500);
        for (int i = 0; i < limit; i++) {
            final int index = i;
            TextView chip = new TextView(this);
            chip.setText(episodeNames.get(i));
            chip.setTextSize(13);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setFocusable(true);
            chip.setClickable(true);
            ThemeTokens tokens = ThemeController.current();
            boolean selected = index == currentEpIndex;
            chip.setBackground(pillBackground(
                    selected ? tokens.colorPrimary() : tokens.colorSurfaceContainerHigh(),
                    selected ? tokens.colorOnPrimary() : tokens.colorFocus(), 12));
            chip.setTextColor(selected ? tokens.colorOnPrimary() : tokens.colorOnSurface());
            int padH = (int) (14 * getResources().getDisplayMetrics().density);
            int padV = (int) (9 * getResources().getDisplayMetrics().density);
            chip.setPadding(padH, padV, padH, padV);
            LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            chipParams.setMarginEnd((int) (8 * getResources().getDisplayMetrics().density));
            chip.setLayoutParams(chipParams);
            chip.setOnClickListener(v -> onEpisodeClick(index));
            episodesView.addView(chip);
        }
    }

    private void onEpisodeClick(int index) {
        if (!host) {
            Notify.show(R.string.watch_guest_readonly);
            return;
        }
        if (resolving || index == currentEpIndex) return;
        if (index < 0 || index >= params.episodeUrls.size() || TextUtils.isEmpty(params.siteKey)) {
            Notify.show(R.string.watch_resolve_failed);
            return;
        }
        resolving = true;
        showStatus(getString(R.string.watch_resolving), true);
        int token = ++loadToken;
        String rawUrl = params.episodeUrls.get(index);
        Task.executor().submit(() -> {
            String url = "";
            Map<String, String> headers = new HashMap<>();
            try {
                Result result = SiteApi.playerContent(params.siteKey, params.flag, rawUrl);
                if (result != null) {
                    url = result.getRealUrl();
                    if (result.getHeader() != null) headers = result.getHeader();
                }
            } catch (Exception ignored) {
            }
            String resolvedUrl = url;
            Map<String, String> resolvedHeaders = headers;
            App.post(() -> {
                resolving = false;
                if (isFinishing() || isDestroyed() || token != loadToken) return;
                if (TextUtils.isEmpty(resolvedUrl)) {
                    showStatus(getString(R.string.watch_resolve_failed), true);
                    return;
                }
                currentEpIndex = index;
                currentEpName = index < episodeNames.size() ? episodeNames.get(index) : "";
                renderTitle();
                renderEpisodes();
                loadStream(resolvedUrl, resolvedHeaders, 0, true);
                hideStatus();
                session.broadcastPlay(currentState());
            });
        });
    }

    private void renderMembers(List<WatchSession.Member> members) {
        membersCountView.setText(getString(R.string.watch_members, members.size()));
        membersView.removeAllViews();
        for (WatchSession.Member member : members) {
            TextView chip = new TextView(this);
            String label = (TextUtils.isEmpty(member.name) ? "观众" : member.name)
                    + (member.host ? "（" + getString(R.string.watch_host) + "）" : "");
            chip.setText(label);
            ThemeTokens tokens = ThemeController.current();
            chip.setTextColor(member.host ? tokens.colorOnPrimaryContainer() : tokens.colorOnSurfaceVariant());
            chip.setTextSize(12);
            chip.setBackground(pillBackground(
                    member.host ? tokens.colorPrimaryContainer() : tokens.colorSurfaceContainerHigh(),
                    tokens.colorOutlineVariant(), 20));
            float density = getResources().getDisplayMetrics().density;
            chip.setPadding((int) (12 * density), (int) (6 * density), (int) (12 * density), (int) (6 * density));
            LinearLayout.LayoutParams memberParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            memberParams.setMarginEnd((int) (8 * density));
            chip.setLayoutParams(memberParams);
            membersView.addView(chip);
        }
    }

    private void appendChat(String name, String text, boolean system) {
        TextView line = new TextView(this);
        line.setText(system ? text : name + "：" + text);
        ThemeTokens tokens = ThemeController.current();
        line.setTextColor(system ? tokens.colorOnSurfaceVariant() : tokens.colorOnSurface());
        line.setTextSize(13);
        line.setPadding(0, 2, 0, 2);
        chatList.addView(line);
        while (chatList.getChildCount() > 200) chatList.removeViewAt(0);
        chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void sendChat() {
        String text = chatInput.getText() == null ? "" : chatInput.getText().toString().trim();
        if (text.isEmpty()) return;
        chatInput.setText("");
        session.sendChat(text);
        appendChat(session.getNickname(), text, false);
        danmakuView.shoot(session.getNickname() + "：" + text);
    }

    private void showStatus(String text, boolean sticky) {
        statusView.setText(text);
        statusWanted = true;
        statusView.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        if (!sticky) handler.postDelayed(this::hideStatus, 3_000);
    }

    private void hideStatus() {
        statusWanted = false;
        statusView.setVisibility(View.GONE);
    }

    private void copyCode() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("watch", roomCode));
        Notify.show(R.string.watch_copied);
    }

    private void shareRoom() {
        String pwdPart = TextUtils.isEmpty(password) ? "" : getString(R.string.watch_share_pwd, password);
        String text = getString(R.string.watch_share_text,
                TextUtils.isEmpty(currentTitle) ? getString(R.string.watch_title) : currentTitle,
                roomCode, pwdPart);
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(intent, getString(R.string.watch_share)));
    }

    private void confirmExit() {
        if (!host) {
            finish();
            return;
        }
        new WebHtvAlertDialogBuilder(this)
                .setMessage(R.string.watch_exit_confirm)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> finish())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- WatchSession.Listener ----

    @Override
    public void onConnected() {
        showStatus(getString(R.string.watch_connected), false);
        if (host) {
            session.publishState(currentState());
        } else if (!gotState) {
            showStatus(getString(R.string.watch_waiting_host), true);
            handler.removeCallbacks(waitingTimeout);
            handler.postDelayed(waitingTimeout, 10_000);
        }
    }

    @Override
    public void onConnectionLost(boolean reconnecting) {
        if (reconnecting) showStatus(getString(R.string.watch_reconnecting), true);
    }

    @Override
    public void onMembersChanged(List<WatchSession.Member> members) {
        renderMembers(members);
    }

    @Override
    public void onChat(String name, String text) {
        appendChat(name, text, false);
        danmakuView.shoot(name + "：" + text);
    }

    @Override
    public void onSystem(String kind, String name) {
        if ("join".equals(kind)) appendChat("", getString(R.string.watch_join_system, name), true);
        else if ("bye".equals(kind)) appendChat("", getString(R.string.watch_bye_system, name), true);
    }

    @Override
    public void onRemoteState(WatchSession.RemoteState state) {
        if (host) return;
        gotState = true;
        handler.removeCallbacks(waitingTimeout);
        hideStatus();
        boolean urlChanged = !TextUtils.equals(state.url, currentUrl);
        currentTitle = state.title;
        currentEpName = state.epName;
        currentEpIndex = state.epIndex;
        if (!state.episodes.isEmpty()) episodeNames = state.episodes;
        renderTitle();
        renderEpisodes();
        if (urlChanged && !TextUtils.isEmpty(state.url)) {
            loadStream(state.url, state.headers, adjustedPos(state), state.playing);
        } else {
            applySync(state);
        }
    }

    @Override
    public void onRemoteSync(WatchSession.RemoteState state) {
        if (host) return;
        if (!TextUtils.equals(state.url, currentUrl) && !TextUtils.isEmpty(state.url)) {
            onRemoteState(state);
            return;
        }
        applySync(state);
    }

    private void applySync(WatchSession.RemoteState state) {
        if (player == null || TextUtils.isEmpty(currentUrl)) return;
        long target = adjustedPos(state);
        long current = player.getCurrentPosition();
        if (Math.abs(target - current) > CORRECT_THRESHOLD_MS) player.seekTo(target);
        if (state.playing && !player.getPlayWhenReady()) player.play();
        if (!state.playing && player.getPlayWhenReady()) player.pause();
    }

    /** 房主位置 + 传输耗时粗估（时钟偏差时钳制在 0~3 秒）。 */
    private long adjustedPos(WatchSession.RemoteState state) {
        long pos = Math.max(0, state.pos);
        if (state.playing && state.ts > 0) {
            long elapsed = System.currentTimeMillis() - state.ts;
            if (elapsed > 0) pos += Math.min(elapsed, 3_000);
        }
        return pos;
    }

    @Override
    public void onRemotePause(long pos) {
        if (player == null) return;
        if (Math.abs(pos - player.getCurrentPosition()) > CORRECT_THRESHOLD_MS) player.seekTo(pos);
        player.pause();
    }

    @Override
    public void onRemoteResume(long pos) {
        if (player == null) return;
        if (Math.abs(pos - player.getCurrentPosition()) > CORRECT_THRESHOLD_MS) player.seekTo(pos);
        player.play();
    }

    @Override
    public void onRemoteSeek(long pos) {
        if (player != null) player.seekTo(pos);
    }

    @Override
    public void onNeedState() {
        if (!host || session == null || !session.isConnected()) return;
        session.publishState(currentState());
        session.broadcastSync(currentState());
    }

    @Override
    public void onPasswordRejected() {
        Notify.show(R.string.watch_password_wrong);
        finish();
    }

    @Override
    public void onHostLeft() {
        hostGone = true;
        showStatus(getString(R.string.watch_host_left), true);
        playPauseButton.setEnabled(true);
        seekBar.setEnabled(true);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(ticker);
        handler.removeCallbacks(syncLoop);
        handler.removeCallbacks(waitingTimeout);
        handler.removeCallbacks(hideControls);
        if (session != null) session.leave();
        if (player != null) {
            playerView.setPlayer(null);
            player.release();
            player = null;
        }
        super.onDestroy();
    }

    // ---- 建房参数 JSON ----

    private static String paramsToJson(CreateParams params) {
        JsonObject json = new JsonObject();
        json.addProperty("title", params.title);
        json.addProperty("epName", params.epName);
        json.addProperty("epIndex", params.epIndex);
        json.addProperty("url", params.url);
        json.addProperty("pos", params.pos);
        json.addProperty("siteKey", params.siteKey);
        json.addProperty("flag", params.flag);
        JsonObject headers = new JsonObject();
        for (Map.Entry<String, String> entry : params.headers.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) headers.addProperty(entry.getKey(), entry.getValue());
        }
        json.add("headers", headers);
        JsonArray names = new JsonArray();
        for (String name : params.episodeNames) names.add(name == null ? "" : name);
        json.add("episodeNames", names);
        JsonArray urls = new JsonArray();
        for (String url : params.episodeUrls) urls.add(url == null ? "" : url);
        json.add("episodeUrls", urls);
        return json.toString();
    }

    private static CreateParams paramsFromJson(String text) {
        CreateParams params = new CreateParams();
        try {
            JsonObject json = JsonParser.parseString(text).getAsJsonObject();
            params.title = optString(json, "title");
            params.epName = optString(json, "epName");
            params.epIndex = (int) optLong(json, "epIndex", -1);
            params.url = optString(json, "url");
            params.pos = optLong(json, "pos", 0);
            params.siteKey = optString(json, "siteKey");
            params.flag = optString(json, "flag");
            JsonElement headers = json.get("headers");
            if (headers != null && headers.isJsonObject()) {
                for (Map.Entry<String, JsonElement> entry : headers.getAsJsonObject().entrySet()) {
                    if (entry.getValue().isJsonPrimitive()) params.headers.put(entry.getKey(), entry.getValue().getAsString());
                }
            }
            params.episodeNames = optStringList(json, "episodeNames");
            params.episodeUrls = optStringList(json, "episodeUrls");
        } catch (Exception ignored) {
        }
        return params;
    }

    private static String optString(JsonObject json, String key) {
        JsonElement element = json.get(key);
        return element != null && element.isJsonPrimitive() ? element.getAsString() : "";
    }

    private static long optLong(JsonObject json, String key, long fallback) {
        JsonElement element = json.get(key);
        try {
            return element != null && element.isJsonPrimitive() ? element.getAsLong() : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    private static List<String> optStringList(JsonObject json, String key) {
        List<String> list = new ArrayList<>();
        JsonElement element = json.get(key);
        if (element != null && element.isJsonArray()) {
            for (JsonElement item : element.getAsJsonArray()) {
                if (item.isJsonPrimitive()) list.add(item.getAsString());
            }
        }
        return list;
    }
}
