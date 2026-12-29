package com.coda.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Coda TV 1080p native TV interface:
 *  - Built-in D-pad Virtual Keyboard + Live Pinyin Autocomplete (no broken TV IME needed!)
 *  - Multi-Platform QR Login Center (NetEase + QQ Music QQ/WeChat QR + Qishui Music QR) with live polling heartbeat
 *  - Cover Flow, Explore, Original-First Multi-Platform Search, Playlist Cover-Color Detail
 *  - Full-Screen Fluid Album-Color Background + Word-by-Word Karaoke Lyrics + Hot Comments + Queue
 */
final class CodaTvView extends View {
    interface Host {
        void onSelectExploreCategory(String category);
        void onOpenPlaylist(Models.Playlist playlist);
        void onOpenQqLikedPlaylist();
        void onOpenQqGuessYouLike();
        void onOpenQishuiModeFeed(Models.QishuiFeedMode mode);
        void onRefreshPlaylistDetail(Models.Playlist playlist);
        void onOpenDailyRecommend();
        void onStartPersonalFm();
        void onOpenHotSoaring();
        void onRequestSystemKeyboardSearch(String currentInput);
        void onRequestVoiceSearch();
        void onQuerySuggestions(String input);
        void onExecuteSearch(String query, Models.Platform filter);
        void onPlayTrack(List<Models.Track> queue, int index);
        void onTogglePlayPause();
        void onPrevTrack();
        void onNextTrack();
        void onSeekBy(long deltaMs);
        void onSeekTo(long positionMs);
        void onToggleLikeCurrent();
        void onTogglePlayMode();
        void onRequestSourcePicker();
        void onSelectStreamOverride(Models.ResolvedStream stream);
        void onRequestLoginChannel(Models.LoginChannel channel);
        void onCancelLoginPolling();
        void onLogoutChannel(Models.LoginChannel channel);
        void onRefreshUserPlaylists();
        void onRefreshHomeDiscovery();
        void onPickLocalAudio();
        void onCycleStartupPage();
        void onToggleBootAutoStart();
        void onCycleSourceMode();
        void onCycleQuality();
        void onToggleAmll();
        void onRequestCustomSourceInput();
        void onSelectCustomSourceSlot(int slotIdx);
        void onEditCustomSourceSlot(int slotIdx);
        void onTestCustomSourceSlot(int slotIdx);
        void onRequestKuwoCookieInput();
        void onCheckForUpdates(boolean userInitiated);
        void onStartUpdateDownload();
        void onCancelUpdateDownload();
        void onRequestExit();
        Bitmap lookupBitmap(String url);
        boolean isTrackLiked(Models.Track track);
    }

    private static final float W = 1920f;
    private static final float H = 1080f;

    static final int NAV_ACCOUNT = 0;
    static final int NAV_HOME = 1;
    static final int NAV_COVERFLOW = 2;   // 放在推荐的下面
    static final int NAV_EXPLORE = 3;
    static final int NAV_SEARCH = 4;
    static final int NAV_LIKED = 5;
    static final int NAV_STATS = 6;       // 听歌时长统计与网易云打卡同步
    static final int NAV_MY_LIBRARY = 7;  // 歌单与本地
    static final int NAV_SETTINGS = 8;
    private static final int SIDEBAR_COUNT = 9;

    private static final String[] HOME_PL_TABS = new String[]{
        "全部推荐", "网易云", "QQ音乐", "汽水音乐"
    };

    private static final String[] EXPLORE_CATS = new String[]{
        "热榜", "全部", "华语", "欧美", "日语", "流行", "说唱", "摇滚", "民谣", "轻音乐"
    };
    private static final Models.Platform[] SEARCH_FILTERS = new Models.Platform[]{
        null, Models.Platform.QQ, Models.Platform.NETEASE, Models.Platform.KUGOU, Models.Platform.KUWO
    };
    private static final String[] SEARCH_FILTER_LABELS = new String[]{
        "全网原版聚合", "QQ音乐", "网易云", "酷狗", "酷我"
    };
    private static final Models.SearchSuggestion[] DEFAULT_HOT_SUGGESTIONS = new Models.SearchSuggestion[]{
        new Models.SearchSuggestion("晴天", "周杰伦 · 叶惠美", "晴天 周杰伦", "原唱热搜"),
        new Models.SearchSuggestion("孤勇者", "陈奕迅", "孤勇者 陈奕迅", "原唱热搜"),
        new Models.SearchSuggestion("奇妙能力歌", "陈粒", "奇妙能力歌 陈粒", "原唱热搜"),
        new Models.SearchSuggestion("稻香", "周杰伦 · 魔杰座", "稻香 周杰伦", "原唱热搜"),
        new Models.SearchSuggestion("江南", "林俊杰", "江南 林俊杰", "原唱热搜"),
        new Models.SearchSuggestion("富士山下", "陈奕迅", "富士山下 陈奕迅", "原唱热搜"),
        new Models.SearchSuggestion("光年之外", "G.E.M. 邓紫棋", "光年之外 邓紫棋", "原唱热搜"),
        new Models.SearchSuggestion("普通朋友", "陶喆", "普通朋友 陶喆", "原唱热搜")
    };

    // 6 rows x 7 cols TV remote virtual keyboard
    private static final String[][] KB_KEYS = new String[][]{
        {"A", "B", "C", "D", "E", "F", "G"},
        {"H", "I", "J", "K", "L", "M", "N"},
        {"O", "P", "Q", "R", "S", "T", "U"},
        {"V", "W", "X", "Y", "Z", "0", "1"},
        {"2", "3", "4", "5", "6", "7", "8"},
        {"9", "空格", "退格", "清空", "语音搜歌", "搜索", "关闭"}
    };

    private enum FocusZone {
        SIDEBAR,
        CONTENT,
        MINI_BAR,
        NOW_PLAYING_CONTROLS,
        NOW_PLAYING_RIGHT
    }

    private enum ModalType {
        NONE,
        LOGIN_QR,
        SOURCE_PICKER,
        QUEUE_DRAWER,
        UPDATE_DIALOG,
        API_MANAGER,
        PARTICLE_SETTINGS,
        LOCK_SETTINGS
    }

    private final Host host;
    private final AudioEngine audio;
    private final MultiPlatformClient client;

    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBitmap = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF tmpRect = new RectF();
    private final RectF tmpRect2 = new RectF();
    private final Rect tmpSrcRect = new Rect();
    private final Path clipPath = new Path();
    private final Path rippleClipPath = new Path();
    private final Path orbitLensPath = new Path();
    private final float[] tmpMotion3 = new float[3];
    private final float[] tmpHsv = new float[3];
    private final LinearGradient browseBgShader = new LinearGradient(
        0, 0, W, H,
        Color.rgb(10, 13, 21),
        Color.rgb(13, 18, 30),
        Shader.TileMode.CLAMP
    );
    private final Typeface thinClockTypeface = Typeface.create("sans-serif-thin", Typeface.NORMAL);
    private static final String[] WEEKDAY_CN = {"", "周日", "周一", "周二", "周三", "周四", "周五", "周六"};

    // ---- v2.0.4 OLED Burn-In-Safe Lock-Screen Ambient Mode (Zero Bottom Particles!) ----
    private boolean ambientLockActive = false;
    private final MotionKit.Spring1D lockScreenSpring = new MotionKit.Spring1D(190f, 27.5f, 0.003f);
    private final MotionKit.Spring1D ambientLyricSpring = new MotionKit.Spring1D(155f, 22f, 0.002f);
    private String ambientLyricTrackId = "";
    private int lockSettingsIdx = 0;
    private long lastUserInputMs = SystemClock.uptimeMillis();
    private float ambientOrbitPhase = 0f;
    private int lastLockLyricIdx = -1;
    private long lockLyricSwitchMs = 0L;

    // ---- v1.9 Symmetrical Tidal Splash Engine State (Inward Ripples -> Morphing Island -> Outward Portal) ----
    private static final long SPLASH_INWARD_MS = 920L;
    private static final long SPLASH_HOLD_MS = 1360L;
    private static final long SPLASH_RIPPLE_MS = 1040L;
    private static final long SPLASH_TOTAL_MS = SPLASH_HOLD_MS + SPLASH_RIPPLE_MS;
    private long splashStartMs = -1L;
    private boolean splashDone = false;

    // Soundwave Sliders & Stats Pill
    private final MotionKit.Spring1D miniSliderExpandSpring = new MotionKit.Spring1D(320f, 24f, 0.004f);
    private final MotionKit.Spring1D npSliderExpandSpring = new MotionKit.Spring1D(320f, 24f, 0.004f);
    private final MotionKit.ElasticPill statsDayPill = new MotionKit.ElasticPill(340f, 22f);

    private boolean miniBarScrubbing = false;
    private boolean touchScrubbingMini = false;
    private boolean touchScrubbingNp = false;
    private float touchScrubFrac = 0f;
    private long lastScrubActionMs = 0L;

    // Smooth Long-Press Fast-Forward / Rewind Engine (Now Playing & Seekbar Hold)
    private static final long SINGLE_SEEK_STEP_MS = 3_000L;       // Gentler 3s fine tap step (was 8s!)
    private static final float HOLD_SEEK_MS_PER_SEC = 30_000f;    // Fast, responsive 30s/sec continuous glide!
    private static final long LONG_PRESS_THRESHOLD_MS = 300L;
    private int holdKeyCode = 0;
    private boolean holdDeferTapOnUp = false;
    private boolean longPressScrubActive = false;
    private boolean longPressOnMiniBar = false;
    private int longPressSeekDir = 0; // -1 = rewind, +1 = fast-forward
    private float longPressScrubMs = 0f;
    private long longPressReleaseAtMs = 0L;
    private long chorusHoldUntilMs = 0L;
    private boolean chorusPassedInHold = false;
    private boolean holdSnappedChorus = false;
    private final Runnable holdStartRunnable = this::beginLongPressScrub;

    // ---- v2.0.3 Bottom Ambient Rising/Falling White Particles (strict bottom-edge emergence, real-time 60fps) ----
    private static final int PARTICLE_COUNT = 220;
    private final float[] pX = new float[PARTICLE_COUNT];
    private final float[] pY = new float[PARTICLE_COUNT];
    private final float[] pVy = new float[PARTICLE_COUNT];
    private final float[] pBaseSpeed = new float[PARTICLE_COUNT];
    private final float[] pRadius = new float[PARTICLE_COUNT];
    private final float[] pPhase = new float[PARTICLE_COUNT];
    private final float[] pMaxRise = new float[PARTICLE_COUNT];
    private final float[] pAlphaMul = new float[PARTICLE_COUNT];
    private boolean particlesRising = false;
    private float bottomMistAlpha = 0f;
    private float particleFadeAlpha = 0f;
    private int particleSettingsIdx = 0;

    // ---- v1.8 OTA In-App Update State ----
    private String appVersionText = "1.8.0";
    private AppUpdater.UpdateInfo availableUpdate;
    private boolean updateChecking = false;
    private boolean updateDownloading = false;
    private boolean updateReadyToInstall = false;
    private long updateDlBytes = 0L;
    private long updateTotalBytes = 0L;
    private long updateSpeedBytes = 0L;
    private String updateStatusLine = "";
    private int updateDialogBtnIdx = 0;

    // Stats Page State (0=calendar 7 days, 1=quick action button)
    private int statsFocusArea = 0;
    private int statsDayIdx = 6; // default: today (index 6 of 7)

    private final MotionKit.ElasticPill sidebarFocusPill = new MotionKit.ElasticPill(300f, 18.5f);
    private final MotionKit.ElasticPill sidebarActivePill = new MotionKit.ElasticPill(275f, 25f);
    private final MotionKit.ElasticPill homePlTabPill = new MotionKit.ElasticPill(340f, 22f);
    private final MotionKit.ElasticPill exploreCatPill = new MotionKit.ElasticPill(340f, 22f);
    private final MotionKit.ElasticPill searchFilterPill = new MotionKit.ElasticPill(340f, 22f);
    private final MotionKit.ElasticPill likedSubPill = new MotionKit.ElasticPill(340f, 22f);
    private final MotionKit.ElasticPill myLibSubPill = new MotionKit.ElasticPill(340f, 22f);
    private final MotionKit.ElasticPill npRightTabPill = new MotionKit.ElasticPill(340f, 22f);
    private final MotionKit.ElasticPill loginTabPill = new MotionKit.ElasticPill(340f, 22f);

    private final MotionKit.FocusTracker focusTracker = new MotionKit.FocusTracker();
    private final MotionKit.Spring1D coverFlowSpring = new MotionKit.Spring1D(195f, 20f, 0.002f);
    // Critically damped weighty sheet spring (ζ ≈ 0.98, ~390ms, zero overshoot wobble)
    private final MotionKit.Spring1D npOpenSpring = new MotionKit.Spring1D(210f, 28.5f, 0.003f);
    private final MotionKit.Spring1D modalOpenSpring = new MotionKit.Spring1D(290f, 26f, 0.004f);
    private ModalType renderedModal = ModalType.NONE;

    private final MotionKit.ScrollRevealState homePlScrollMotion = new MotionKit.ScrollRevealState();
    private final MotionKit.ScrollRevealState exploreGridMotion = new MotionKit.ScrollRevealState();
    private final MotionKit.ScrollRevealState myLibGridMotion = new MotionKit.ScrollRevealState();
    private final MotionKit.ScrollRevealState detailTableMotion = new MotionKit.ScrollRevealState();
    private final MotionKit.ScrollRevealState searchTableMotion = new MotionKit.ScrollRevealState();
    private final MotionKit.ScrollRevealState likedTableMotion = new MotionKit.ScrollRevealState();
    private final MotionKit.ScrollRevealState myLibTableMotion = new MotionKit.ScrollRevealState();
    private final MotionKit.ScrollRevealState queueDrawerMotion = new MotionKit.ScrollRevealState();
    private final MotionKit.ScrollRevealState npQueueMotion = new MotionKit.ScrollRevealState();
    private final MotionKit.ScrollRevealState npCommentsMotion = new MotionKit.ScrollRevealState();

    private long pageEnterMs = 0L;
    private long detailEnterMs = 0L;
    private long npEnterStartMs = 0L;
    private long npRightSwitchMs = 0L;
    private long modalEnterMs = 0L;
    private long toastStartMs = 0L;
    private String pressedItemKey = "";
    private long pressStartMs = 0L;
    private long frameNowMs = SystemClock.uptimeMillis();

    private Bitmap codaIconBitmap;
    private Bitmap lanQrBitmap;
    private String lanUrlText = "";

    private ArtworkPalette.Colors targetPalette = ArtworkPalette.Colors.FALLBACK;
    private int curPrimary = ArtworkPalette.Colors.FALLBACK.primary;
    private int curSecondary = ArtworkPalette.Colors.FALLBACK.secondary;
    private int curAccent = ArtworkPalette.Colors.FALLBACK.accent;
    private int curDeep = ArtworkPalette.Colors.FALLBACK.deepBg;
    private float fluidPhase = 0f;
    private long lastFrameMs = SystemClock.uptimeMillis();

    private FocusZone focusZone = FocusZone.CONTENT;
    private int activeTab = NAV_HOME;
    private int sidebarFocus = NAV_HOME;
    private int miniBarFocus = 0;

    // Home (section 0=Hero 5 cards, 1=Platform tabs + refresh pill, 2=Playlist cards, 3=Recommended songs)
    private int homeSection = 0;
    private int homeHeroIdx = 0;
    private int homePlaylistTab = 0; // 0=全部推荐, 1=网易云, 2=QQ音乐, 3=汽水音乐
    private boolean homeRefreshFocused = false;
    private int homePlaylistIdx = 0;
    private int homePlaylistScroll = 0;
    private int homeSongIdx = 0;

    // Explore
    private int exploreFocusArea = 0;
    private int exploreCatIdx = 0;
    private int exploreGridIdx = 0;
    private int exploreScrollRow = 0;

    // Search + Built-in Virtual Keyboard + Live Pinyin Suggestions
    private boolean searchKeyboardOpen = true;
    private int searchKbFocusPanel = 0; // 0=keyboard grid, 1=suggestions list
    private int kbRow = 0;
    private int kbCol = 0;
    private int suggestIdx = 0;
    private String searchDraft = "";
    private List<Models.SearchSuggestion> liveSuggestions = new ArrayList<>();

    private int searchFocusArea = 0; // when results shown: 0=searchBar, 1=platformFilter, 2=results
    private int searchFilterIdx = 0;
    private int searchResultIdx = 0;
    private int searchScroll = 0;
    private String searchQuery = "";
    private boolean searching = false;

    // Cover Flow
    private int coverFlowIdx = 0;
    private float coverFlowAnimPos = 0f;

    // Liked / History
    private int likedFocusArea = 0;
    private int likedSubTab = 0;
    private int likedListIdx = 0;
    private int likedScroll = 0;

    // My Library (0=NetEase playlists, 1=QQ playlists, 2=Qishui playlists, 3=Local tracks, 4=Import)
    private int myLibFocusArea = 0;
    private int myLibSubTab = 0;
    private int myLibItemIdx = 0;
    private int myLibScroll = 0;

    // Settings
    private int settingsIdx = 0;

    // Playlist Detail
    private Models.Playlist detailPlaylist = null;
    private List<Models.Track> detailTracks = new ArrayList<>();
    private boolean detailLoading = false;
    private int detailFocusArea = 0;
    private int detailBtnIdx = 0;
    private int detailTrackIdx = 0;
    private int detailScroll = 0;

    // Full-Screen Now Playing (npRightPanel: 0=歌词, 1=热评, 2=队列)
    private boolean nowPlayingFullscreen = false;
    private int npControlFocus = 2;
    private int npRightPanel = 0;
    private int npRightFocusIdx = 0;
    private float lyricScrollY = 0f;
    private String lastLyricScrollTrackId = "";
    private int commentsScroll = 0;
    private int queueScroll = 0;

    // Multi-Platform Login Modal
    private ModalType modal = ModalType.NONE;
    private Models.LoginChannel activeLoginChannel = Models.LoginChannel.NETEASE;
    private Bitmap loginQrBitmap = null;
    private String loginQrStatus = "正在生成二维码...";
    private int loginPollCount = 0;
    private boolean loginScannedWaitingConfirm = false;

    // Source Picker Modal
    private List<Models.ResolvedStream> probedSources = new ArrayList<>();
    private boolean probingSources = false;
    private int sourcePickerIdx = 0;

    // Bottom Mini-Player Queue Drawer Modal
    private int queueDrawerIdx = 0;
    private int queueDrawerScroll = 0;

    // Data Snapshots
    private List<Models.Playlist> homePlaylists = new ArrayList<>();
    private List<Models.Playlist> qqHomePlaylists = new ArrayList<>();
    private List<Models.Playlist> qishuiHomePlaylists = new ArrayList<>();
    private List<Models.Playlist> toplists = new ArrayList<>();
    private List<Models.Track> homeNewSongs = new ArrayList<>();
    private boolean homeDiscoverySettled = false;
    private List<Models.Playlist> explorePlaylists = new ArrayList<>();
    private List<Models.Track> searchResults = new ArrayList<>();
    private List<Models.Playlist> userPlaylists = new ArrayList<>();
    private List<Models.Playlist> qqUserPlaylists = new ArrayList<>();
    private List<Models.Playlist> qishuiUserPlaylists = new ArrayList<>();
    private List<Models.Track> currentQueue = new ArrayList<>();
    private int currentQueueIdx = -1;
    private Models.Track pendingDisplayTrack = null;
    private final java.util.LinkedHashMap<String, Models.LyricBundle> lyricsByTrackId = new java.util.LinkedHashMap<>();
    private final java.util.LinkedHashMap<String, Models.ChorusInfo> chorusByTrackId = new java.util.LinkedHashMap<>();
    private long chorusSnapAtMs = 0L;
    private boolean touchSnappedChorus = false;
    private static final Models.LyricBundle LOADING_LYRICS = new Models.LyricBundle(Collections.emptyList(), "正在匹配逐字歌词...");
    private List<Models.CommentItem> currentComments = new ArrayList<>();
    private Models.PlayMode playMode = Models.PlayMode.SEQUENCE;

    private boolean neteaseLoggedIn = false;
    private String neteaseNickname = "";
    private boolean qqLoggedIn = false;
    private String qqNickname = "";
    private boolean qishuiLoggedIn = false;
    private String qishuiNickname = "";
    private boolean kugouLoggedIn = false;
    private String kugouNickname = "";
    private boolean kuwoLoggedIn = false;
    private String kuwoNickname = "";
    private int apiManagerIdx = 0;
    private String apiTestStatus = "";
    private String statusBanner = "欢迎使用 听屿 lsleon";
    private String toastText = "";
    private long toastUntilMs = 0;

    private float viewScaleX = 1f;
    private float viewScaleY = 1f;

    CodaTvView(Context context, Host host, AudioEngine audio, MultiPlatformClient client) {
        super(context);
        this.host = host;
        this.audio = audio;
        this.client = client;
        setFocusable(true);
        setFocusableInTouchMode(true);
        pStroke.setStyle(Paint.Style.STROKE);
        try {
            codaIconBitmap = BitmapFactory.decodeResource(context.getResources(), R.drawable.coda_mark);
        } catch (Throwable ignored) {
        }
        sidebarActivePill.snap(sidebarItemTop(activeTab), sidebarItemHeight(activeTab), 1f);
        sidebarFocusPill.snap(sidebarItemTop(sidebarFocus), sidebarItemHeight(sidebarFocus), 0f);
        miniSliderExpandSpring.snap(0f);
        npSliderExpandSpring.snap(0f);
        coverFlowSpring.snap(0f);
        npOpenSpring.snap(0f);
        lockScreenSpring.snap(0f);
        modalOpenSpring.snap(0f);
        initBottomParticles();
    }

    private void initBottomParticles() {
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            float h1 = ((i * 73 + 19) % 100) / 100f;
            float h2 = ((i * 41 + 37) % 100) / 100f;
            float h3 = ((i * 29 + 53) % 100) / 100f;
            float h4 = ((i * 61 + 11) % 100) / 100f;
            // Golden-ratio low-discrepancy X distribution ensures even 0..1920 coverage at 90, 150, or 220 particles!
            float gx = (i * 0.61803398875f + 0.13f) % 1f;
            pX[i] = gx * W;
            pBaseSpeed[i] = 20f + h2 * 48f;
            pRadius[i] = 0.95f + h3 * 1.65f;
            pPhase[i] = h1 * 6.28318f + i * 0.31f;
            pMaxRise[i] = 200f + h4 * 250f;
            pAlphaMul[i] = 0.42f + h3 * 0.58f;
            pY[i] = H + 28f;
            pVy[i] = 0f;
        }
    }

    /**
     * Queues ALL particles strictly below the bottom screen border (y >= H + 2) with speed-scaled
     * staggered launch delays (0..3.6s) so every single particle physically emerges upward out of
     * the bottom edge with ZERO mid-air fade-in!
     */
    private void resetParticlesBelowBottom() {
        float speedMul = activeParticleSpeedMul();
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            float gx = (i * 0.61803398875f + 0.13f) % 1f;
            pX[i] = gx * W;
            float delaySec = (((i * 37 + 13) % 100) / 100f) * 3.6f;
            pY[i] = H + 2f + delaySec * pBaseSpeed[i] * speedMul;
            pVy[i] = -pBaseSpeed[i] * speedMul * 0.72f;
        }
    }

    private int activeParticleCount() {
        int lvl = client.getParticleDensityLevel();
        if (lvl == 0) return 90;
        if (lvl == 2) return 220;
        return 150;
    }

    private float activeMistScale() {
        int lvl = client.getParticleMistLevel();
        if (lvl == 0) return 0f;
        if (lvl == 1) return 0.30f;
        if (lvl == 3) return 0.80f;
        return 0.50f; // Default: 50% lower than v2.0.1!
    }

    private float activeParticleSpeedMul() {
        int lvl = client.getParticleSpeedLevel();
        if (lvl == 0) return 0.70f;
        if (lvl == 2) return 1.40f;
        return 1.0f;
    }

    private boolean stepBottomParticles(float dt, boolean playing) {
        boolean previewing = (modal == ModalType.PARTICLE_SETTINGS);
        // Never show bottom particles in OLED Lock-Screen Ambient Mode!
        boolean npVisible = splashDone && !ambientLockActive && lockScreenSpring.value < 0.05f
            && nowPlayingFullscreen && npOpenSpring.value >= 0.40f;
        boolean visibleScene = npVisible || previewing;
        boolean enabled = client.isBottomParticlesEnabled();
        boolean shouldRise = enabled && (previewing || (playing && npVisible));

        if (!visibleScene) {
            particlesRising = false;
            bottomMistAlpha = 0f;
            particleFadeAlpha = 0f;
            return false;
        }

        int count = activeParticleCount();
        float speedMul = activeParticleSpeedMul();

        if (shouldRise) {
            if (!particlesRising) {
                particlesRising = true;
                if (particleFadeAlpha <= 0.06f) {
                    // Fresh start / resume after falling away: strictly launch every particle from below y = H!
                    resetParticlesBelowBottom();
                } else {
                    // Quick pause -> resume while some particles are still sinking: keep visible ones smoothly
                    // turning upward and queue already-sunk particles cleanly right below y = H.
                    for (int i = 0; i < PARTICLE_COUNT; i++) {
                        if (pY[i] >= H + 1f) {
                            float delaySec = (((i * 37 + 13) % 100) / 100f) * 3.0f;
                            pY[i] = H + 2f + delaySec * pBaseSpeed[i] * speedMul;
                            pVy[i] = -pBaseSpeed[i] * speedMul * 0.65f;
                        }
                    }
                }
            }
            // ZERO mid-air global fade-in: particles are crisp 100% the instant they cross y = H!
            particleFadeAlpha = 1f;
            // Subtle bottom mist sheen blooms gently in harmony with the first rising wave
            bottomMistAlpha += (1f - bottomMistAlpha) * Math.min(1f, dt * 1.85f);

            for (int i = 0; i < count; i++) {
                float targetVy = -pBaseSpeed[i] * speedMul;
                pVy[i] += (targetVy - pVy[i]) * Math.min(1f, dt * 4.2f);
                pY[i] += pVy[i] * dt;
                if (pY[i] < H + 4f) {
                    pX[i] += (float) Math.sin(fluidPhase * 1.6f + pPhase[i]) * 10f * speedMul * dt;
                    if (pX[i] < 0f) pX[i] += W;
                    else if (pX[i] > W) pX[i] -= W;
                }
                if (pY[i] < H - pMaxRise[i]) {
                    pY[i] = H + 2f + (i % 9) * 3f;
                    pX[i] = (pX[i] + 293f) % W;
                }
            }
            return true;
        } else {
            // Music paused (or disabled): smoothly decelerate, reverse downward, sink to bottom & vanish!
            particlesRising = false;
            bottomMistAlpha += (0f - bottomMistAlpha) * Math.min(1f, dt * 1.25f);
            particleFadeAlpha += (0f - particleFadeAlpha) * Math.min(1f, dt * 1.25f);

            boolean anyAboveBottom = false;
            for (int i = 0; i < count; i++) {
                if (pY[i] < H + 26f) {
                    float targetVy = (28f + pBaseSpeed[i] * 0.78f) * speedMul;
                    pVy[i] += (targetVy - pVy[i]) * Math.min(1f, dt * 2.8f);
                    pY[i] += pVy[i] * dt;
                    if (pY[i] >= H + 26f) {
                        pY[i] = H + 28f;
                        pVy[i] = 0f;
                    } else {
                        anyAboveBottom = true;
                    }
                }
            }
            if ((!anyAboveBottom && bottomMistAlpha < 0.008f) || particleFadeAlpha < 0.008f) {
                bottomMistAlpha = 0f;
                particleFadeAlpha = 0f;
                return false;
            }
            return true;
        }
    }

    private void drawBottomAmbientParticles(Canvas canvas) {
        if (bottomMistAlpha <= 0.006f && particleFadeAlpha <= 0.006f) return;

        float mistScale = activeMistScale();
        if (mistScale > 0.01f && bottomMistAlpha > 0.006f) {
            float mA = MotionKit.clamp01(bottomMistAlpha);
            float mistH = 210f;
            pFill.setAlpha(255);
            pFill.setShader(new LinearGradient(
                0f, H - mistH, 0f, H,
                new int[]{
                    Color.TRANSPARENT,
                    Color.argb(Math.round(28f * mA * mistScale), 238, 244, 255),
                    Color.argb(Math.round(82f * mA * mistScale), 255, 255, 255)
                },
                new float[]{0f, 0.58f, 1f},
                Shader.TileMode.CLAMP
            ));
            canvas.drawRect(0f, H - mistH, W, H, pFill);
            pFill.setShader(null);
        }

        float pMaster = MotionKit.clamp01(particleFadeAlpha);
        if (pMaster <= 0.006f) return;

        // Delicate, abundant luminous rising / falling white stardust micro-particles
        int count = activeParticleCount();
        for (int i = 0; i < count; i++) {
            float y = pY[i];
            float maxR = pMaxRise[i];
            if (y >= H + 1f || y < H - maxR) continue;
            float distFromBottom = H - y;
            float hFrac = MotionKit.clamp01(distFromBottom / Math.max(1f, maxR));
            // 12px crisp edge anti-aliasing ONLY at y=H so particles emerge immediately bright from bottom!
            float envIn = MotionKit.clamp01(distFromBottom / 12f);
            float envOut = (float) Math.pow(1f - hFrac, 1.50);
            float twinkle = 0.72f + 0.28f * (float) Math.sin(fluidPhase * 4.4f + pPhase[i]);
            float a = pMaster * pAlphaMul[i] * envIn * envOut * twinkle;
            if (a <= 0.015f) continue;

            float x = pX[i];
            float r = pRadius[i];
            pFill.setColor(Color.argb(Math.round(54f * a), 240, 246, 255));
            canvas.drawCircle(x, y, r * 2.3f, pFill);
            pFill.setColor(Color.argb(Math.round(240f * a), 255, 255, 255));
            canvas.drawCircle(x, y, r, pFill);
        }
    }

    // ---- State Updaters ----

    void setLanCompanionInfo(String url, Bitmap qr) {
        this.lanUrlText = url == null ? "" : url;
        this.lanQrBitmap = qr;
        invalidate();
    }

    void setHomeData(Models.HomeData data) {
        if (data == null) return;
        boolean wasEmpty = homePlaylists.isEmpty() && qqHomePlaylists.isEmpty() && qishuiHomePlaylists.isEmpty();
        String prevHead = (!homePlaylists.isEmpty() ? homePlaylists.get(0).id : "")
            + "|" + (!qqHomePlaylists.isEmpty() ? qqHomePlaylists.get(0).id : "")
            + "|" + (!qishuiHomePlaylists.isEmpty() ? qishuiHomePlaylists.get(0).id : "");
        homePlaylists = new ArrayList<>(data.recommendedPlaylists);
        qqHomePlaylists = new ArrayList<>(data.qqRecommendedPlaylists);
        qishuiHomePlaylists = new ArrayList<>(data.qishuiRecommendedPlaylists);
        toplists = new ArrayList<>(data.toplists);
        if (!data.newSongs.isEmpty() || homeNewSongs.isEmpty()) {
            homeNewSongs = new ArrayList<>(data.newSongs);
        }
        if (exploreCatIdx == 0) explorePlaylists = new ArrayList<>(toplists);
        String nextHead = (!homePlaylists.isEmpty() ? homePlaylists.get(0).id : "")
            + "|" + (!qqHomePlaylists.isEmpty() ? qqHomePlaylists.get(0).id : "")
            + "|" + (!qishuiHomePlaylists.isEmpty() ? qishuiHomePlaylists.get(0).id : "");
        if (wasEmpty || !prevHead.equals(nextHead)) {
            long now = SystemClock.uptimeMillis();
            homePlaylistIdx = 0;
            homePlaylistScroll = 0;
            homePlScrollMotion.triggerCascade(now, 0);
            if (wasEmpty && splashDone) pageEnterMs = now;
        }
        invalidate();
    }

    void setHomeDiscoverySettled(boolean settled) {
        homeDiscoverySettled = settled;
        invalidate();
    }

    private List<Models.Playlist> getActiveHomePlaylists() {
        if (homePlaylistTab == 1) return homePlaylists;
        if (homePlaylistTab == 2) return qqHomePlaylists;
        if (homePlaylistTab == 3) return qishuiHomePlaylists;
        // 0 = 全部推荐 (interleave 网易云 + QQ音乐 + 汽水音乐 so all 3 platforms shine side-by-side!)
        List<Models.Playlist> mixed = new ArrayList<>();
        int max = Math.max(homePlaylists.size(), Math.max(qqHomePlaylists.size(), qishuiHomePlaylists.size()));
        for (int i = 0; i < max; i++) {
            if (i < homePlaylists.size()) mixed.add(homePlaylists.get(i));
            if (i < qqHomePlaylists.size()) mixed.add(qqHomePlaylists.get(i));
            if (i < qishuiHomePlaylists.size()) mixed.add(qishuiHomePlaylists.get(i));
        }
        return mixed;
    }

    private void openQueueDrawer() {
        if (currentQueue.isEmpty()) {
            showToast("当前播放列表为空，请先选择任意歌曲开始播放");
            return;
        }
        long now = SystemClock.uptimeMillis();
        modal = ModalType.QUEUE_DRAWER;
        renderedModal = ModalType.QUEUE_DRAWER;
        modalEnterMs = now;
        modalOpenSpring.snap(0f);
        modalOpenSpring.setTarget(1f);
        queueDrawerIdx = clampInt(currentQueueIdx, 0, currentQueue.size() - 1);
        queueDrawerScroll = Math.max(0, queueDrawerIdx - 3);
        queueDrawerMotion.triggerCascade(now, queueDrawerScroll);
        invalidate();
    }

    private void closeModalSmooth() {
        if (modal == ModalType.NONE) return;
        renderedModal = modal;
        modal = ModalType.NONE;
        modalOpenSpring.setTarget(0f);
        invalidate();
    }

    void setExplorePlaylists(List<Models.Playlist> list) {
        explorePlaylists = list == null ? new ArrayList<>() : new ArrayList<>(list);
        exploreGridIdx = 0;
        exploreScrollRow = 0;
        exploreGridMotion.triggerCascade(SystemClock.uptimeMillis(), 0);
        invalidate();
    }

    void setLiveSuggestions(String forDraft, List<Models.SearchSuggestion> items) {
        if (!searchDraft.equalsIgnoreCase(forDraft == null ? "" : forDraft)) return;
        liveSuggestions = items == null ? new ArrayList<>() : new ArrayList<>(items);
        suggestIdx = 0;
        invalidate();
    }

    void setSearchState(String query, boolean isSearching, List<Models.Track> results) {
        this.searchQuery = query == null ? "" : query;
        this.searchDraft = this.searchQuery;
        this.searching = isSearching;
        this.searchKeyboardOpen = false;
        if (results != null) {
            this.searchResults = new ArrayList<>(results);
            this.searchResultIdx = 0;
            this.searchScroll = 0;
            searchTableMotion.triggerCascade(SystemClock.uptimeMillis(), 0);
            if (!results.isEmpty() && activeTab == NAV_SEARCH) {
                focusZone = FocusZone.CONTENT;
                searchFocusArea = 2;
            }
        }
        invalidate();
    }

    void openSearchWithQuery(String query) {
        detailPlaylist = null;
        nowPlayingFullscreen = false;
        npOpenSpring.setTarget(0f);
        modal = ModalType.NONE;
        renderedModal = ModalType.NONE;
        modalOpenSpring.snap(0f);
        activeTab = NAV_SEARCH;
        sidebarFocus = NAV_SEARCH;
        focusZone = FocusZone.CONTENT;
        searchQuery = query == null ? "" : query;
        searchDraft = searchQuery;
        searchKeyboardOpen = searchQuery.isEmpty();
        searching = !searchQuery.isEmpty();
        searchResults.clear();
        pageEnterMs = SystemClock.uptimeMillis();
        invalidate();
    }

    void openSearchVirtualKeyboard() {
        detailPlaylist = null;
        nowPlayingFullscreen = false;
        npOpenSpring.setTarget(0f);
        modal = ModalType.NONE;
        renderedModal = ModalType.NONE;
        modalOpenSpring.snap(0f);
        activeTab = NAV_SEARCH;
        sidebarFocus = NAV_SEARCH;
        focusZone = FocusZone.CONTENT;
        searchKeyboardOpen = true;
        searchKbFocusPanel = 0;
        pageEnterMs = SystemClock.uptimeMillis();
        invalidate();
    }

    void setUserPlaylists(List<Models.Playlist> list) {
        userPlaylists = list == null ? new ArrayList<>() : new ArrayList<>(list);
        invalidate();
    }

    void setQqUserPlaylists(List<Models.Playlist> list) {
        qqUserPlaylists = list == null ? new ArrayList<>() : new ArrayList<>(list);
        invalidate();
    }

    void setQishuiUserPlaylists(List<Models.Playlist> list) {
        qishuiUserPlaylists = list == null ? new ArrayList<>() : new ArrayList<>(list);
        invalidate();
    }

    void openPlaylistDetail(Models.Playlist playlist) {
        long now = SystemClock.uptimeMillis();
        boolean sameKindSwitch = detailPlaylist != null
            && MultiPlatformClient.isQishuiModePlaylist(detailPlaylist)
            && MultiPlatformClient.isQishuiModePlaylist(playlist);
        detailPlaylist = playlist;
        detailTracks = new ArrayList<>(playlist.preloadedTracks);
        detailLoading = detailTracks.isEmpty();
        if (!sameKindSwitch) {
            detailFocusArea = detailTracks.isEmpty() ? 0 : 1;
            detailBtnIdx = 0;
            detailEnterMs = now;
        }
        detailTrackIdx = 0;
        detailScroll = 0;
        detailTableMotion.triggerCascade(now, 0);
        nowPlayingFullscreen = false;
        npOpenSpring.setTarget(0f);
        focusZone = FocusZone.CONTENT;
        invalidate();
    }

    void setDetailLoading(Models.Playlist playlist) {
        if (detailPlaylist == null || playlist == null || !detailPlaylist.id.equals(playlist.id)) return;
        detailLoading = true;
        detailTracks = new ArrayList<>();
        invalidate();
    }

    void setDetailTracks(Models.Playlist playlist, List<Models.Track> tracks) {
        if (detailPlaylist == null || !detailPlaylist.id.equals(playlist.id)) return;
        detailTracks = tracks == null ? new ArrayList<>() : new ArrayList<>(tracks);
        detailLoading = false;
        if (!detailTracks.isEmpty()) {
            if (detailFocusArea != 0 || detailBtnIdx < 2) {
                detailFocusArea = 1;
            }
            detailTrackIdx = 0;
            detailScroll = 0;
            detailTableMotion.triggerCascade(SystemClock.uptimeMillis(), 0);
        }
        invalidate();
    }

    void setQueueState(List<Models.Track> queue, int idx, Models.PlayMode mode) {
        currentQueue = queue == null ? new ArrayList<>() : new ArrayList<>(queue);
        currentQueueIdx = idx;
        playMode = mode == null ? Models.PlayMode.SEQUENCE : mode;
        invalidate();
    }

    void setNowPlayingTrack(Models.Track track) {
        pendingDisplayTrack = track;
        currentComments = new ArrayList<>();
        commentsScroll = 0;
        if (audio.currentTrack() == null || (track != null && track.id.equals(audio.currentTrack().id))) {
            lyricScrollY = 0f;
            updatePaletteFromTrack(track);
        }
        invalidate();
    }

    private Models.Track activeDisplayTrack() {
        Models.Track t = audio.currentTrack();
        return t != null ? t : pendingDisplayTrack;
    }

    private Models.LyricBundle activeLyrics() {
        Models.Track cur = activeDisplayTrack();
        if (cur == null || cur.id.isEmpty()) return new Models.LyricBundle(Collections.emptyList(), "");
        Models.LyricBundle b = lyricsByTrackId.get(cur.id);
        return b != null ? b : LOADING_LYRICS;
    }

    private Models.ChorusInfo activeChorus() {
        Models.Track cur = activeDisplayTrack();
        if (cur == null || cur.id.isEmpty()) return null;
        Models.ResolvedStream st = audio.currentStream();
        if (st != null && st.isTrial) return null;
        return chorusByTrackId.get(cur.id);
    }

    void setChorusInfo(String trackId, Models.ChorusInfo info, boolean overwriteExisting) {
        if (trackId == null || trackId.isEmpty() || info == null) return;
        if (!overwriteExisting && chorusByTrackId.containsKey(trackId)) return;
        chorusByTrackId.put(trackId, info);
        while (chorusByTrackId.size() > 16) {
            String oldest = chorusByTrackId.keySet().iterator().next();
            chorusByTrackId.remove(oldest);
        }
        invalidate();
    }

    /**
     * Magnetic D-pad fast-forward / rewind seeking: when crossing or approaching the song's
     * chorus point ("高潮点"), pulls smoothly onto the exact chorus timestamp with golden haptic
     * visual feedback; pressing again breaks free cleanly!
     */
    private void seekByWithChorusMagnet(long deltaMs) {
        long now = SystemClock.uptimeMillis();
        lastScrubActionMs = now;
        long curPos = audio.position();
        long dur = audio.duration();
        Models.ChorusInfo ch = activeChorus();
        if (ch != null && dur > 25_000L && ch.isValid(dur)) {
            long chStart = ch.startMs;
            long target = curPos + deltaMs;
            long stepAbs = Math.abs(deltaMs);
            long capture = Math.max(3_200L, stepAbs + 600L);
            boolean fwdApproach = deltaMs > 0L
                && curPos < chStart - 1_200L
                && (target >= chStart - capture && target <= chStart + stepAbs + 1_500L);
            boolean backApproach = deltaMs < 0L
                && curPos > chStart + 1_500L
                && (target <= chStart + capture && target >= chStart - stepAbs - 1_500L);
            if (fwdApproach || backApproach) {
                chorusSnapAtMs = now;
                host.onSeekTo(chStart);
                showToast("✦ 已磁吸至高潮点 " + Models.formatTime(chStart));
                return;
            }
        }
        host.onSeekBy(deltaMs);
    }

    private void beginLongPressScrub() {
        if (holdKeyCode != KeyEvent.KEYCODE_DPAD_LEFT && holdKeyCode != KeyEvent.KEYCODE_DPAD_RIGHT) return;
        if (modal != ModalType.NONE || ambientLockActive) {
            cancelLongPressScrub(false);
            return;
        }
        long dur = audio.duration();
        if (dur <= 0L) {
            cancelLongPressScrub(false);
            return;
        }
        longPressScrubActive = true;
        longPressOnMiniBar = !nowPlayingFullscreen;
        longPressSeekDir = (holdKeyCode == KeyEvent.KEYCODE_DPAD_RIGHT) ? 1 : -1;
        longPressScrubMs = clamp(audio.position() + longPressSeekDir * 1_500f, 0f, dur);
        chorusHoldUntilMs = 0L;
        chorusPassedInHold = false;
        holdSnappedChorus = false;
        lastScrubActionMs = SystemClock.uptimeMillis();
        invalidate();
    }

    private void cancelLongPressScrub(boolean commitSeek) {
        removeCallbacks(holdStartRunnable);
        boolean wasActive = longPressScrubActive;
        boolean wasSnapped = holdSnappedChorus;
        long finalMs = Math.round(longPressScrubMs);
        holdKeyCode = 0;
        holdDeferTapOnUp = false;
        longPressScrubActive = false;
        longPressOnMiniBar = false;
        longPressSeekDir = 0;
        chorusHoldUntilMs = 0L;
        chorusPassedInHold = false;
        holdSnappedChorus = false;
        if (wasActive) {
            longPressReleaseAtMs = SystemClock.uptimeMillis();
            lastScrubActionMs = longPressReleaseAtMs;
            if (commitSeek && audio.duration() > 0L) {
                long clamped = Math.max(0L, Math.min(audio.duration(), finalMs));
                host.onSeekTo(clamped);
                if (wasSnapped) {
                    showToast("✦ 已磁吸至高潮点 " + Models.formatTime(clamped));
                }
            }
            invalidate();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelLongPressScrub(false);
        super.onDetachedFromWindow();
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (!hasWindowFocus) cancelLongPressScrub(false);
    }

    /**
     * Magnetic touch/mouse scrubbing: locks smoothly onto the chorus marker when dragging
     * within ±3.2% of the progress bar width.
     */
    private float applyTouchChorusMagnet(float rawFrac, long durMs) {
        Models.ChorusInfo ch = activeChorus();
        if (ch != null && durMs > 25_000L && ch.isValid(durMs)) {
            float chFrac = clamp(ch.startMs / (float) durMs, 0.03f, 0.96f);
            if (Math.abs(rawFrac - chFrac) <= 0.032f) {
                if (!touchSnappedChorus) {
                    touchSnappedChorus = true;
                    chorusSnapAtMs = SystemClock.uptimeMillis();
                }
                return chFrac;
            }
        }
        touchSnappedChorus = false;
        return rawFrac;
    }

    private static long lyricPositionMs(long rawPosMs, Models.ResolvedStream stream) {
        if (stream != null && stream.isTrial && stream.trialStartMs > 0L) {
            return rawPosMs + stream.trialStartMs;
        }
        return rawPosMs;
    }

    void updatePaletteFromTrack(Models.Track track) {
        if (track == null || track.coverUrl.isEmpty()) {
            targetPalette = ArtworkPalette.Colors.FALLBACK;
            return;
        }
        Bitmap bmp = host.lookupBitmap(track.coverUrl);
        if (bmp != null) targetPalette = ArtworkPalette.extract(bmp, track.coverUrl);
    }

    void onCoverBitmapLoaded(String url, Bitmap bmp) {
        Models.Track cur = activeDisplayTrack();
        if (cur != null && url.equals(cur.coverUrl)) {
            targetPalette = ArtworkPalette.extract(bmp, url);
        }
        invalidate();
    }

    void setLyrics(String trackId, Models.LyricBundle bundle) {
        if (trackId == null || trackId.isEmpty()) return;
        Models.LyricBundle safe = bundle == null ? new Models.LyricBundle(Collections.emptyList(), "暂无歌词") : bundle;
        lyricsByTrackId.put(trackId, safe);
        while (lyricsByTrackId.size() > 12) {
            String oldest = lyricsByTrackId.keySet().iterator().next();
            lyricsByTrackId.remove(oldest);
        }
        invalidate();
    }

    void setComments(List<Models.CommentItem> list) {
        currentComments = list == null ? new ArrayList<>() : new ArrayList<>(list);
        commentsScroll = 0;
        invalidate();
    }

    void setAccountStates(
        boolean ncmLogged, String ncmNick,
        boolean qqLogged, String qqNick,
        boolean qsLogged, String qsNick,
        boolean kgLogged, String kgNick,
        boolean kwLogged, String kwNick
    ) {
        this.neteaseLoggedIn = ncmLogged;
        this.neteaseNickname = ncmNick == null ? "" : ncmNick;
        this.qqLoggedIn = qqLogged;
        this.qqNickname = qqNick == null ? "" : qqNick;
        this.qishuiLoggedIn = qsLogged;
        this.qishuiNickname = qsNick == null ? "" : qsNick;
        this.kugouLoggedIn = kgLogged;
        this.kugouNickname = kgNick == null ? "" : kgNick;
        this.kuwoLoggedIn = kwLogged;
        this.kuwoNickname = kwNick == null ? "" : kwNick;
        invalidate();
    }

    void openApiManagerModal() {
        long now = SystemClock.uptimeMillis();
        modal = ModalType.API_MANAGER;
        renderedModal = ModalType.API_MANAGER;
        modalEnterMs = now;
        modalOpenSpring.snap(0f);
        modalOpenSpring.setTarget(1f);
        apiManagerIdx = client.getActiveCustomSourceSlot();
        apiTestStatus = "";
        invalidate();
    }

    void openParticleSettingsModal() {
        long now = SystemClock.uptimeMillis();
        modal = ModalType.PARTICLE_SETTINGS;
        renderedModal = ModalType.PARTICLE_SETTINGS;
        modalEnterMs = now;
        modalOpenSpring.snap(0f);
        modalOpenSpring.setTarget(1f);
        particleSettingsIdx = 0;
        particlesRising = false;
        bottomMistAlpha = 0f;
        particleFadeAlpha = 0f;
        resetParticlesBelowBottom();
        invalidate();
    }

    void openLockSettingsModal() {
        long now = SystemClock.uptimeMillis();
        modal = ModalType.LOCK_SETTINGS;
        renderedModal = ModalType.LOCK_SETTINGS;
        modalEnterMs = now;
        modalOpenSpring.snap(0f);
        modalOpenSpring.setTarget(1f);
        lockSettingsIdx = 0;
        invalidate();
    }

    void setApiTestStatus(String status) {
        this.apiTestStatus = status == null ? "" : status;
        invalidate();
    }

    void onLoginSuccessAndCloseModal(Models.LoginChannel channel, String nick) {
        String displayNick;
        if (channel == Models.LoginChannel.NETEASE) {
            neteaseLoggedIn = true;
            neteaseNickname = nick == null || nick.isEmpty() ? "网易云用户" : nick;
            displayNick = neteaseNickname;
        } else if (channel == Models.LoginChannel.QISHUI) {
            qishuiLoggedIn = true;
            qishuiNickname = nick == null || nick.isEmpty() ? "汽水音乐用户" : nick;
            displayNick = qishuiNickname;
        } else if (channel == Models.LoginChannel.KUGOU) {
            kugouLoggedIn = true;
            kugouNickname = nick == null || nick.isEmpty() ? "酷狗用户" : nick;
            displayNick = kugouNickname;
        } else if (channel == Models.LoginChannel.KUWO) {
            kuwoLoggedIn = true;
            kuwoNickname = nick == null || nick.isEmpty() ? "酷我用户" : nick;
            displayNick = kuwoNickname;
        } else {
            qqLoggedIn = true;
            qqNickname = nick == null || nick.isEmpty() ? "QQ音乐用户" : nick;
            displayNick = qqNickname;
        }
        loginScannedWaitingConfirm = false;
        closeModalSmooth();
        showToast("✓ " + channel.label + "登录成功：" + displayNick);
        invalidate();
    }

    void showLoginModal(Models.LoginChannel channel) {
        boolean newlyOpened = (modal != ModalType.LOGIN_QR);
        activeLoginChannel = channel == null ? Models.LoginChannel.NETEASE : channel;
        modal = ModalType.LOGIN_QR;
        renderedModal = ModalType.LOGIN_QR;
        if (newlyOpened) {
            modalEnterMs = SystemClock.uptimeMillis();
            modalOpenSpring.snap(0f);
            modalOpenSpring.setTarget(1f);
        }
        loginQrBitmap = (activeLoginChannel == Models.LoginChannel.KUWO) ? lanQrBitmap : null;
        loginPollCount = 0;
        loginScannedWaitingConfirm = false;
        if (isCurrentChannelLoggedIn()) {
            loginQrStatus = "当前已登录：" + currentChannelNickname() + "（按确认键退出该平台账号）";
        } else if (activeLoginChannel == Models.LoginChannel.QISHUI) {
            loginQrStatus = "正在初始化汽水安全签名 (bdms) 并生成二维码...";
        } else if (activeLoginChannel == Models.LoginChannel.KUWO) {
            loginQrStatus = "手机微信/浏览器扫码打开伴侣页粘贴酷我 Cookie，或按确认键直接输入";
        } else {
            loginQrStatus = "正在生成 " + activeLoginChannel.label + " 二维码...";
        }
        invalidate();
    }

    void setLoginQr(Models.LoginChannel channel, Bitmap qr, String status) {
        if (modal != ModalType.LOGIN_QR || activeLoginChannel != channel) return;
        loginQrBitmap = qr;
        loginQrStatus = status == null ? "" : status;
        loginScannedWaitingConfirm = false;
        invalidate();
    }

    void updateLoginPollStatus(Models.LoginChannel channel, int code, String status, int pollCount) {
        if (modal != ModalType.LOGIN_QR || activeLoginChannel != channel) return;
        this.loginPollCount = pollCount;
        this.loginScannedWaitingConfirm = (code == 802);
        if (status != null && !status.isEmpty()) this.loginQrStatus = status;
        invalidate();
    }

    private boolean isCurrentChannelLoggedIn() {
        if (activeLoginChannel == Models.LoginChannel.NETEASE) return neteaseLoggedIn;
        if (activeLoginChannel == Models.LoginChannel.QISHUI) return qishuiLoggedIn;
        if (activeLoginChannel == Models.LoginChannel.KUGOU) return kugouLoggedIn;
        if (activeLoginChannel == Models.LoginChannel.KUWO) return kuwoLoggedIn;
        return qqLoggedIn;
    }

    private String currentChannelNickname() {
        if (activeLoginChannel == Models.LoginChannel.NETEASE) return neteaseNickname;
        if (activeLoginChannel == Models.LoginChannel.QISHUI) return qishuiNickname;
        if (activeLoginChannel == Models.LoginChannel.KUGOU) return kugouNickname;
        if (activeLoginChannel == Models.LoginChannel.KUWO) return kuwoNickname;
        return qqNickname;
    }

    void showSourcePickerLoading() {
        long now = SystemClock.uptimeMillis();
        modal = ModalType.SOURCE_PICKER;
        renderedModal = ModalType.SOURCE_PICKER;
        modalEnterMs = now;
        modalOpenSpring.snap(0f);
        modalOpenSpring.setTarget(1f);
        probingSources = true;
        probedSources.clear();
        sourcePickerIdx = 0;
        invalidate();
    }

    void setProbedSources(List<Models.ResolvedStream> sources) {
        probingSources = false;
        probedSources = sources == null ? new ArrayList<>() : new ArrayList<>(sources);
        sourcePickerIdx = 0;
        modalEnterMs = SystemClock.uptimeMillis();
        invalidate();
    }

    void setAppVersionText(String ver) {
        if (ver != null && !ver.trim().isEmpty()) {
            this.appVersionText = ver.trim();
            invalidate();
        }
    }

    void setUpdateChecking(boolean checking) {
        this.updateChecking = checking;
        invalidate();
    }

    void setUpdateAvailable(AppUpdater.UpdateInfo info, boolean openModal) {
        this.availableUpdate = info;
        this.updateChecking = false;
        if (info != null && openModal) {
            long now = SystemClock.uptimeMillis();
            modal = ModalType.UPDATE_DIALOG;
            renderedModal = ModalType.UPDATE_DIALOG;
            modalEnterMs = now;
            modalOpenSpring.snap(0f);
            modalOpenSpring.setTarget(1f);
            updateDialogBtnIdx = 0;
        }
        invalidate();
    }

    void setUpdateProgress(boolean downloading, long dlBytes, long totalBytes, long speedBytes, String statusLine, boolean readyToInstall) {
        this.updateDownloading = downloading;
        this.updateDlBytes = dlBytes;
        this.updateTotalBytes = totalBytes;
        this.updateSpeedBytes = speedBytes;
        this.updateStatusLine = statusLine == null ? "" : statusLine;
        this.updateReadyToInstall = readyToInstall;
        invalidate();
    }

    void setFullscreenNowPlaying(boolean full) {
        if (!full) cancelLongPressScrub(false);
        if (full && activeDisplayTrack() == null) {
            showToast("请先选择一首歌曲开始播放");
            return;
        }
        nowPlayingFullscreen = full;
        npOpenSpring.setTarget(full ? 1f : 0f);
        if (full) {
            focusZone = FocusZone.NOW_PLAYING_CONTROLS;
            npControlFocus = 2;
            long now = SystemClock.uptimeMillis();
            npEnterStartMs = splashDone ? now : 0L;
            npRightSwitchMs = now;
            npCommentsMotion.triggerCascade(now + 240L, commentsScroll);
            npQueueMotion.triggerCascade(now + 240L, queueScroll);
        } else {
            npEnterStartMs = 0L;
            focusZone = FocusZone.CONTENT;
        }
        invalidate();
    }

    boolean isFullscreenNowPlaying() {
        return nowPlayingFullscreen;
    }

    void setAmbientLockActive(boolean active) {
        if (active) cancelLongPressScrub(false);
        if (active && activeDisplayTrack() == null) {
            showToast("请先选择一首歌曲开始播放");
            return;
        }
        ambientLockActive = active;
        lockScreenSpring.setTarget(active ? 1f : 0f);
        lastUserInputMs = SystemClock.uptimeMillis();
        if (active) {
            lastLockLyricIdx = -1;
            lockLyricSwitchMs = lastUserInputMs;
        }
        invalidate();
    }

    boolean isAmbientLockActive() {
        return ambientLockActive;
    }

    void setStatusBanner(String status) {
        this.statusBanner = status == null ? "" : status;
        invalidate();
    }

    void showToast(String msg) {
        if (msg == null || msg.trim().isEmpty()) return;
        long now = SystemClock.uptimeMillis();
        this.toastText = msg.trim();
        this.toastStartMs = now;
        this.toastUntilMs = now + 2900L;
        invalidate();
    }

    // ---- Rendering Loop & Motion Stepping ----

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int vw = getWidth();
        int vh = getHeight();
        if (vw <= 0 || vh <= 0) return;

        long now = SystemClock.uptimeMillis();
        if (splashStartMs < 0L) {
            splashStartMs = now;
            pageEnterMs = 0L; // Keep Home UI fully visible inside the expanding water-ripple portal!
        }
        frameNowMs = now;
        float dt = Math.min(0.05f, Math.max(0.008f, (now - lastFrameMs) / 1000f));
        lastFrameMs = now;

        float lerpK = Math.min(1f, dt * 3.4f);
        curPrimary = ArtworkPalette.lerpColor(curPrimary, targetPalette.primary, lerpK);
        curSecondary = ArtworkPalette.lerpColor(curSecondary, targetPalette.secondary, lerpK);
        curAccent = ArtworkPalette.lerpColor(curAccent, targetPalette.accent, lerpK);
        curDeep = ArtworkPalette.lerpColor(curDeep, targetPalette.deepBg, lerpK);

        boolean playing = audio.isPlaying();
        fluidPhase += dt * (playing ? 0.68f : 0.18f);
        if (ambientLockActive || lockScreenSpring.value > 0.01f) {
            ambientOrbitPhase += dt;
        }

        // Auto-enter OLED Lock-Screen Ambient Mode after configured idle period while playing
        if (splashDone && !ambientLockActive && modal == ModalType.NONE && playing && activeDisplayTrack() != null) {
            int idleSec = client.getAutoLockIdleSec();
            if (idleSec > 0 && (now - lastUserInputMs) >= idleSec * 1000L) {
                setAmbientLockActive(true);
            }
        }

        boolean motionActive = stepAllMotion(now, dt);

        viewScaleX = vw / W;
        viewScaleY = vh / H;

        canvas.save();
        canvas.scale(viewScaleX, viewScaleY);

        if (!splashDone) {
            drawWaterRippleSplash(canvas, now, dt, playing);
        } else {
            drawMainScene(canvas, dt, playing, now);
        }

        canvas.restore();

        boolean paletteMoving = curPrimary != targetPalette.primary
            || curSecondary != targetPalette.secondary
            || curAccent != targetPalette.accent
            || curDeep != targetPalette.deepBg;

        if (!splashDone || motionActive || paletteMoving
            || playing || nowPlayingFullscreen || ambientLockActive || lockScreenSpring.value > 0.008f
            || modal == ModalType.LOGIN_QR || renderedModal != ModalType.NONE
            || now < toastUntilMs || audio.isBuffering()) {
            postInvalidateOnAnimation();
        }
    }

    private boolean stepAllMotion(long now, float dt) {
        boolean active = false;

        // Classic v1.6.0 Elastic Sidebar Pills + Soundwave Sliders
        if (focusZone == FocusZone.SIDEBAR) {
            sidebarFocusPill.setTarget(sidebarItemTop(sidebarFocus), sidebarItemHeight(sidebarFocus), 1f);
        } else {
            sidebarFocusPill.setTarget(sidebarItemTop(sidebarFocus), sidebarItemHeight(sidebarFocus), 0f);
        }
        if (sidebarFocusPill.step(dt)) active = true;

        float actAlpha = (detailPlaylist == null && !(focusZone == FocusZone.SIDEBAR && sidebarFocus == activeTab)) ? 1f : 0f;
        sidebarActivePill.setTarget(sidebarItemTop(activeTab), sidebarItemHeight(activeTab), actAlpha);
        if (sidebarActivePill.step(dt)) active = true;

        // Smooth 60fps continuous scrub glide while holding ← / → (gentle 11s/s pace + magnetic chorus hold!)
        if (longPressScrubActive) {
            active = true;
            lastScrubActionMs = now;
            long dur = audio.duration();
            if (dur <= 0L) {
                cancelLongPressScrub(false);
            } else {
                Models.ChorusInfo ch = activeChorus();
                boolean hasCh = ch != null && dur > 25_000L && ch.isValid(dur);
                if (chorusHoldUntilMs > 0L) {
                    if (now < chorusHoldUntilMs) {
                        holdSnappedChorus = true;
                    } else {
                        // Smoothly pull free from the chorus magnet if user keeps holding past 550ms!
                        chorusHoldUntilMs = 0L;
                        chorusPassedInHold = true;
                        holdSnappedChorus = false;
                        longPressScrubMs = clamp(longPressScrubMs + longPressSeekDir * HOLD_SEEK_MS_PER_SEC * dt, 0f, dur);
                    }
                } else {
                    float prevMs = longPressScrubMs;
                    float nextMs = clamp(prevMs + longPressSeekDir * HOLD_SEEK_MS_PER_SEC * dt, 0f, dur);
                    if (hasCh && !chorusPassedInHold) {
                        long chStart = ch.startMs;
                        boolean crossedFwd = longPressSeekDir > 0 && prevMs < chStart - 800f && nextMs >= chStart - 2_400f;
                        boolean crossedBack = longPressSeekDir < 0 && prevMs > chStart + 800f && nextMs <= chStart + 2_400f;
                        if (crossedFwd || crossedBack) {
                            longPressScrubMs = chStart;
                            chorusHoldUntilMs = now + 550L;
                            chorusSnapAtMs = now;
                            holdSnappedChorus = true;
                        } else {
                            longPressScrubMs = nextMs;
                            holdSnappedChorus = false;
                        }
                    } else {
                        longPressScrubMs = nextMs;
                        holdSnappedChorus = false;
                    }
                }
            }
        }

        if (focusZone != FocusZone.MINI_BAR) {
            miniBarScrubbing = false;
        }
        boolean miniHoldActive = longPressScrubActive && longPressOnMiniBar;
        boolean npHoldActive = (longPressScrubActive && !longPressOnMiniBar) || (now - longPressReleaseAtMs < 480L);
        boolean miniSliderActive = (focusZone == FocusZone.MINI_BAR && miniBarFocus == 1) || miniBarScrubbing || touchScrubbingMini || miniHoldActive;
        miniSliderExpandSpring.setTarget(miniSliderActive ? 1f : 0f);
        if (miniSliderExpandSpring.step(dt)) active = true;

        boolean npSliderActive = (nowPlayingFullscreen && focusZone == FocusZone.NOW_PLAYING_CONTROLS && npControlFocus == 7) || touchScrubbingNp || (nowPlayingFullscreen && npHoldActive);
        npSliderExpandSpring.setTarget(npSliderActive ? 1f : 0f);
        if (npSliderExpandSpring.step(dt)) active = true;

        if (statsDayPill.step(dt)) active = true;
        if (now - lastScrubActionMs < 450L) active = true;

        // Horizontal elastic tab pills
        if (homePlTabPill.step(dt)) active = true;
        if (exploreCatPill.step(dt)) active = true;
        if (searchFilterPill.step(dt)) active = true;
        if (likedSubPill.step(dt)) active = true;
        if (myLibSubPill.step(dt)) active = true;
        if (npRightTabPill.step(dt)) active = true;
        if (loginTabPill.step(dt)) active = true;

        // Cover Flow momentum spring
        coverFlowSpring.setTarget(coverFlowIdx);
        if (coverFlowSpring.step(dt)) active = true;
        coverFlowAnimPos = coverFlowSpring.value;

        // Now Playing, OLED Ambient Lock-Screen & Modal open/close transitions
        npOpenSpring.setTarget(nowPlayingFullscreen ? 1f : 0f);
        if (npOpenSpring.step(dt)) active = true;

        lockScreenSpring.setTarget(ambientLockActive ? 1f : 0f);
        if (lockScreenSpring.step(dt)) active = true;
        if (ambientLyricSpring.step(dt)) active = true;

        modalOpenSpring.setTarget(modal != ModalType.NONE ? 1f : 0f);
        if (modalOpenSpring.step(dt)) active = true;
        if (modal == ModalType.NONE && modalOpenSpring.value <= 0.015f) {
            renderedModal = ModalType.NONE;
        }

        // Hover-lift focus springs
        if (focusTracker.stepAll(dt)) active = true;

        // Scroll-reveal & cascade states
        if (homePlScrollMotion.step(dt, now)) active = true;
        if (exploreGridMotion.step(dt, now)) active = true;
        if (myLibGridMotion.step(dt, now)) active = true;
        if (detailTableMotion.step(dt, now)) active = true;
        if (searchTableMotion.step(dt, now)) active = true;
        if (likedTableMotion.step(dt, now)) active = true;
        if (myLibTableMotion.step(dt, now)) active = true;
        if (queueDrawerMotion.step(dt, now)) active = true;
        if (npQueueMotion.step(dt, now)) active = true;
        if (npCommentsMotion.step(dt, now)) active = true;

        // Active cascade/press timers & bottom ambient particles
        if (stepBottomParticles(dt, audio.isPlaying())) active = true;
        if (now - pressStartMs < 240L) active = true;
        if (now - pageEnterMs < 950L) active = true;
        if (now - detailEnterMs < 950L) active = true;
        if (nowPlayingFullscreen && npEnterStartMs > 0L && now - npEnterStartMs < 980L) active = true;
        if (now - npRightSwitchMs < 560L) active = true;
        if (now - modalEnterMs < 650L) active = true;

        return active;
    }

    private void drawMainScene(Canvas canvas, float dt, boolean playing, long now) {
        float lockT = MotionKit.clamp01(lockScreenSpring.value);
        if (lockT >= 0.38f) {
            // Single-scene OLED Lock-Screen Ambient Mode (ZERO FBO, ZERO bottom particles, locked 60fps!)
            float contentT = lockT >= 0.992f ? 1f : MotionKit.easeOutCubic((lockT - 0.38f) / 0.62f);
            drawLockScreenAmbient(canvas, playing, contentT);
            if (now < toastUntilMs && !toastText.isEmpty()) {
                drawToast(canvas, now);
            }
            return;
        }

        float npT = MotionKit.clamp01(npOpenSpring.value);
        if (npT <= 0.008f) {
            drawBrowseShell(canvas, playing);
        } else if (npT >= 0.992f) {
            drawNowPlayingFullscreen(canvas, dt, playing, 1f);
        } else if (npT < 0.34f) {
            // Phase A (0 -> 0.34): ZERO saveLayerAlpha, ZERO double-scene render, ZERO full-screen scale!
            // 1. Crisp 1:1 cached Browse Shell stays sharp behind curtain
            drawBrowseShell(canvas, playing);
            // 2. Single cheap ambient deep curtain smoothly veils Browse Shell -> reaches 100% curDeep at 0.34
            float veilT = MotionKit.easeOutCubic(npT / 0.34f);
            pFill.setShader(null);
            pFill.setColor(MotionKit.scaleAlpha(curDeep, veilT));
            canvas.drawRect(0f, 0f, W, H, pFill);
            // 3. Shared-Element Hero Cover lifts off mini-bar FIRST & arcs smoothly upward ("04 封面先动")
            float artSize = playing ? 464f : 444f;
            float artLeft = 112f + (464f - artSize) * 0.5f;
            float artTop = 104f + (464f - artSize) * 0.5f;
            float rawCover = MotionKit.clamp01(npT / 0.82f);
            float coverT = rawCover * (2f - rawCover);
            drawHeroTransitionCover(canvas, activeDisplayTrack(), coverT, artLeft, artTop, artSize);
        } else {
            // Phase B (0.34 -> 1.0): ONLY Now Playing renders (single scene per frame, zero FBO!).
            // Base curDeep matches end of Phase A bit-for-bit; hero cover completes arc, fluid orbs follow,
            // and title -> soundwave slider -> transport controls -> right column stagger gracefully into view!
            drawNowPlayingFullscreen(canvas, dt, playing, npT);
        }

        ModalType activeModal = modal != ModalType.NONE ? modal : renderedModal;
        float mT = MotionKit.clamp01(modalOpenSpring.value);
        if (activeModal != ModalType.NONE && mT > 0.01f) {
            if (activeModal == ModalType.LOGIN_QR) {
                drawLoginModal(canvas, mT);
            } else if (activeModal == ModalType.SOURCE_PICKER) {
                drawSourcePickerModal(canvas, mT);
            } else if (activeModal == ModalType.QUEUE_DRAWER) {
                drawQueueDrawerModal(canvas, mT);
            } else if (activeModal == ModalType.UPDATE_DIALOG) {
                drawUpdateModal(canvas, mT);
            } else if (activeModal == ModalType.API_MANAGER) {
                drawApiManagerModal(canvas, mT);
            } else if (activeModal == ModalType.PARTICLE_SETTINGS) {
                drawParticleSettingsModal(canvas, mT);
            } else if (activeModal == ModalType.LOCK_SETTINGS) {
                drawLockSettingsModal(canvas, mT);
            }
        }

        if (lockT > 0.008f) {
            // Phase 1 fade-to-obsidian curtain seamlessly handoffs into OLED Lock-Screen at lockT = 0.38
            float veilT = MotionKit.easeOutCubic(lockT / 0.38f);
            pFill.setShader(null);
            pFill.setColor(Color.argb(Math.round(255f * veilT), 3, 4, 7));
            canvas.drawRect(0f, 0f, W, H, pFill);
        }

        if (now < toastUntilMs && !toastText.isEmpty()) {
            drawToast(canvas, now);
        }
    }

    /**
     * Poetic 3-Act Symmetrical Opening Splash ("潮汐聚散 · 听屿初现"):
     * Act 1 (0..920ms): 3 staggered concentric water ripples contract smoothly inward from outside screen edges.
     * Act 2 (460..1360ms): Organic morphing island silhouette rises out of the sea horizon inside the warm ivory
     *   medallion as "听屿 / lsleon" glides into view, followed by a gentle anticipation breath.
     * Act 3 (1360..2400ms): Outward expanding 3-ring GPU RadialGradient water-ripple portal (zero clipPath, 60fps)
     *   echoes Act 1 in reverse and reveals the live Home interface.
     */
    private void drawWaterRippleSplash(Canvas canvas, long now, float dt, boolean playing) {
        long elapsed = now - splashStartMs;
        if (elapsed >= SPLASH_TOTAL_MS) {
            splashDone = true;
            drawMainScene(canvas, dt, playing, now);
            return;
        }

        final float cx = 960f;
        final float cy = 495f;

        if (elapsed <= SPLASH_HOLD_MS) {
            // Premium Flowing Aurora-Ocean Gradient Backdrop (smoothly drifting & breathing!)
            float phase = elapsed / 1000f;
            pFill.setAlpha(255);
            pFill.setShader(new LinearGradient(
                0, 0, W, H,
                new int[]{Color.rgb(6, 11, 26), Color.rgb(11, 20, 44), Color.rgb(15, 14, 38)},
                new float[]{0f, 0.52f, 1f},
                Shader.TileMode.CLAMP
            ));
            canvas.drawRect(0, 0, W, H, pFill);
            pFill.setShader(null);

            // 3 Flowing Luminous Gradient Orbs drifting smoothly across the canvas
            float gatherT = MotionKit.clamp01(elapsed / (float) SPLASH_INWARD_MS);
            float breath = 0.94f + 0.08f * (float) Math.sin(phase * 2.4f);

            // Orb 1: Deep ocean sapphire-cyan drifting from top-left toward center
            float ox1 = W * (0.24f + 0.14f * (float) Math.sin(phase * 1.15f));
            float oy1 = H * (0.28f + 0.12f * (float) Math.cos(phase * 0.95f));
            drawGlowOrb(canvas, ox1, oy1, 740f * breath, Color.argb(122, 26, 118, 242));

            // Orb 2: Iridescent twilight violet-indigo drifting from top-right
            float ox2 = W * (0.78f - 0.13f * (float) Math.cos(phase * 1.05f));
            float oy2 = H * (0.34f + 0.14f * (float) Math.sin(phase * 1.1f + 0.8f));
            drawGlowOrb(canvas, ox2, oy2, 700f * breath, Color.argb(104, 108, 72, 238));

            // Orb 3: Serene aurora-teal & warm horizon glow gliding beneath the island
            float ox3 = W * (0.50f + 0.15f * (float) Math.sin(phase * 0.9f + 2.1f));
            float oy3 = H * (0.80f - 0.10f * (float) Math.cos(phase * 1.0f));
            drawGlowOrb(canvas, ox3, oy3, 760f * breath, Color.argb(92, 28, 168, 198));

            // Subtle converging center light bloom as ripples gather
            float ambientR = 480f - 120f * MotionKit.easeOutCubic(gatherT);
            drawGlowOrb(canvas, cx, cy, ambientR,
                Color.argb(Math.round(52f + 56f * gatherT), 118, 186, 255));

            // Act 1: 3 staggered concentric water ripples contracting from outside screen inward to center!
            long[] delays = {0L, 140L, 280L};
            float[] startRadii = {1280f, 1340f, 1400f};
            for (int i = 0; i < 3; i++) {
                float rt = MotionKit.clamp01((elapsed - delays[i]) / 740f);
                if (rt <= 0.005f || rt >= 0.995f) continue;
                float easeInward = 1f - (float) Math.pow(1f - rt, 3.4);
                float r = startRadii[i] + (88f - startRadii[i]) * easeInward;
                // Smooth swell as wave converges toward center, then blends seamlessly into medallion
                float alphaEnv = (float) Math.sin(rt * Math.PI);
                float ringAlpha = alphaEnv * (i == 0 ? 0.92f : (i == 1 ? 0.68f : 0.46f));

                // Soft mist-blue outer liquid halo
                pStroke.setColor(Color.argb(Math.round(78f * ringAlpha), 148, 202, 242));
                pStroke.setStrokeWidth(10f - 5.5f * rt);
                canvas.drawCircle(cx, cy, r, pStroke);

                // Crisp warm-ivory specular water crest
                pStroke.setColor(Color.argb(Math.round(210f * ringAlpha), 240, 236, 224));
                pStroke.setStrokeWidth(2.8f - 1.1f * rt);
                canvas.drawCircle(cx, cy, r - 2f, pStroke);
            }

            // Act 2: Organic Morphing Island Medallion + "听屿 / lsleon"
            if (elapsed >= 440L) {
                float morphRaw = MotionKit.clamp01((elapsed - 440L) / 680f);
                float antic = 1f;
                if (elapsed > 1220L) {
                    antic = 1f - 0.07f * MotionKit.easeOutCubic((elapsed - 1220f) / (float) (SPLASH_HOLD_MS - 1220L));
                }
                drawMorphingIslandEmblem(canvas, cx, cy, morphRaw, 1f, antic);
            }
            return;
        }

        // Act 3: Outward Expanding Water-Ripple Portal Reveal (perfect mirror echo of Act 1!)
        drawMainScene(canvas, dt, playing, now);

        float u = MotionKit.clamp01((elapsed - SPLASH_HOLD_MS) / (float) SPLASH_RIPPLE_MS);
        float eased = MotionKit.easeOutCubic(u);
        float radius = 84f + 1220f * eased;
        float outerR = Math.max(96f, radius + 48f);
        float waveFade = 1f - MotionKit.easeInOutCubic(MotionKit.clamp01((u - 0.48f) / 0.50f));
        float veilFade = 1f - MotionKit.easeInOutCubic(MotionKit.clamp01((u - 0.70f) / 0.30f));

        if (veilFade > 0.01f || waveFade > 0.01f) {
            float innerRatio = Math.max(0f, (radius * 0.62f) / outerR);
            float rEdge = Math.min(0.97f, radius / outerR);
            float span = Math.max(0.02f, rEdge - innerRatio);

            int crest1 = Math.round(136f * waveFade);
            int crest2 = Math.round(86f * waveFade);
            int crest3 = Math.round(48f * waveFade);
            int trough1 = Math.round(84f * waveFade);
            int trough2 = Math.round(46f * waveFade);
            int rimDark = Math.round(176f * Math.max(waveFade, veilFade));

            pFill.setAlpha(255);
            pFill.setShader(new RadialGradient(
                cx, cy, outerR,
                new int[]{
                    Color.TRANSPARENT,
                    Color.argb(crest3, 152, 206, 255),
                    Color.argb(trough2, 12, 20, 46),
                    Color.argb(crest2, 198, 226, 255),
                    Color.argb(trough1, 9, 15, 36),
                    Color.argb(crest1, 246, 242, 232),
                    Color.argb(rimDark, 8, 13, 30),
                    Color.argb(Math.round(255f * veilFade), 9, 16, 36)
                },
                new float[]{
                    innerRatio,
                    innerRatio + span * 0.22f,
                    innerRatio + span * 0.38f,
                    innerRatio + span * 0.54f,
                    innerRatio + span * 0.70f,
                    innerRatio + span * 0.86f,
                    rEdge,
                    Math.min(1f, rEdge + 0.03f)
                },
                Shader.TileMode.CLAMP
            ));
            canvas.drawRect(0, 0, W, H, pFill);
            pFill.setShader(null);

            if (radius > 20f && waveFade > 0.02f) {
                pStroke.setColor(Color.argb(Math.round(192f * waveFade), 242, 238, 228));
                pStroke.setStrokeWidth(3.2f);
                canvas.drawCircle(cx, cy, radius - 4f, pStroke);
                if (radius > 60f) {
                    pStroke.setColor(Color.argb(Math.round(122f * waveFade), 166, 212, 244));
                    pStroke.setStrokeWidth(2.2f);
                    canvas.drawCircle(cx, cy, radius - 46f, pStroke);
                }
                if (radius > 118f) {
                    pStroke.setColor(Color.argb(Math.round(68f * waveFade), 140, 194, 234));
                    pStroke.setStrokeWidth(1.5f);
                    canvas.drawCircle(cx, cy, radius - 96f, pStroke);
                }
            }
        }

        // Smooth morph-dissolve of central island emblem into the expanding wave
        if (u < 0.24f) {
            float logoFade = 1f - MotionKit.easeOutCubic(u / 0.24f);
            float sc = 0.93f + 0.14f * u;
            drawMorphingIslandEmblem(canvas, cx, cy, 1f, logoFade, sc);
        }
    }

    /**
     * Draws the signature "听屿 / lsleon" embossed warm-ivory circular medallion with an
     * organic morphing island silhouette rising smoothly out of the horizon line.
     */
    private void drawMorphingIslandEmblem(Canvas canvas, float cx, float cy, float morphT, float masterAlpha, float scaleMul) {
        float medIn = MotionKit.easeOutCubic(MotionKit.clamp01(morphT / 0.52f));
        float medAlpha = medIn * masterAlpha;
        if (medAlpha <= 0.01f) return;

        float sc = (0.78f + 0.22f * MotionKit.easeOutBack(medIn, 1.05f)) * scaleMul;
        canvas.save();
        canvas.translate(cx, cy);
        canvas.scale(sc, sc);

        // Soft warm-ivory ambient halo
        pFill.setShader(null);
        pFill.setColor(MotionKit.scaleAlpha(Color.argb(46, 244, 238, 222), medAlpha));
        canvas.drawCircle(0f, 0f, 128f, pFill);

        // Outer delicate vinyl/ripple ring
        pStroke.setColor(MotionKit.scaleAlpha(Color.argb(115, 236, 230, 216), medAlpha));
        pStroke.setStrokeWidth(1.8f);
        canvas.drawCircle(0f, 0f, 114f, pStroke);

        // Warm ivory embossed squircle-circle medallion matching app icon
        pFill.setAlpha(Math.round(255f * medAlpha));
        pFill.setShader(new LinearGradient(
            -84f, -84f, 84f, 84f,
            Color.rgb(250, 247, 238), Color.rgb(235, 229, 214), Shader.TileMode.CLAMP
        ));
        canvas.drawCircle(0f, 0f, 84f, pFill);
        pFill.setShader(null);
        pFill.setAlpha(255);

        pStroke.setColor(MotionKit.scaleAlpha(Color.argb(145, 206, 200, 186), medAlpha));
        pStroke.setStrokeWidth(2.2f);
        canvas.drawCircle(0f, 0f, 84f, pStroke);

        // Inner embossed ring
        pStroke.setColor(MotionKit.scaleAlpha(Color.argb(95, 178, 174, 164), medAlpha));
        pStroke.setStrokeWidth(1.4f);
        canvas.drawCircle(0f, 0f, 64f, pStroke);

        // 1) Horizontal sea horizon line drawing outward from center
        float lineT = MotionKit.easeOutCubic(MotionKit.clamp01((morphT - 0.08f) / 0.44f));
        float horizonY = 10f;
        float lineHalf = 58f * lineT;
        if (lineHalf > 1f) {
            pStroke.setColor(MotionKit.scaleAlpha(Color.rgb(92, 104, 118), masterAlpha));
            pStroke.setStrokeWidth(2.2f);
            pStroke.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawLine(-lineHalf, horizonY, lineHalf, horizonY, pStroke);
            pStroke.setStrokeCap(Paint.Cap.BUTT);
        }

        // 2) Organic Morphing Island Silhouette rising from flat sea-line -> rolling 3-hump island!
        float riseRaw = MotionKit.clamp01((morphT - 0.16f) / 0.68f);
        if (riseRaw > 0.01f) {
            float riseH = MotionKit.easeOutBack(riseRaw, 1.25f);
            float spreadW = 0.50f + 0.50f * MotionKit.easeOutCubic(riseRaw);
            float waveMorph = (float) Math.sin(riseRaw * Math.PI) * 5.5f;

            float baseHalf = 40f * spreadW;
            float peakY = horizonY - 31f * riseH;
            float leftShoulderY = horizonY - (14f + waveMorph) * riseH;
            float rightShoulderY = horizonY - (16f - waveMorph * 0.7f) * riseH;

            clipPath.reset();
            clipPath.moveTo(-baseHalf, horizonY);
            clipPath.cubicTo(
                -baseHalf * 0.88f, horizonY - 5f * riseH,
                -baseHalf * 0.68f, leftShoulderY,
                -baseHalf * 0.44f, leftShoulderY - 3f * riseH
            );
            clipPath.cubicTo(
                -baseHalf * 0.24f, peakY + 2f * riseH,
                -baseHalf * 0.10f, peakY,
                0f, peakY
            );
            clipPath.cubicTo(
                baseHalf * 0.14f, peakY,
                baseHalf * 0.32f, rightShoulderY - 4f * riseH,
                baseHalf * 0.52f, rightShoulderY
            );
            clipPath.cubicTo(
                baseHalf * 0.76f, rightShoulderY + 4f * riseH,
                baseHalf * 0.90f, horizonY - 4f * riseH,
                baseHalf, horizonY
            );
            clipPath.close();

            pFill.setShader(null);
            pFill.setColor(MotionKit.scaleAlpha(Color.rgb(94, 106, 118), masterAlpha * MotionKit.clamp01(riseRaw * 2.2f)));
            canvas.drawPath(clipPath, pFill);
        }

        // 3) Serene secondary water-reflection line below horizon
        float reflT = MotionKit.easeOutCubic(MotionKit.clamp01((morphT - 0.34f) / 0.52f));
        float reflHalf = 44f * reflT;
        if (reflHalf > 1f) {
            pStroke.setColor(MotionKit.scaleAlpha(Color.argb(195, 104, 116, 130), masterAlpha));
            pStroke.setStrokeWidth(1.9f);
            pStroke.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawLine(-reflHalf, horizonY + 15f, reflHalf, horizonY + 15f, pStroke);
            pStroke.setStrokeCap(Paint.Cap.BUTT);
        }

        canvas.restore();

        // 4) Brand Title "听屿" + "l s l e o n" gliding gently into place below medallion
        float textT = MotionKit.easeOutCubic(MotionKit.clamp01((morphT - 0.30f) / 0.60f));
        float tAlpha = textT * masterAlpha;
        if (tAlpha > 0.02f) {
            float dy = 18f * (1f - textT);
            setText(42f, Typeface.BOLD, MotionKit.scaleAlpha(Color.rgb(248, 244, 234), tAlpha), Paint.Align.CENTER);
            canvas.drawText("听屿", cx, cy + 168f + dy, tp);
            setText(19f, Typeface.NORMAL, MotionKit.scaleAlpha(Color.rgb(174, 194, 216), tAlpha), Paint.Align.CENTER);
            canvas.drawText("l s l e o n", cx, cy + 204f + dy, tp);
        }
    }

    // ---- Ambient Fluid Background ----

    private void drawFluidBackground(Canvas canvas, boolean fullIntensity) {
        drawFluidBackground(canvas, fullIntensity, 1f);
    }

    private void drawFluidBackground(Canvas canvas, boolean fullIntensity, float orbIntensity) {
        pFill.setShader(null);
        pFill.setAlpha(255);
        if (!fullIntensity) {
            // Fast lightweight Browse Shell backdrop (cached shader + 1 subtle orb -> locked 60fps!)
            pFill.setShader(browseBgShader);
            canvas.drawRect(0, 0, W, H, pFill);
            pFill.setShader(null);
            drawGlowOrb(canvas, 1420f, 240f, 580f, withAlpha(curPrimary, 44));
            return;
        }

        // 1. Slowly breathing diagonal velvet base (bit-for-bit seamless with curDeep at orbT = 0!)
        float orbT = MotionKit.clamp01(orbIntensity);
        if (orbT <= 0.01f) {
            pFill.setColor(curDeep);
            canvas.drawRect(0, 0, W, H, pFill);
            return;
        }
        int baseMid = ArtworkPalette.lerpColor(curDeep, curSecondary, 0.44f * orbT);
        int baseEnd = ArtworkPalette.lerpColor(curDeep, curPrimary, 0.24f * orbT);
        float sway = 220f * (float) Math.sin(fluidPhase * 0.28f);
        pFill.setAlpha(255);
        pFill.setShader(new LinearGradient(
            -sway, 0f, W + sway, H,
            new int[]{curDeep, baseMid, baseEnd},
            new float[]{0f, 0.54f, 1f},
            Shader.TileMode.CLAMP
        ));
        canvas.drawRect(0, 0, W, H, pFill);
        pFill.setShader(null);

        // Compute iridescent analogous harmony color (+52° hue shift from curAccent, zero allocation)
        Color.colorToHSV(curAccent, tmpHsv);
        tmpHsv[0] = (tmpHsv[0] + 52f) % 360f;
        tmpHsv[1] = Math.min(0.88f, Math.max(0.42f, tmpHsv[1]));
        tmpHsv[2] = Math.min(0.86f, Math.max(0.52f, tmpHsv[2]));
        int harmonyColor = Color.HSVToColor(tmpHsv);

        // 2. Three sculpted rotating elliptical Aurora Silk Ribbons ("流动极光丝带")
        float breath = audio.isPlaying() ? (1f + 0.065f * (float) Math.sin(fluidPhase * 2.6f)) : 1f;
        float swell = 0.78f + 0.22f * orbT;

        float x1 = W * (0.26f + 0.15f * (float) Math.sin(fluidPhase * 0.54f));
        float y1 = H * (0.30f + 0.13f * (float) Math.cos(fluidPhase * 0.42f));
        float deg1 = 20f + 18f * (float) Math.sin(fluidPhase * 0.34f);
        drawAuroraRibbon(canvas, x1, y1, 520f * breath * swell, 1.65f, 0.78f, deg1,
            withAlpha(curPrimary, Math.round(178f * orbT)));

        float x2 = W * (0.74f + 0.14f * (float) Math.cos(fluidPhase * 0.46f + 1.3f));
        float y2 = H * (0.48f + 0.15f * (float) Math.sin(fluidPhase * 0.52f + 0.7f));
        float deg2 = -24f + 20f * (float) Math.cos(fluidPhase * 0.30f);
        drawAuroraRibbon(canvas, x2, y2, 480f * breath * swell, 1.58f, 0.72f, deg2,
            withAlpha(curAccent, Math.round(150f * orbT)));

        float x3 = W * (0.48f + 0.20f * (float) Math.sin(fluidPhase * 0.38f + 2.4f));
        float y3 = H * (0.76f + 0.11f * (float) Math.cos(fluidPhase * 0.48f + 1.8f));
        float deg3 = 12f - 22f * (float) Math.sin(fluidPhase * 0.26f);
        drawAuroraRibbon(canvas, x3, y3, 450f * breath * swell, 1.80f, 0.62f, deg3,
            withAlpha(harmonyColor, Math.round(118f * orbT)));
    }

    private void drawAuroraRibbon(
        Canvas canvas, float cx, float cy, float radius,
        float scaleX, float scaleY, float angleDeg, int color
    ) {
        if (Color.alpha(color) <= 2) return;
        canvas.save();
        canvas.translate(cx, cy);
        canvas.rotate(angleDeg);
        canvas.scale(scaleX, scaleY);
        pFill.setAlpha(255);
        pFill.setShader(new RadialGradient(
            0f, 0f, radius,
            new int[]{color, withAlpha(color, Color.alpha(color) * 2 / 5), Color.TRANSPARENT},
            new float[]{0f, 0.46f, 1f},
            Shader.TileMode.CLAMP
        ));
        canvas.drawCircle(0f, 0f, radius, pFill);
        pFill.setShader(null);
        canvas.restore();
    }

    private void drawGlowOrb(Canvas canvas, float cx, float cy, float radius, int color) {
        pFill.setAlpha(255);
        RadialGradient rg = new RadialGradient(
            cx, cy, radius,
            new int[]{color, withAlpha(color, Color.alpha(color) / 3), Color.TRANSPARENT},
            new float[]{0f, 0.48f, 1f},
            Shader.TileMode.CLAMP
        );
        pFill.setShader(rg);
        canvas.drawCircle(cx, cy, radius, pFill);
        pFill.setShader(null);
    }

    // ---- Browse Shell (Fixed v1.6.0 Glass Sidebar + Content Area) ----

    private float browseContentShiftX() {
        return 0f;
    }

    private void drawBrowseShell(Canvas canvas, boolean playing) {
        drawFluidBackground(canvas, false);

        canvas.save();
        canvas.clipRect(326f, 16, 1898, 948);
        if (detailPlaylist != null) {
            drawPlaylistDetail(canvas);
        } else {
            switch (activeTab) {
                case NAV_HOME: drawHomeTab(canvas); break;
                case NAV_EXPLORE: drawExploreTab(canvas); break;
                case NAV_SEARCH: drawSearchTab(canvas); break;
                case NAV_COVERFLOW: drawCoverFlowTab(canvas); break;
                case NAV_LIKED: drawLikedTab(canvas); break;
                case NAV_STATS: drawStatsTab(canvas); break;
                case NAV_MY_LIBRARY: drawMyLibraryTab(canvas); break;
                case NAV_SETTINGS: drawSettingsTab(canvas); break;
                default: drawHomeTab(canvas);
            }
        }
        canvas.restore();

        drawFloatingMiniPlayer(canvas, playing);
        drawSidebar(canvas);
    }

    private float sectionStagger(long startMs, int delayMs, int durationMs) {
        if (startMs <= 0L) return 1f;
        long elapsed = frameNowMs - startMs - delayMs;
        if (elapsed >= durationMs) return 1f;
        if (elapsed <= 0L) return 0f;
        return MotionKit.easeOutCubic(elapsed / (float) durationMs);
    }

    private void drawElasticHorizontalPill(
        Canvas canvas, MotionKit.ElasticPill pill,
        float top, float bottom, float radius,
        int fillColor, boolean focused, String pressKey
    ) {
        float a = MotionKit.clamp01(pill.alpha.value);
        if (a <= 0.02f) return;
        pill.computeStretched(tmpMotion3, 28f, 0.018f, 3.6f);
        float left = tmpMotion3[0];
        float right = tmpMotion3[1];
        float squeezeY = tmpMotion3[2];
        float ps = itemPressScale(pressKey, frameNowMs);

        canvas.save();
        float cx = (left + right) * 0.5f;
        float cy = (top + bottom) * 0.5f;
        float liftY = focused ? -2f : 0f;
        canvas.translate(cx, cy + liftY);
        canvas.scale(ps, ps);
        canvas.translate(-cx, -cy);

        if (focused) {
            tmpRect.set(left - 2f, top + squeezeY + 4f, right + 2f, bottom - squeezeY + 7f);
            pFill.setShader(null);
            pFill.setColor(MotionKit.scaleAlpha(Color.argb(95, 24, 98, 245), a));
            canvas.drawRoundRect(tmpRect, radius, radius, pFill);
        }

        tmpRect.set(left, top + squeezeY, right, bottom - squeezeY);
        pFill.setShader(null);
        pFill.setColor(MotionKit.scaleAlpha(fillColor, a));
        canvas.drawRoundRect(tmpRect, radius, radius, pFill);
        if (focused) {
            pStroke.setColor(MotionKit.scaleAlpha(Color.argb(235, 255, 255, 255), a));
            pStroke.setStrokeWidth(2.6f);
            canvas.drawRoundRect(tmpRect, radius, radius, pStroke);
        }
        canvas.restore();
    }

    private static float sidebarItemTop(int idx) {
        switch (idx) {
            case NAV_ACCOUNT: return 122f;
            case NAV_HOME: return 248f;
            case NAV_COVERFLOW: return 310f;
            case NAV_EXPLORE: return 372f;
            case NAV_SEARCH: return 434f;
            case NAV_LIKED: return 538f;
            case NAV_STATS: return 600f;
            case NAV_MY_LIBRARY: return 662f;
            case NAV_SETTINGS: return 724f;
            default: return 248f;
        }
    }

    private static float sidebarItemHeight(int idx) {
        return idx == NAV_ACCOUNT ? 78f : 54f;
    }

    /**
     * Restored classic v1.6.0 fixed frosted-glass sidebar with elastic sliding/stretching
     * blue selection pill, multi-platform account card, and update indicator badge.
     */
    private void drawSidebar(Canvas canvas) {
        tmpRect.set(28, 28, 304, 1052);
        pFill.setShader(null);
        pFill.setColor(Color.argb(205, 19, 24, 36));
        canvas.drawRoundRect(tmpRect, 28, 28, pFill);
        pStroke.setColor(Color.argb(28, 255, 255, 255));
        pStroke.setStrokeWidth(1.5f);
        canvas.drawRoundRect(tmpRect, 28, 28, pStroke);

        if (codaIconBitmap != null) {
            tmpRect.set(50, 50, 100, 100);
            drawRoundedBitmap(canvas, codaIconBitmap, tmpRect, 12);
        }
        setText(30, Typeface.BOLD, Color.rgb(248, 245, 236), Paint.Align.LEFT);
        canvas.drawText("听屿", 112, 85, tp);

        tmpRect.set(184, 60, 264, 88);
        pFill.setColor(Color.argb(46, 244, 238, 224));
        canvas.drawRoundRect(tmpRect, 10, 10, pFill);
        pStroke.setColor(Color.argb(85, 232, 226, 212));
        pStroke.setStrokeWidth(1.2f);
        canvas.drawRoundRect(tmpRect, 10, 10, pStroke);
        setText(15, Typeface.BOLD, Color.rgb(228, 234, 244), Paint.Align.CENTER);
        canvas.drawText("lsleon", 224, 79, tp);

        // Idle backdrop for Account card (underneath elastic sliding highlight)
        tmpRect.set(44, 122, 288, 200);
        pFill.setColor(Color.argb(115, 32, 40, 58));
        canvas.drawRoundRect(tmpRect, 18, 18, pFill);

        // 1) Active Tab Soft Ambient Elastic Pill + Glowing Left Accent Bar
        float actA = MotionKit.clamp01(sidebarActivePill.alpha.value);
        if (actA > 0.02f) {
            sidebarActivePill.computeStretched(tmpMotion3, 24f, 0.016f, 4.5f);
            float top = tmpMotion3[0];
            float bottom = tmpMotion3[1];
            float insetX = tmpMotion3[2];
            tmpRect.set(44f + insetX, top, 288f - insetX, bottom);
            pFill.setColor(MotionKit.scaleAlpha(Color.argb(46, 255, 255, 255), actA));
            canvas.drawRoundRect(tmpRect, 16, 16, pFill);

            float barPad = Math.max(10f, (bottom - top) * 0.22f);
            tmpRect.set(45f + insetX, top + barPad, 50f + insetX, bottom - barPad);
            pFill.setColor(MotionKit.scaleAlpha(Color.rgb(74, 158, 255), actA));
            canvas.drawRoundRect(tmpRect, 3f, 3f, pFill);
        }

        // 2) Focused Sidebar Elastic Selection Block (Slide + Directional Stretch + Squeeze + Rebound)
        float focA = MotionKit.clamp01(sidebarFocusPill.alpha.value);
        if (focA > 0.02f) {
            sidebarFocusPill.computeStretched(tmpMotion3, 42f, 0.032f, 9.5f);
            float top = tmpMotion3[0];
            float bottom = tmpMotion3[1];
            float squeezeX = tmpMotion3[2];
            float radius = (bottom - top) > 68f ? 18f : 16f;
            float ps = pressedItemKey.startsWith("sb:") ? MotionKit.pressScale(frameNowMs, pressStartMs) : 1f;
            float cx = 166f;
            float cy = (top + bottom) * 0.5f;

            canvas.save();
            canvas.translate(cx, cy);
            canvas.scale(ps, ps);
            canvas.translate(-cx, -cy);

            tmpRect.set(44f + squeezeX - 2f, top + 6f, 288f - squeezeX + 2f, bottom + 9f);
            pFill.setColor(MotionKit.scaleAlpha(Color.argb(92, 26, 102, 245), focA));
            canvas.drawRoundRect(tmpRect, radius, radius, pFill);

            tmpRect.set(44f + squeezeX, top, 288f - squeezeX, bottom);
            pFill.setAlpha(255);
            pFill.setShader(new LinearGradient(
                tmpRect.left, tmpRect.top, tmpRect.right, tmpRect.bottom,
                MotionKit.scaleAlpha(Color.rgb(52, 138, 255), focA),
                MotionKit.scaleAlpha(Color.rgb(28, 104, 240), focA),
                Shader.TileMode.CLAMP
            ));
            canvas.drawRoundRect(tmpRect, radius, radius, pFill);
            pFill.setShader(null);

            pStroke.setColor(MotionKit.scaleAlpha(Color.argb(235, 255, 255, 255), focA));
            pStroke.setStrokeWidth(2.4f);
            canvas.drawRoundRect(tmpRect, radius, radius, pStroke);
            canvas.restore();
        }

        // Multi-Platform Account Card Content (NAV_ACCOUNT = 0)
        boolean anyLogged = neteaseLoggedIn || qqLoggedIn || qishuiLoggedIn || kugouLoggedIn || kuwoLoggedIn;
        boolean accFocused = focusZone == FocusZone.SIDEBAR && sidebarFocus == NAV_ACCOUNT;
        float accFt = focusTracker.get("sb:0", accFocused);
        float accNudge = 3.5f * accFt;
        pFill.setColor(anyLogged ? Color.rgb(66, 214, 130) : Color.rgb(148, 160, 184));
        canvas.drawCircle(70 + accNudge, 161, 7, pFill);
        setText(18, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
        List<String> loggedPlatforms = new ArrayList<>();
        List<String> loggedNicks = new ArrayList<>();
        if (neteaseLoggedIn) {
            loggedPlatforms.add("网易云");
            loggedNicks.add(neteaseNickname);
        }
        if (qqLoggedIn) {
            loggedPlatforms.add("QQ");
            loggedNicks.add(qqNickname);
        }
        if (qishuiLoggedIn) {
            loggedPlatforms.add("汽水");
            loggedNicks.add(qishuiNickname);
        }
        if (kugouLoggedIn) {
            loggedPlatforms.add("酷狗");
            loggedNicks.add(kugouNickname);
        }
        if (kuwoLoggedIn) {
            loggedPlatforms.add("酷我");
            loggedNicks.add(kuwoNickname);
        }
        String accLine1;
        String accLine2;
        if (loggedPlatforms.isEmpty()) {
            accLine1 = "多平台扫码登录";
            accLine2 = "网易/QQ/汽水/酷狗/酷我";
        } else if (loggedPlatforms.size() == 1) {
            accLine1 = ellipsize(loggedPlatforms.get(0) + "：" + loggedNicks.get(0), 188);
            accLine2 = "按确认可再登其他平台";
        } else {
            accLine1 = ellipsize(TextUtils.join(" · ", loggedPlatforms), 188);
            accLine2 = ellipsize(TextUtils.join(" / ", loggedNicks), 188);
        }
        canvas.drawText(accLine1, 88 + accNudge, 155, tp);
        setText(14, Typeface.NORMAL, Color.argb(195, 224, 234, 252), Paint.Align.LEFT);
        canvas.drawText(accLine2, 88 + accNudge, 181, tp);

        setText(15, Typeface.BOLD, Color.argb(135, 186, 200, 224), Paint.Align.LEFT);
        canvas.drawText("音乐", 54, 234, tp);

        drawSidebarItem(canvas, NAV_HOME, 248, "推荐", "●");
        drawSidebarItem(canvas, NAV_COVERFLOW, 310, "Cover Flow", "❐");
        drawSidebarItem(canvas, NAV_EXPLORE, 372, "探索与榜单", "◈");
        drawSidebarItem(canvas, NAV_SEARCH, 434, "聚合搜索", "⌕");

        setText(15, Typeface.BOLD, Color.argb(135, 186, 200, 224), Paint.Align.LEFT);
        canvas.drawText("我的", 54, 524, tp);

        drawSidebarItem(canvas, NAV_LIKED, 538, "喜欢与历史", "♡");
        drawSidebarItem(canvas, NAV_STATS, 600, "听歌统计", "◔");
        drawSidebarItem(canvas, NAV_MY_LIBRARY, 662, "歌单与本地", "♪");
        drawSidebarItem(canvas, NAV_SETTINGS, 724, "音源与设置", "⚙");

        tmpRect.set(44, 868, 288, 1028);
        pFill.setColor(Color.argb(95, 255, 255, 255));
        canvas.drawRoundRect(tmpRect, 18, 18, pFill);
        pFill.setColor(Color.argb(215, 14, 18, 28));
        tmpRect.inset(1.2f, 1.2f);
        canvas.drawRoundRect(tmpRect, 17, 17, pFill);

        setText(15, Typeface.BOLD, Color.rgb(122, 184, 255), Paint.Align.LEFT);
        canvas.drawText(client.getSourceMode().label, 60, 902, tp);
        setText(14, Typeface.NORMAL, Color.argb(190, 205, 218, 238), Paint.Align.LEFT);
        canvas.drawText("音质：" + client.getPreferredQuality().label, 60, 932, tp);
        canvas.drawText("AMLL 逐字：" + (client.isAmllEnabled() ? "已开启" : "关闭"), 60, 960, tp);
        setText(13, Typeface.NORMAL, availableUpdate != null ? Color.rgb(92, 232, 152) : Color.argb(145, 178, 194, 218), Paint.Align.LEFT);
        String verFooter = availableUpdate != null
            ? ("有新版本 v" + availableUpdate.versionName + " · 去设置更新")
            : ("v" + appVersionText + " · 菜单键换源");
        canvas.drawText(ellipsize(verFooter, 212f), 60, 998, tp);
    }

    private void drawSidebarItem(Canvas canvas, int idx, float top, String title, String glyph) {
        boolean selected = activeTab == idx && detailPlaylist == null;
        boolean focused = focusZone == FocusZone.SIDEBAR && sidebarFocus == idx;
        float ft = focusTracker.get("sb:" + idx, focused);
        float nudgeX = 4.5f * ft;
        float ps = itemPressScale("sb:" + idx, frameNowMs);

        int baseIcon = selected ? Color.rgb(92, 168, 255) : Color.argb(175, 198, 210, 230);
        int baseText = selected ? Color.WHITE : Color.argb(200, 208, 218, 236);
        int iconColor = MotionKit.lerpColor(baseIcon, Color.WHITE, ft);
        int textColor = MotionKit.lerpColor(baseText, Color.WHITE, ft);

        canvas.save();
        float cx = 166f;
        float cy = top + 27f;
        if (ps != 1f) {
            canvas.translate(cx, cy);
            canvas.scale(ps, ps);
            canvas.translate(-cx, -cy);
        }
        setText(21, Typeface.BOLD, iconColor, Paint.Align.CENTER);
        canvas.drawText(glyph, 74 + nudgeX, top + 34, tp);
        setText(20, (focused || selected) ? Typeface.BOLD : Typeface.NORMAL, textColor, Paint.Align.LEFT);
        canvas.drawText(title, 102 + nudgeX, top + 34, tp);
        if (idx == NAV_SETTINGS && availableUpdate != null) {
            pFill.setShader(null);
            pFill.setColor(Color.rgb(66, 224, 138));
            canvas.drawCircle(266 + nudgeX, top + 27, 5.5f, pFill);
        }
        canvas.restore();
    }

    // ---- Tab 1: Home Discovery ----

    private void drawHomeTab(Canvas canvas) {
        float hdrT = sectionStagger(pageEnterMs, 0, 260);
        setText(34, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, hdrT), Paint.Align.LEFT);
        canvas.drawText("推荐", 344, 70 + 14f * (1f - hdrT), tp);
        setText(16, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(165, 196, 212, 238), hdrT), Paint.Align.RIGHT);
        canvas.drawText(statusBanner, 1876, 66 + 14f * (1f - hdrT), tp);

        // 5 Hero Cards (staggered entrance + restrained hover lift + soft elevation shadow + press feedback)
        String qqSub = qqLoggedIn
            ? (qqUserPlaylists.isEmpty() ? "直达我的 QQ 红心歌单" : ("已同步 · " + qqUserPlaylists.get(0).name))
            : "扫码同步 QQ 红心歌单";
        Models.QishuiFeedMode qsMode = client.getQishuiFeedMode();
        String[] heroTitles = {
            "QQ 我喜欢",
            "QQ 猜你喜欢",
            "每日推荐",
            "汽水 · " + qsMode.label,
            "原唱聚合搜索"
        };
        String[] heroSubs = {
            qqSub,
            "QQ 官方实时推荐 · 每次换新歌",
            "网易云按品味每日定制",
            "默认 / 新鲜 / DJ / 国风 实时流",
            "拼音键盘 · 四平台原唱"
        };
        int[][] heroGrad = {
            {Color.rgb(30, 190, 122), Color.rgb(16, 102, 74)},
            {Color.rgb(18, 172, 166), Color.rgb(18, 84, 118)},
            {Color.rgb(218, 56, 78), Color.rgb(122, 28, 62)},
            {Color.rgb(66, 112, 238), Color.rgb(34, 52, 136)},
            {Color.rgb(214, 116, 40), Color.rgb(134, 48, 28)}
        };
        float heroW = 294f;
        float heroGap = 15.5f;
        int focusedHeroPass = -1;
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < heroTitles.length; i++) {
                boolean focused = focusZone == FocusZone.CONTENT && homeSection == 0 && homeHeroIdx == i;
                if (pass == 0 && focused) {
                    focusedHeroPass = i;
                    continue;
                }
                if (pass == 1 && i != focusedHeroPass) continue;

                float appear = sectionStagger(pageEnterMs, i * 40, 290);
                if (appear <= 0.01f) continue;

                String hKey = "hero:" + i;
                float ft = focusTracker.get(hKey, focused);
                float ps = itemPressScale(hKey, frameNowMs);
                float x = 344 + i * (heroW + heroGap);
                float y = 92 + 24f * (1f - appear);
                float liftY = -5.5f * ft;
                float scale = (0.965f + 0.035f * appear) * (1f + 0.026f * ft) * ps;
                float cx = x + heroW * 0.5f;
                float cy = y + 62f;

                canvas.save();
                canvas.translate(cx, cy + liftY);
                canvas.scale(scale, scale);
                canvas.translate(-cx, -cy);

                // Elevated drop shadow growing gently on hover
                if (ft > 0.02f) {
                    tmpRect.set(x - 2f, y + 6f + 8f * ft, x + heroW + 2f, y + 124 + 8f + 9f * ft);
                    pFill.setShader(null);
                    pFill.setColor(MotionKit.scaleAlpha(Color.argb(Math.round(98f * ft), 0, 0, 0), appear));
                    canvas.drawRoundRect(tmpRect, 22, 22, pFill);
                }

                tmpRect.set(x, y, x + heroW, y + 124);
                pFill.setAlpha(255);
                pFill.setShader(new LinearGradient(
                    x, y, x + heroW, y + 124,
                    MotionKit.scaleAlpha(heroGrad[i][0], appear),
                    MotionKit.scaleAlpha(heroGrad[i][1], appear),
                    Shader.TileMode.CLAMP
                ));
                canvas.drawRoundRect(tmpRect, 20, 20, pFill);
                pFill.setShader(null);

                // Subtle top specular sheen on focus
                if (ft > 0.02f) {
                    pFill.setColor(MotionKit.scaleAlpha(Color.argb(Math.round(28f * ft), 255, 255, 255), appear));
                    canvas.drawRoundRect(x + 2, y + 2, x + heroW - 2, y + 58, 18, 18, pFill);
                    drawFocusRingAlpha(canvas, tmpRect, 20, ft * appear);
                }

                setText(24, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, appear), Paint.Align.LEFT);
                canvas.drawText(heroTitles[i], x + 22, y + 54, tp);
                setText(15, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(225, 245, 248, 255), appear), Paint.Align.LEFT);
                canvas.drawText(ellipsize(heroSubs[i], heroW - 40), x + 22, y + 88, tp);
                canvas.restore();
            }
        }

        // Section 1: Multi-Platform Recommended Playlists Header + Elastic Sliding Platform Switcher Pills
        float sec1T = sectionStagger(pageEnterMs, 75, 280);
        setText(24, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, sec1T), Paint.Align.LEFT);
        canvas.drawText("推荐歌单", 344, 266 + 12f * (1f - sec1T), tp);

        int[] tabColors = {
            Color.rgb(38, 122, 255),
            Models.Platform.NETEASE.color,
            Models.Platform.QQ.color,
            Models.Platform.QISHUI.color
        };
        float[] tabLeft = new float[HOME_PL_TABS.length];
        float[] tabW = new float[HOME_PL_TABS.length];
        float px = 466f;
        setText(16, Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
        for (int i = 0; i < HOME_PL_TABS.length; i++) {
            float pw = tp.measureText(HOME_PL_TABS[i]) + 34f;
            tabLeft[i] = px;
            tabW[i] = pw;
            px += pw + 12f;
        }
        boolean tabAreaFocused = focusZone == FocusZone.CONTENT && homeSection == 1 && !homeRefreshFocused;
        homePlTabPill.setTarget(tabLeft[homePlaylistTab], tabW[homePlaylistTab], sec1T);

        // Unselected pill bases
        for (int i = 0; i < HOME_PL_TABS.length; i++) {
            tmpRect.set(tabLeft[i], 238, tabLeft[i] + tabW[i], 276);
            pFill.setColor(MotionKit.scaleAlpha(Color.argb(34, 255, 255, 255), sec1T));
            canvas.drawRoundRect(tmpRect, 19, 19, pFill);
        }
        // Elastic sliding pill across platform tabs!
        int activeTabColor = tabAreaFocused ? Color.rgb(38, 122, 255) : withAlpha(tabColors[homePlaylistTab], 215);
        drawElasticHorizontalPill(canvas, homePlTabPill, 238, 276, 19, activeTabColor, tabAreaFocused, "hpl_tab:" + homePlaylistTab);

        // Labels on top of elastic pill
        for (int i = 0; i < HOME_PL_TABS.length; i++) {
            boolean sel = homePlaylistTab == i;
            setText(16, Typeface.BOLD, MotionKit.scaleAlpha(sel ? Color.WHITE : Color.argb(210, 224, 234, 250), sec1T), Paint.Align.CENTER);
            canvas.drawText(HOME_PL_TABS[i], tabLeft[i] + tabW[i] * 0.5f, 263f, tp);
        }

        // Sleek "↻ 换一批" Refresh Recommended Playlists Pill directly beside platform tabs!
        float refLeft = px + 8f;
        float refW = 108f;
        boolean refFoc = focusZone == FocusZone.CONTENT && homeSection == 1 && homeRefreshFocused;
        float refFt = focusTracker.get("hpl_ref", refFoc);
        float refPs = itemPressScale("hpl_ref", frameNowMs);
        canvas.save();
        canvas.translate(refLeft + refW * 0.5f, 257f - 2f * refFt);
        canvas.scale((1f + 0.03f * refFt) * refPs, (1f + 0.03f * refFt) * refPs);
        canvas.translate(-(refLeft + refW * 0.5f), -257f);
        tmpRect.set(refLeft, 238, refLeft + refW, 276);
        int refBg = MotionKit.lerpColor(Color.argb(46, 56, 182, 148), Color.rgb(34, 166, 124), refFt);
        pFill.setColor(MotionKit.scaleAlpha(refBg, sec1T));
        canvas.drawRoundRect(tmpRect, 19, 19, pFill);
        if (refFt > 0.02f) drawFocusRingAlpha(canvas, tmpRect, 19, refFt * sec1T);
        setText(15.5f, Typeface.BOLD, MotionKit.scaleAlpha(refFt > 0.5f ? Color.WHITE : Color.rgb(142, 236, 200), sec1T), Paint.Align.CENTER);
        canvas.drawText("↻ 换一批", tmpRect.centerX(), 262.5f, tp);
        canvas.restore();

        setText(15, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(145, 195, 210, 232), sec1T), Paint.Align.RIGHT);
        canvas.drawText("← → 切换三平台 / 换一批 · OK 进入歌单", 1876, 264 + 10f * (1f - sec1T), tp);

        // Section 2: 5-Column Recommended Playlist Cards (Smooth Horizontal Scroll + Scroll Reveal + Subtle Hover Lift!)
        List<Models.Playlist> activePls = getActiveHomePlaylists();
        int visibleCards = 5;
        float cardSize = 290f;
        float cardGap = 20f;
        float stepX = cardSize + cardGap;
        if (activePls.isEmpty()) {
            setText(18, Typeface.NORMAL, Color.argb(140, 200, 212, 232), Paint.Align.LEFT);
            canvas.drawText("正在加载 " + HOME_PL_TABS[homePlaylistTab] + " 歌单...", 344, 360, tp);
        } else {
            homePlaylistIdx = clampInt(homePlaylistIdx, 0, activePls.size() - 1);
            if (homePlaylistIdx < homePlaylistScroll) homePlaylistScroll = homePlaylistIdx;
            if (homePlaylistIdx >= homePlaylistScroll + visibleCards) homePlaylistScroll = homePlaylistIdx - visibleCards + 1;
            homePlScrollMotion.syncViewport(homePlaylistScroll, visibleCards, frameNowMs);

            float animStart = homePlScrollMotion.scrollSpring.value;
            int firstIdx = Math.max(0, (int) Math.floor(animStart) - 1);
            int lastIdx = Math.min(activePls.size() - 1, (int) Math.ceil(animStart) + visibleCards);

            canvas.save();
            canvas.clipRect(330, 272, 1894, 656);
            int focusedCardIdx = -1;
            for (int pass = 0; pass < 2; pass++) {
                for (int idx = firstIdx; idx <= lastIdx; idx++) {
                    boolean focused = focusZone == FocusZone.CONTENT && homeSection == 2 && homePlaylistIdx == idx;
                    if (pass == 0 && focused) {
                        focusedCardIdx = idx;
                        continue;
                    }
                    if (pass == 1 && idx != focusedCardIdx) continue;

                    Models.Playlist pl = activePls.get(idx);
                    float cx = 344f + (idx - animStart) * stepX;
                    float cy = 292f;
                    int slot = idx - homePlaylistScroll;
                    homePlScrollMotion.evaluate(idx, slot, frameNowMs, 28f, 75, 44, tmpMotion3);
                    float appearA = tmpMotion3[0];
                    float slideOff = tmpMotion3[1];
                    float appearScale = tmpMotion3[2];

                    // Soft edge fade when cards glide past left/right boundaries
                    float edgeA = 1f;
                    if (cx < 344f) edgeA = MotionKit.clamp01(1f - (344f - cx) / (cardSize * 0.75f));
                    else if (cx + cardSize > 1874f) edgeA = MotionKit.clamp01(1f - (cx + cardSize - 1874f) / (cardSize * 0.75f));
                    float totalA = appearA * edgeA;
                    if (totalA <= 0.01f) continue;

                    // During initial cascade slide vertically (+Y); during horizontal scroll reveal glide along X + slight Y!
                    boolean isCascade = (frameNowMs - homePlScrollMotion.cascadeStartMs) < 750L;
                    float dx = isCascade ? 0f : slideOff * 0.9f;
                    float dy = isCascade ? slideOff : Math.abs(slideOff) * 0.42f;
                    drawPlaylistCard(canvas, pl, cx + dx, cy + dy, cardSize, focused,
                        "hpl:" + homePlaylistTab + ":" + idx, totalA, appearScale);
                }
            }
            canvas.restore();
        }

        // Section 3: Recommended Single Tracks (3x3 with staggered wave entrance + subtle hover lift)
        float sec3T = sectionStagger(pageEnterMs, 150, 280);
        setText(24, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, sec3T), Paint.Align.LEFT);
        canvas.drawText("根据你的品味推荐单曲", 344, 672 + 12f * (1f - sec3T), tp);

        float colW = 498f;
        float colGap = 19f;
        float rowH = 74f;
        float rowGap = 10f;
        int songCount = Math.min(9, homeNewSongs.size());
        if (songCount == 0) {
            setText(18, Typeface.NORMAL, Color.argb(140, 200, 212, 232), Paint.Align.LEFT);
            canvas.drawText(homeDiscoverySettled ? "暂无推荐单曲 · 可点击上方「换一批」重试" : "正在加载推荐单曲...", 344, 730, tp);
        } else {
            int focusedSong = -1;
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < songCount; i++) {
                    boolean focused = focusZone == FocusZone.CONTENT && homeSection == 3 && homeSongIdx == i;
                    if (pass == 0 && focused) {
                        focusedSong = i;
                        continue;
                    }
                    if (pass == 1 && i != focusedSong) continue;

                    int col = i / 3;
                    int row = i % 3;
                    float appear = sectionStagger(pageEnterMs, 165 + (row * 2 + col) * 32, 280);
                    if (appear <= 0.01f) continue;
                    float sx = 344 + col * (colW + colGap);
                    float sy = 692 + row * (rowH + rowGap) + 20f * (1f - appear);
                    drawCompactSongCell(canvas, homeNewSongs.get(i), sx, sy, colW, rowH, focused,
                        "hsong:" + i, appear, 0.968f + 0.032f * appear);
                }
            }
        }
    }

    private void drawPlaylistCard(
        Canvas canvas, Models.Playlist pl, float x, float y, float size,
        boolean focused, String animKey, float alpha, float baseScale
    ) {
        if (alpha <= 0.01f) return;
        float ft = focusTracker.get(animKey, focused);
        float ps = itemPressScale(animKey, frameNowMs);

        // Restrained, refined hover lift: -6.5px vertical lift & +3.0% scale ("不要太夸张，合适就好")
        float liftY = -6.5f * ft;
        float scale = baseScale * (1f + 0.030f * ft) * ps;
        float cx = x + size * 0.5f;
        float cy = y + size * 0.5f;

        canvas.save();
        canvas.translate(cx, cy + liftY);
        canvas.scale(scale, scale);
        canvas.translate(-cx, -cy);

        // Soft multi-layer elevation shadow growing smoothly on hover
        tmpRect.set(x - 2f * ft, y + 6f + 11f * ft, x + size + 2f * ft, y + size + 9f + 12f * ft);
        pFill.setShader(null);
        pFill.setColor(MotionKit.scaleAlpha(Color.argb(Math.round(36f + 86f * ft), 0, 0, 0), alpha));
        canvas.drawRoundRect(tmpRect, 24, 24, pFill);

        if (ft > 0.02f) {
            tmpRect.set(x - 4f, y - 2f, x + size + 4f, y + size + 5f);
            pFill.setColor(MotionKit.scaleAlpha(Color.argb(Math.round(58f * ft), 58, 148, 255), alpha));
            canvas.drawRoundRect(tmpRect, 25, 25, pFill);
        }

        tmpRect.set(x, y, x + size, y + size);
        Bitmap cover = host.lookupBitmap(pl.coverUrl);
        if (cover != null) {
            pBitmap.setAlpha(Math.round(255f * alpha));
            if (ft > 0.01f) {
                // Subtle editorial cover micro-zoom inside rounded frame on hover
                canvas.save();
                clipPath.reset();
                clipPath.addRoundRect(tmpRect, 22, 22, Path.Direction.CW);
                canvas.clipPath(clipPath);
                float imgZoom = 1f + 0.035f * ft;
                canvas.translate(cx, cy);
                canvas.scale(imgZoom, imgZoom);
                canvas.translate(-cx, -cy);
                drawRoundedBitmap(canvas, cover, tmpRect, 0);
                canvas.restore();
            } else {
                drawRoundedBitmap(canvas, cover, tmpRect, 22);
            }
            pBitmap.setAlpha(255);
        } else if ("radar".equals(pl.kind) || "qishui_mode".equals(pl.kind) || "qq_guess".equals(pl.id)) {
            drawDynamicFeedCoverArt(canvas, pl, tmpRect, 22, alpha);
        } else {
            pFill.setColor(MotionKit.scaleAlpha(Color.rgb(28, 36, 54), alpha));
            canvas.drawRoundRect(tmpRect, 22, 22, pFill);
            setText(48, Typeface.BOLD, MotionKit.scaleAlpha(Color.argb(90, 255, 255, 255), alpha), Paint.Align.CENTER);
            canvas.drawText("♪", x + size / 2f, y + size / 2f + 16, tp);
        }

        // Platform badge pill on top-left corner
        if (pl.platform != null) {
            setText(13, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, alpha), Paint.Align.CENTER);
            float bw = tp.measureText(pl.platform.label) + 18f;
            tmpRect2.set(x + 12, y + 12, x + 12 + bw, y + 36);
            pFill.setColor(MotionKit.scaleAlpha(withAlpha(pl.platform.color, 215), alpha));
            canvas.drawRoundRect(tmpRect2, 12, 12, pFill);
            canvas.drawText(pl.platform.label, tmpRect2.centerX(), tmpRect2.centerY() + 4.5f, tp);
        }

        String countText = pl.formattedPlayCount();
        if (!countText.isEmpty()) {
            setText(14, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, alpha), Paint.Align.RIGHT);
            float tw = tp.measureText("▶ " + countText);
            tmpRect2.set(x + size - tw - 26, y + 12, x + size - 12, y + 38);
            pFill.setColor(MotionKit.scaleAlpha(Color.argb(150, 10, 14, 22), alpha));
            canvas.drawRoundRect(tmpRect2, 13, 13, pFill);
            canvas.drawText("▶ " + countText, tmpRect2.right - 10, tmpRect2.top + 18, tp);
        }

        // Visible Customized / Official Mode Subtitle Ribbon along bottom of cover so users immediately see why it's recommended!
        if (pl.subtitle != null && !pl.subtitle.isEmpty()) {
            boolean customTag = pl.subtitle.contains("定制") || pl.subtitle.contains("喜欢")
                || pl.subtitle.contains("个性") || pl.subtitle.contains("官方")
                || pl.subtitle.contains("实时") || pl.subtitle.contains("模式")
                || pl.subtitle.contains("场景");
            String tagLabel = customTag ? ("✦ " + pl.subtitle) : pl.subtitle;
            setText(12.5f, customTag ? Typeface.BOLD : Typeface.NORMAL,
                MotionKit.scaleAlpha(customTag ? Color.rgb(172, 246, 224) : Color.argb(226, 232, 240, 252), alpha),
                Paint.Align.LEFT);
            String fitTag = ellipsize(tagLabel, size - 36f);
            float tagW = Math.min(size - 20f, tp.measureText(fitTag) + 20f);
            tmpRect2.set(x + 10f, y + size - 36f, x + 10f + tagW, y + size - 10f);
            pFill.setShader(null);
            pFill.setColor(MotionKit.scaleAlpha(customTag ? Color.argb(192, 12, 34, 44) : Color.argb(156, 10, 14, 24), alpha));
            canvas.drawRoundRect(tmpRect2, 13f, 13f, pFill);
            canvas.drawText(fitTag, tmpRect2.left + 10f, tmpRect2.top + 17.5f, tp);
        }

        if (ft > 0.02f) {
            drawFocusRingAlpha(canvas, tmpRect, 22, ft * alpha);
        }

        int titleColor = MotionKit.lerpColor(Color.argb(232, 232, 240, 252), Color.WHITE, ft);
        setText(18, ft > 0.45f ? Typeface.BOLD : Typeface.NORMAL, MotionKit.scaleAlpha(titleColor, alpha), Paint.Align.LEFT);
        drawWrappedLines(canvas, pl.name, x + 4, y + size + 26, size - 8, 23, 2);
        canvas.restore();
    }

    private void drawDynamicFeedCoverArt(Canvas canvas, Models.Playlist pl, RectF rect, float radius, float alpha) {
        int c1;
        int c2;
        String glyph;
        String headline;
        String id = pl.id == null ? "" : pl.id;
        if ("qq_guess".equals(id)) {
            c1 = Color.rgb(22, 186, 142);
            c2 = Color.rgb(14, 72, 92);
            glyph = "✦";
            headline = "猜你喜欢";
        } else if ("qishui_mode:fresh".equals(id)) {
            c1 = Color.rgb(28, 198, 148);
            c2 = Color.rgb(16, 94, 88);
            glyph = "✧";
            headline = "新鲜模式";
        } else if ("qishui_mode:dj".equals(id)) {
            c1 = Color.rgb(122, 74, 246);
            c2 = Color.rgb(34, 30, 104);
            glyph = "◈";
            headline = "DJ 模式";
        } else if ("qishui_mode:guofeng".equals(id)) {
            c1 = Color.rgb(196, 62, 74);
            c2 = Color.rgb(84, 30, 48);
            glyph = "❖";
            headline = "国风雅韵";
        } else if ("qishui_mode:default".equals(id)) {
            c1 = Color.rgb(14, 168, 188);
            c2 = Color.rgb(18, 66, 112);
            glyph = "♪";
            headline = "默认推荐";
        } else if (pl.platform == Models.Platform.QQ) {
            c1 = Color.rgb(24, 174, 114);
            c2 = Color.rgb(12, 66, 56);
            glyph = "◎";
            headline = "私人雷达";
        } else if (pl.platform == Models.Platform.QISHUI) {
            c1 = Color.rgb(12, 166, 164);
            c2 = Color.rgb(10, 56, 78);
            glyph = "◎";
            headline = "私人雷达";
        } else {
            c1 = Color.rgb(212, 56, 70);
            c2 = Color.rgb(78, 20, 40);
            glyph = "◎";
            headline = "私人雷达";
        }

        pFill.setAlpha(255);
        pFill.setShader(new LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            MotionKit.scaleAlpha(c1, alpha),
            MotionKit.scaleAlpha(c2, alpha),
            Shader.TileMode.CLAMP
        ));
        canvas.drawRoundRect(rect, radius, radius, pFill);
        pFill.setShader(null);

        // Decorative concentric acoustic wave rings
        float cx = rect.centerX();
        float cy = rect.centerY() - rect.height() * 0.08f;
        pStroke.setStrokeWidth(2f);
        for (int r = 1; r <= 3; r++) {
            pStroke.setColor(MotionKit.scaleAlpha(Color.argb(56 - r * 12, 255, 255, 255), alpha));
            canvas.drawCircle(cx, cy, rect.width() * (0.12f * r), pStroke);
        }
        setText(Math.max(36f, rect.width() * 0.17f), Typeface.BOLD, MotionKit.scaleAlpha(Color.argb(240, 255, 255, 255), alpha), Paint.Align.CENTER);
        canvas.drawText(glyph, cx, cy + rect.width() * 0.06f, tp);
        setText(Math.max(20f, rect.width() * 0.088f), Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, alpha), Paint.Align.CENTER);
        canvas.drawText(headline, cx, rect.bottom - rect.height() * 0.20f, tp);
    }

    private void drawCompactSongCell(
        Canvas canvas, Models.Track track, float x, float y, float w, float h,
        boolean focused, String animKey, float alpha, float baseScale
    ) {
        if (alpha <= 0.01f) return;
        float ft = focusTracker.get(animKey, focused);
        float ps = itemPressScale(animKey, frameNowMs);
        float liftY = -3.5f * ft;
        float scale = baseScale * (1f + 0.018f * ft) * ps;
        float cx = x + w * 0.5f;
        float cy = y + h * 0.5f;

        canvas.save();
        canvas.translate(cx, cy + liftY);
        canvas.scale(scale, scale);
        canvas.translate(-cx, -cy);

        if (ft > 0.02f) {
            tmpRect.set(x, y + 5f + 5f * ft, x + w, y + h + 6f + 6f * ft);
            pFill.setShader(null);
            pFill.setColor(MotionKit.scaleAlpha(Color.argb(Math.round(82f * ft), 0, 0, 0), alpha));
            canvas.drawRoundRect(tmpRect, 16, 16, pFill);
        }

        tmpRect.set(x, y, x + w, y + h);
        boolean isCurrent = isCurrentTrack(track);
        int idleColor = isCurrent ? Color.argb(68, 56, 142, 255) : Color.argb(115, 24, 30, 44);
        int bgColor = MotionKit.lerpColor(idleColor, Color.argb(235, 36, 114, 245), ft);
        pFill.setColor(MotionKit.scaleAlpha(bgColor, alpha));
        canvas.drawRoundRect(tmpRect, 16, 16, pFill);
        if (ft > 0.02f) {
            pStroke.setColor(MotionKit.scaleAlpha(Color.WHITE, ft * alpha));
            pStroke.setStrokeWidth(2.4f);
            canvas.drawRoundRect(tmpRect, 16, 16, pStroke);
        }

        tmpRect2.set(x + 10, y + 10, x + 64, y + 64);
        Bitmap cover = host.lookupBitmap(track.coverUrl);
        if (cover != null) {
            pBitmap.setAlpha(Math.round(255f * alpha));
            drawRoundedBitmap(canvas, cover, tmpRect2, 10);
            pBitmap.setAlpha(255);
        } else {
            pFill.setColor(MotionKit.scaleAlpha(Color.rgb(36, 46, 68), alpha));
            canvas.drawRoundRect(tmpRect2, 10, 10, pFill);
            setText(22, Typeface.BOLD, MotionKit.scaleAlpha(Color.argb(130, 255, 255, 255), alpha), Paint.Align.CENTER);
            canvas.drawText("♪", tmpRect2.centerX(), tmpRect2.centerY() + 8, tp);
        }

        float textMax = w - 150;
        setText(19, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, alpha), Paint.Align.LEFT);
        canvas.drawText(ellipsize(track.name, textMax), x + 78, y + 34, tp);
        int artistColor = MotionKit.lerpColor(Color.argb(165, 190, 204, 228), Color.argb(238, 242, 248, 255), ft);
        setText(15, Typeface.NORMAL, MotionKit.scaleAlpha(artistColor, alpha), Paint.Align.LEFT);
        canvas.drawText(ellipsize(track.artist, textMax), x + 78, y + 57, tp);

        setText(14, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(190, 220, 230, 246), alpha), Paint.Align.RIGHT);
        canvas.drawText(track.formattedDuration(), x + w - 16, y + 43, tp);
        canvas.restore();
    }

    // ---- Tab 2: Explore & Charts ----

    private void drawExploreTab(Canvas canvas) {
        float hdrT = sectionStagger(pageEnterMs, 0, 260);
        setText(34, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, hdrT), Paint.Align.LEFT);
        canvas.drawText("探索与榜单", 344, 72 + 14f * (1f - hdrT), tp);

        float[] catLeft = new float[EXPLORE_CATS.length];
        float[] catW = new float[EXPLORE_CATS.length];
        float px = 344f;
        setText(18, Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
        for (int i = 0; i < EXPLORE_CATS.length; i++) {
            float pw = tp.measureText(EXPLORE_CATS[i]) + 40f;
            catLeft[i] = px;
            catW[i] = pw;
            px += pw + 14f;
        }
        boolean catFocused = focusZone == FocusZone.CONTENT && exploreFocusArea == 0;
        exploreCatPill.setTarget(catLeft[exploreCatIdx], catW[exploreCatIdx], hdrT);

        for (int i = 0; i < EXPLORE_CATS.length; i++) {
            tmpRect.set(catLeft[i], 98, catLeft[i] + catW[i], 144);
            pFill.setColor(MotionKit.scaleAlpha(Color.argb(32, 255, 255, 255), hdrT));
            canvas.drawRoundRect(tmpRect, 23, 23, pFill);
        }
        drawElasticHorizontalPill(canvas, exploreCatPill, 98, 144, 23,
            catFocused ? Color.rgb(38, 122, 255) : Color.argb(82, 255, 255, 255),
            catFocused, "ex_cat:" + exploreCatIdx);
        for (int i = 0; i < EXPLORE_CATS.length; i++) {
            boolean sel = exploreCatIdx == i;
            setText(18, Typeface.BOLD, MotionKit.scaleAlpha(sel ? Color.WHITE : Color.argb(210, 224, 234, 250), hdrT), Paint.Align.CENTER);
            canvas.drawText(EXPLORE_CATS[i], catLeft[i] + catW[i] * 0.5f, 127f, tp);
        }

        int cols = 5;
        float cardSize = 290f;
        float gapX = 20f;
        float rowStep = 368f;
        if (explorePlaylists.isEmpty()) {
            setText(20, Typeface.NORMAL, Color.argb(150, 200, 212, 232), Paint.Align.LEFT);
            canvas.drawText("正在加载歌单广场...", 344, 240, tp);
            return;
        }
        int totalRows = (explorePlaylists.size() + cols - 1) / cols;
        int curRow = exploreGridIdx / cols;
        if (curRow < exploreScrollRow) exploreScrollRow = curRow;
        if (curRow >= exploreScrollRow + 2) exploreScrollRow = curRow - 1;
        exploreGridMotion.syncViewport(exploreScrollRow, 2, frameNowMs);

        float animRow = exploreGridMotion.scrollSpring.value;
        int firstRow = Math.max(0, (int) Math.floor(animRow) - 1);
        int lastRow = Math.min(totalRows - 1, (int) Math.ceil(animRow) + 2);

        canvas.save();
        canvas.clipRect(328, 160, 1894, 944);
        int focusedIdx = -1;
        for (int pass = 0; pass < 2; pass++) {
            for (int r = firstRow; r <= lastRow; r++) {
                float baseCy = 178f + (r - animRow) * rowStep;
                float edgeA = 1f;
                if (baseCy < 178f) edgeA = MotionKit.clamp01(1f - (178f - baseCy) / (rowStep * 0.65f));
                else if (baseCy + cardSize > 930f) edgeA = MotionKit.clamp01(1f - (baseCy + cardSize - 930f) / (rowStep * 0.65f));
                if (edgeA <= 0.01f) continue;

                for (int c = 0; c < cols; c++) {
                    int idx = r * cols + c;
                    if (idx >= explorePlaylists.size()) break;
                    boolean focused = focusZone == FocusZone.CONTENT && exploreFocusArea == 1 && exploreGridIdx == idx;
                    if (pass == 0 && focused) {
                        focusedIdx = idx;
                        continue;
                    }
                    if (pass == 1 && idx != focusedIdx) continue;

                    int visSlot = Math.max(0, (r - exploreScrollRow) * 2 + c);
                    exploreGridMotion.evaluate(r, visSlot, frameNowMs - c * 28L, 30f, 35, 36, tmpMotion3);
                    float a = tmpMotion3[0] * edgeA;
                    if (a <= 0.01f) continue;
                    float cx = 344 + c * (cardSize + gapX);
                    drawPlaylistCard(canvas, explorePlaylists.get(idx), cx, baseCy + tmpMotion3[1], cardSize, focused,
                        "ex:" + exploreCatIdx + ":" + idx, a, tmpMotion3[2]);
                }
            }
        }
        canvas.restore();
    }

    // ---- Tab 3: Aggregate Search + Built-In TV Virtual Keyboard & Live Pinyin Autocomplete ----

    private void drawSearchTab(Canvas canvas) {
        float hdrT = sectionStagger(pageEnterMs, 0, 260);
        setText(34, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, hdrT), Paint.Align.LEFT);
        canvas.drawText("原唱聚合搜索", 344, 72 + 12f * (1f - hdrT), tp);
        setText(16, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(175, 186, 206, 238), hdrT), Paint.Align.RIGHT);
        canvas.drawText("支持拼音首字母输入（如 qt=晴天，zjl=周杰伦），原唱优先排序", 1876, 68 + 12f * (1f - hdrT), tp);

        if (searchKeyboardOpen) {
            drawSearchVirtualKeyboardView(canvas);
            return;
        }

        // Results view: top search bar pill (re-opens virtual keyboard!)
        boolean inputFocused = focusZone == FocusZone.CONTENT && searchFocusArea == 0;
        float barFt = focusTracker.get("sbar", inputFocused);
        float barPs = itemPressScale("sbar", frameNowMs);
        canvas.save();
        canvas.translate(812f, 125f - 2.5f * barFt);
        canvas.scale((1f + 0.012f * barFt) * barPs, (1f + 0.012f * barFt) * barPs);
        canvas.translate(-812f, -125f);
        tmpRect.set(344, 96, 1280, 154);
        pFill.setColor(MotionKit.lerpColor(Color.argb(155, 28, 36, 54), Color.argb(235, 34, 112, 242), barFt));
        canvas.drawRoundRect(tmpRect, 18, 18, pFill);
        if (barFt > 0.02f) drawFocusRingAlpha(canvas, tmpRect, 18, barFt);
        setText(21, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
        String hint = searchQuery.isEmpty() ? "⌕  按确认键打开 TV 拼音键盘搜歌" : ("⌕  " + searchQuery + "   （按确认键重新输入）");
        canvas.drawText(ellipsize(hint, 900), 372, 133, tp);
        canvas.restore();

        // Voice search pill right next to the search bar
        boolean voiceFocused = focusZone == FocusZone.CONTENT && searchFocusArea == 3;
        float vFt = focusTracker.get("svoice", voiceFocused);
        float vPs = itemPressScale("svoice", frameNowMs);
        canvas.save();
        canvas.translate(1424f, 125f - 2.5f * vFt);
        canvas.scale((1f + 0.03f * vFt) * vPs, (1f + 0.03f * vFt) * vPs);
        canvas.translate(-1424f, -125f);
        tmpRect.set(1300, 96, 1548, 154);
        pFill.setColor(MotionKit.lerpColor(Color.rgb(24, 152, 108), Color.rgb(38, 122, 255), vFt));
        canvas.drawRoundRect(tmpRect, 18, 18, pFill);
        if (vFt > 0.02f) drawFocusRingAlpha(canvas, tmpRect, 18, vFt);
        setText(20, Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
        canvas.drawText("🎙 语音点歌", tmpRect.centerX(), 133, tp);
        canvas.restore();

        // Elastic Platform filter pills
        float[] fLeft = new float[SEARCH_FILTER_LABELS.length];
        float[] fW = new float[SEARCH_FILTER_LABELS.length];
        float fx = 344f;
        setText(17, Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
        for (int i = 0; i < SEARCH_FILTER_LABELS.length; i++) {
            float fw = tp.measureText(SEARCH_FILTER_LABELS[i]) + 40f;
            fLeft[i] = fx;
            fW[i] = fw;
            fx += fw + 14f;
        }
        boolean filterFocused = focusZone == FocusZone.CONTENT && searchFocusArea == 1;
        searchFilterPill.setTarget(fLeft[searchFilterIdx], fW[searchFilterIdx], 1f);

        for (int i = 0; i < SEARCH_FILTER_LABELS.length; i++) {
            tmpRect.set(fLeft[i], 174, fLeft[i] + fW[i], 218);
            pFill.setColor(Color.argb(28, 255, 255, 255));
            canvas.drawRoundRect(tmpRect, 22, 22, pFill);
        }
        int activeFilterColor = filterFocused ? Color.rgb(38, 122, 255)
            : (SEARCH_FILTERS[searchFilterIdx] == null ? Color.argb(85, 255, 255, 255) : withAlpha(SEARCH_FILTERS[searchFilterIdx].color, 195));
        drawElasticHorizontalPill(canvas, searchFilterPill, 174, 218, 22, activeFilterColor, filterFocused, "sflt:" + searchFilterIdx);
        for (int i = 0; i < SEARCH_FILTER_LABELS.length; i++) {
            setText(17, Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
            canvas.drawText(SEARCH_FILTER_LABELS[i], fLeft[i] + fW[i] * 0.5f, 202f, tp);
        }

        if (searching) {
            setText(22, Typeface.NORMAL, Color.argb(185, 210, 224, 246), Paint.Align.LEFT);
            canvas.drawText("正在并行检索 QQ音乐 · 网易云 · 酷狗 · 酷我 并筛选原唱...", 344, 290, tp);
            return;
        }
        if (searchResults.isEmpty()) {
            setText(20, Typeface.NORMAL, Color.argb(145, 195, 210, 232), Paint.Align.LEFT);
            canvas.drawText("未找到结果，按 ↑ 点击搜索框重新输入", 344, 290, tp);
            return;
        }

        drawTrackTable(canvas, searchResults, 344, 236, 1532, 706,
            focusZone == FocusZone.CONTENT && searchFocusArea == 2, searchResultIdx, searchScroll, true,
            searchTableMotion, "sr");
    }

    private void drawSearchVirtualKeyboardView(Canvas canvas) {
        // Left: Live Draft Box
        tmpRect.set(344, 98, 1142, 168);
        pFill.setColor(Color.argb(170, 24, 32, 48));
        canvas.drawRoundRect(tmpRect, 20, 20, pFill);
        pStroke.setColor(Color.argb(95, 96, 170, 255));
        pStroke.setStrokeWidth(2f);
        canvas.drawRoundRect(tmpRect, 20, 20, pStroke);

        setText(26, Typeface.BOLD, searchDraft.isEmpty() ? Color.argb(120, 195, 210, 232) : Color.WHITE, Paint.Align.LEFT);
        String shown = searchDraft.isEmpty() ? "请用下方遥控器键盘输入拼音首字母（如 QT / ZJL）" : (searchDraft + " |");
        canvas.drawText(ellipsize(shown, 750), 372, 143, tp);

        // 6x7 Virtual Keyboard Grid with subtle hover lift + tactile press bounce
        float keyW = 104f;
        float keyH = 104f;
        float gap = 11.6f;
        int focR = -1, focC = -1;
        for (int pass = 0; pass < 2; pass++) {
            for (int r = 0; r < KB_KEYS.length; r++) {
                for (int c = 0; c < KB_KEYS[r].length; c++) {
                    boolean focused = focusZone == FocusZone.CONTENT && searchKbFocusPanel == 0 && kbRow == r && kbCol == c;
                    if (pass == 0 && focused) {
                        focR = r;
                        focC = c;
                        continue;
                    }
                    if (pass == 1 && (r != focR || c != focC)) continue;

                    String k = KB_KEYS[r][c];
                    String kKey = "kb:" + r + ":" + c;
                    float ft = focusTracker.get(kKey, focused);
                    float ps = itemPressScale(kKey, frameNowMs);
                    float kx = 344 + c * (keyW + gap);
                    float ky = 192 + r * (keyH + gap);
                    float cx = kx + keyW * 0.5f;
                    float cy = ky + keyH * 0.5f;

                    canvas.save();
                    canvas.translate(cx, cy - 3.5f * ft);
                    float s = (1f + 0.042f * ft) * ps;
                    canvas.scale(s, s);
                    canvas.translate(-cx, -cy);

                    tmpRect.set(kx, ky, kx + keyW, ky + keyH);
                    boolean isPrimaryAction = "搜索".equals(k);
                    boolean isSpecial = r == 5 && c >= 1;
                    int idleBg = isPrimaryAction ? Color.rgb(24, 152, 108)
                        : (isSpecial ? Color.argb(160, 34, 46, 70) : Color.argb(145, 24, 31, 46));
                    pFill.setColor(MotionKit.lerpColor(idleBg, Color.rgb(38, 122, 255), ft));
                    canvas.drawRoundRect(tmpRect, 18, 18, pFill);
                    if (ft > 0.02f) drawFocusRingAlpha(canvas, tmpRect, 18, ft);

                    float fontSize = k.length() >= 4 ? 19f : (k.length() >= 2 ? 23f : 31f);
                    setText(fontSize, Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
                    canvas.drawText(k, tmpRect.centerX(), tmpRect.centerY() + fontSize * 0.34f, tp);
                    canvas.restore();
                }
            }
        }

        // Right Panel: Live Pinyin Smart Suggestions (staggered entrance + hover lift)
        tmpRect.set(1172, 98, 1876, 892);
        pFill.setColor(Color.argb(135, 19, 25, 38));
        canvas.drawRoundRect(tmpRect, 24, 24, pFill);
        pStroke.setColor(Color.argb(38, 255, 255, 255));
        pStroke.setStrokeWidth(1.5f);
        canvas.drawRoundRect(tmpRect, 24, 24, pStroke);

        List<Models.SearchSuggestion> items = getVisibleSuggestions();
        setText(22, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
        String header = searchDraft.isEmpty() ? "热门原唱直达（→ 选择即搜）" : ("拼音实时联想 · " + searchDraft.toUpperCase());
        canvas.drawText(ellipsize(header, 640), 1204, 146, tp);

        int maxShow = Math.min(8, items.size());
        for (int i = 0; i < maxShow; i++) {
            float appear = sectionStagger(pageEnterMs, 40 + i * 32, 260);
            if (appear <= 0.01f) continue;
            Models.SearchSuggestion sg = items.get(i);
            float sy = 172 + i * 86f + 20f * (1f - appear);
            boolean focused = focusZone == FocusZone.CONTENT && searchKbFocusPanel == 1 && suggestIdx == i;
            String sgKey = "sg:" + i;
            float ft = focusTracker.get(sgKey, focused);
            float ps = itemPressScale(sgKey, frameNowMs);

            canvas.save();
            float cx = 1524f;
            float cy = sy + 38f;
            canvas.translate(cx, cy - 2.5f * ft);
            float s = (0.97f + 0.03f * appear) * (1f + 0.014f * ft) * ps;
            canvas.scale(s, s);
            canvas.translate(-cx, -cy);

            tmpRect.set(1196, sy, 1852, sy + 76);
            pFill.setColor(MotionKit.scaleAlpha(MotionKit.lerpColor(Color.argb(105, 28, 36, 54), Color.rgb(38, 122, 255), ft), appear));
            canvas.drawRoundRect(tmpRect, 16, 16, pFill);
            if (ft > 0.02f) drawFocusRingAlpha(canvas, tmpRect, 16, ft * appear);

            setText(21, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, appear), Paint.Align.LEFT);
            canvas.drawText(ellipsize(sg.title, 460), 1220, sy + 34, tp);
            int subC = MotionKit.lerpColor(Color.argb(170, 186, 202, 228), Color.argb(235, 240, 248, 255), ft);
            setText(15, Typeface.NORMAL, MotionKit.scaleAlpha(subC, appear), Paint.Align.LEFT);
            canvas.drawText(ellipsize(sg.subtitle, 460), 1220, sy + 59, tp);

            setText(14, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, appear), Paint.Align.CENTER);
            float tw = tp.measureText(sg.tag) + 22;
            tmpRect2.set(1834 - tw, sy + 24, 1834, sy + 52);
            pFill.setColor(MotionKit.scaleAlpha(MotionKit.lerpColor(Color.argb(90, 52, 134, 255), Color.argb(72, 255, 255, 255), ft), appear));
            canvas.drawRoundRect(tmpRect2, 10, 10, pFill);
            canvas.drawText(sg.tag, tmpRect2.centerX(), tmpRect2.centerY() + 5, tp);
            canvas.restore();
        }
    }

    private List<Models.SearchSuggestion> getVisibleSuggestions() {
        if (!searchDraft.isEmpty() && !liveSuggestions.isEmpty()) return liveSuggestions;
        List<Models.SearchSuggestion> defaults = new ArrayList<>();
        if (!searchDraft.isEmpty()) {
            defaults.add(new Models.SearchSuggestion("直接搜索「" + searchDraft + "」", "按确认键立即全网搜歌", searchDraft, "搜索"));
        }
        Collections.addAll(defaults, DEFAULT_HOT_SUGGESTIONS);
        return defaults;
    }

    // ---- Tab 4: Cover Flow ----

    private void drawCoverFlowTab(Canvas canvas) {
        List<Models.Playlist> items = getCoverFlowItems();
        setText(34, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
        canvas.drawText("Cover Flow", 344, 72, tp);
        setText(16, Typeface.NORMAL, Color.argb(165, 196, 212, 238), Paint.Align.RIGHT);
        canvas.drawText("← → 翻动封面 · OK 进入歌单", 1876, 68, tp);

        if (items.isEmpty()) {
            setText(22, Typeface.NORMAL, Color.argb(150, 200, 212, 232), Paint.Align.CENTER);
            canvas.drawText("正在加载封面流...", 1110, 480, tp);
            return;
        }
        coverFlowIdx = clampInt(coverFlowIdx, 0, items.size() - 1);

        float centerX = 1110f;
        float centerY = 396f;
        float baseSize = 408f;

        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            if (Math.abs(i - coverFlowAnimPos) <= 4.2f) order.add(i);
        }
        Collections.sort(order, (a, b) -> Float.compare(Math.abs(b - coverFlowAnimPos), Math.abs(a - coverFlowAnimPos)));

        for (int idx : order) {
            float delta = idx - coverFlowAnimPos;
            float absD = Math.abs(delta);
            float scale = Math.max(0.56f, 1.0f - absD * 0.16f);
            float sz = baseSize * scale;
            float offsetX = delta * 265f - Math.signum(delta) * Math.min(absD, 1f) * 32f;
            float cx = centerX + offsetX;
            float top = centerY - sz / 2f;
            float skewX = clamp(-delta * 0.08f, -0.22f, 0.22f);

            canvas.save();
            canvas.translate(cx, top + sz / 2f);
            float perspScaleX = Math.max(0.68f, 1f - absD * 0.10f);
            canvas.scale(perspScaleX, 1f);
            canvas.skew(0f, skewX * 0.45f);

            RectF artRect = new RectF(-sz / 2f, -sz / 2f, sz / 2f, sz / 2f);
            Models.Playlist pl = items.get(idx);
            Bitmap cover = host.lookupBitmap(pl.coverUrl);

            canvas.save();
            canvas.translate(0, sz * 0.72f + 12);
            canvas.scale(1f, -0.26f);
            pBitmap.setAlpha(Math.max(14, Math.round(68 * (1f - absD * 0.28f))));
            if (cover != null) drawRoundedBitmap(canvas, cover, artRect, 24);
            else {
                pFill.setColor(Color.argb(45, 42, 54, 80));
                canvas.drawRoundRect(artRect, 24, 24, pFill);
            }
            pBitmap.setAlpha(255);
            canvas.restore();

            // Subtle vinyl disc emerging from behind the active center cover (echoing fluid ease-out settle!)
            if (absD < 0.85f) {
                float peek = MotionKit.easeOutCubic(1f - absD / 0.85f);
                float vr = sz * 0.44f;
                float vcx = sz * 0.24f * peek + sz * 0.16f;
                pFill.setAlpha(255);
                pFill.setShader(new RadialGradient(
                    vcx, 0f, vr,
                    new int[]{Color.rgb(32, 36, 46), Color.rgb(14, 16, 22), Color.rgb(22, 26, 36), Color.rgb(10, 12, 18)},
                    new float[]{0.32f, 0.56f, 0.78f, 1f},
                    Shader.TileMode.CLAMP
                ));
                canvas.drawCircle(vcx, 0f, vr, pFill);
                pFill.setShader(null);
                pStroke.setColor(Color.argb(Math.round(64f * peek), 255, 255, 255));
                pStroke.setStrokeWidth(1.6f);
                canvas.drawCircle(vcx, 0f, vr - 1f, pStroke);
                canvas.drawCircle(vcx, 0f, vr * 0.68f, pStroke);
                pFill.setColor(withAlpha(curAccent, Math.round(200f * peek)));
                canvas.drawCircle(vcx, 0f, vr * 0.30f, pFill);
            }

            if (cover != null) {
                drawRoundedBitmap(canvas, cover, artRect, 26);
            } else {
                drawCoverFlowStyledCard(canvas, pl, artRect);
            }

            // Platform pill badge on top-left of every Cover Flow card
            if (pl.platform != null) {
                setText(Math.max(13f, 16f * scale), Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
                float bw = tp.measureText(pl.platform.label) + 22f;
                float bh = 28f;
                tmpRect2.set(artRect.left + 14f, artRect.top + 14f, artRect.left + 14f + bw, artRect.top + 14f + bh);
                pFill.setShader(null);
                pFill.setColor(withAlpha(pl.platform.color, 228));
                canvas.drawRoundRect(tmpRect2, 14f, 14f, pFill);
                canvas.drawText(pl.platform.label, tmpRect2.centerX(), tmpRect2.centerY() + 5.5f, tp);
            }

            if (absD > 0.05f) {
                pFill.setColor(Color.argb(Math.min(155, Math.round(absD * 52)), 6, 8, 14));
                canvas.drawRoundRect(artRect, 26, 26, pFill);
            }
            if (idx == coverFlowIdx && focusZone == FocusZone.CONTENT) drawFocusRing(canvas, artRect, 26);
            canvas.restore();
        }

        pFill.setAlpha(255);
        pFill.setShader(new LinearGradient(0, 620, 0, 770, Color.TRANSPARENT, Color.argb(235, 10, 13, 20), Shader.TileMode.CLAMP));
        canvas.drawRect(336, 620, 1890, 770, pFill);
        pFill.setShader(null);

        Models.Playlist active = items.get(coverFlowIdx);
        setText(32, Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
        canvas.drawText(ellipsize(active.name, 960), centerX, 804, tp);
        setText(19, Typeface.NORMAL, Color.argb(185, 200, 214, 238), Paint.Align.CENTER);
        String pTag = active.platform == null ? "" : (active.platform.label + "  ·  ");
        String countStr = active.formattedPlayCount();
        String sub = pTag + (active.subtitle.isEmpty() ? countStr : (countStr.isEmpty() ? active.subtitle : (active.subtitle + "  ·  " + countStr)));
        canvas.drawText(ellipsize(sub, 920), centerX, 842, tp);
        setText(16, Typeface.NORMAL, Color.argb(145, 160, 185, 222), Paint.Align.CENTER);
        canvas.drawText((coverFlowIdx + 1) + " / " + items.size(), centerX, 878, tp);
    }

    private void drawCoverFlowStyledCard(Canvas canvas, Models.Playlist pl, RectF rect) {
        if ("qq_guess".equals(pl.id) || "qishui_mode".equals(pl.kind)) {
            drawDynamicFeedCoverArt(canvas, pl, rect, 26f, 1f);
            return;
        }
        boolean isRadar = "radar".equals(pl.kind);
        boolean isLikedCard = "login_prompt".equals(pl.kind) || (pl.name != null && pl.name.contains("喜欢"));
        int c1, c2;
        if (pl.platform == Models.Platform.QQ) {
            c1 = isLikedCard ? Color.rgb(26, 178, 114) : Color.rgb(20, 162, 108);
            c2 = Color.rgb(12, 66, 56);
        } else if (pl.platform == Models.Platform.QISHUI) {
            c1 = isLikedCard ? Color.rgb(0, 186, 146) : Color.rgb(12, 158, 166);
            c2 = Color.rgb(10, 56, 74);
        } else {
            c1 = isLikedCard ? Color.rgb(218, 56, 80) : Color.rgb(208, 52, 64);
            c2 = Color.rgb(78, 20, 40);
        }
        pFill.setAlpha(255);
        pFill.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.bottom, c1, c2, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(rect, 26, 26, pFill);
        pFill.setShader(null);

        if (isRadar) {
            // Concentric radar rings visual emblem
            pStroke.setStrokeWidth(2.2f);
            for (int r = 1; r <= 3; r++) {
                pStroke.setColor(Color.argb(54 - r * 10, 255, 255, 255));
                canvas.drawCircle(rect.centerX(), rect.centerY() - 10f, rect.width() * (0.14f * r), pStroke);
            }
            pFill.setColor(Color.argb(235, 255, 255, 255));
            canvas.drawCircle(rect.centerX(), rect.centerY() - 10f, 14f, pFill);
            setText(26, Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
            canvas.drawText("私人雷达", rect.centerX(), rect.bottom - 52f, tp);
        } else if (isLikedCard) {
            drawHeartIcon(canvas, rect.centerX(), rect.centerY() - 16f, 44f, true, Color.argb(235, 255, 255, 255));
            setText(24, Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
            canvas.drawText("我喜欢的音乐", rect.centerX(), rect.bottom - 52f, tp);
        } else {
            setText(64, Typeface.BOLD, Color.argb(120, 255, 255, 255), Paint.Align.CENTER);
            canvas.drawText("♪", rect.centerX(), rect.centerY() + 22f, tp);
        }
    }

    // ---- Tab 5: Liked & Recent ----

    private void drawLikedTab(Canvas canvas) {
        float hdrT = sectionStagger(pageEnterMs, 0, 260);
        setText(34, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, hdrT), Paint.Align.LEFT);
        canvas.drawText("喜欢与历史", 344, 72 + 12f * (1f - hdrT), tp);

        List<Models.Track> liked = client.getLikedTracks();
        List<Models.Track> recent = client.getRecentTracks();
        String[] subLabels = {
            "我喜欢的音乐 (" + liked.size() + ")",
            "最近播放 (" + recent.size() + ")"
        };
        float[] sLeft = new float[subLabels.length];
        float[] sW = new float[subLabels.length];
        float sx = 344f;
        setText(19, Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
        for (int i = 0; i < subLabels.length; i++) {
            float sw = tp.measureText(subLabels[i]) + 48f;
            sLeft[i] = sx;
            sW[i] = sw;
            sx += sw + 16f;
        }
        boolean subFocused = focusZone == FocusZone.CONTENT && likedFocusArea == 0;
        likedSubPill.setTarget(sLeft[likedSubTab], sW[likedSubTab], hdrT);

        for (int i = 0; i < subLabels.length; i++) {
            tmpRect.set(sLeft[i], 102, sLeft[i] + sW[i], 152);
            pFill.setColor(MotionKit.scaleAlpha(Color.argb(28, 255, 255, 255), hdrT));
            canvas.drawRoundRect(tmpRect, 25, 25, pFill);
        }
        drawElasticHorizontalPill(canvas, likedSubPill, 102, 152, 25,
            subFocused ? Color.rgb(38, 122, 255) : Color.argb(82, 255, 255, 255),
            subFocused, "lk_tab:" + likedSubTab);
        for (int i = 0; i < subLabels.length; i++) {
            setText(19, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, hdrT), Paint.Align.CENTER);
            canvas.drawText(subLabels[i], sLeft[i] + sW[i] * 0.5f, 134f, tp);
        }

        List<Models.Track> activeList = likedSubTab == 0 ? liked : recent;
        if (activeList.isEmpty()) {
            setText(21, Typeface.NORMAL, Color.argb(150, 195, 210, 232), Paint.Align.LEFT);
            canvas.drawText(likedSubTab == 0 ? "还没有收藏喜欢的歌曲，播放时点击心形图标即可加入" : "暂无播放历史", 344, 240, tp);
            return;
        }
        drawTrackTable(canvas, activeList, 344, 176, 1532, 768,
            focusZone == FocusZone.CONTENT && likedFocusArea == 1, likedListIdx, likedScroll, true,
            likedTableMotion, "lk:" + likedSubTab);
    }

    // ---- Tab: Listening Time Statistics Dashboard (Video 3 映集TV Calendar + Metric Cards!) ----

    private void drawStatsTab(Canvas canvas) {
        Models.ListeningStats st = client.getListeningStats();
        float hdrT = sectionStagger(pageEnterMs, 0, 260);
        setText(34, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, hdrT), Paint.Align.LEFT);
        canvas.drawText("听歌时长统计", 344, 70 + 12f * (1f - hdrT), tp);

        String syncBadge = neteaseLoggedIn
            ? ("网易云真实听歌打卡：已开启 · 已同步 " + st.neteaseScrobbled + " 首")
            : "提示：登录网易云账号后，真实听歌 ≥25 秒自动打卡同步至手机端";
        setText(16, Typeface.NORMAL, MotionKit.scaleAlpha(
            neteaseLoggedIn ? Color.rgb(112, 224, 162) : Color.argb(185, 196, 214, 240), hdrT), Paint.Align.RIGHT);
        canvas.drawText(syncBadge, 1876, 66 + 12f * (1f - hdrT), tp);

        // 1) Top-Left Hero Overview Card (x=344..1220, y=96..490) with Circular Today Goal Ring
        float heroA = sectionStagger(pageEnterMs, 35, 300);
        if (heroA > 0.01f) {
            float dy = 22f * (1f - heroA);
            canvas.save();
            canvas.translate(0f, dy);
            tmpRect.set(344, 96, 1220, 490);
            pFill.setAlpha(255);
            pFill.setShader(new LinearGradient(
                344, 96, 1220, 490,
                MotionKit.scaleAlpha(Color.rgb(34, 72, 168), heroA),
                MotionKit.scaleAlpha(Color.rgb(20, 30, 58), heroA),
                Shader.TileMode.CLAMP
            ));
            canvas.drawRoundRect(tmpRect, 28, 28, pFill);
            pFill.setShader(null);
            pStroke.setColor(MotionKit.scaleAlpha(Color.argb(56, 140, 196, 255), heroA));
            pStroke.setStrokeWidth(1.6f);
            canvas.drawRoundRect(tmpRect, 28, 28, pStroke);

            setText(18, Typeface.BOLD, MotionKit.scaleAlpha(Color.rgb(148, 202, 255), heroA), Paint.Align.LEFT);
            canvas.drawText("累计听歌总览 · 听屿 lsleon", 384, 144, tp);

            String bigTime = formatDurationHero(st.totalSeconds);
            setText(58, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, heroA), Paint.Align.LEFT);
            canvas.drawText(bigTime, 384, 222, tp);

            setText(18, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(215, 224, 236, 255), heroA), Paint.Align.LEFT);
            String subLine = "今日 " + formatDurationShort(st.todaySeconds)
                + "  ·  本周 " + formatDurationShort(st.weekSeconds)
                + "  ·  累计 " + st.totalPlays + " 首";
            canvas.drawText(subLine, 384, 264, tp);

            // Platform distribution stacked bar
            long pQq = getMapLong(st.platformSeconds, "qq");
            long pNcm = getMapLong(st.platformSeconds, "netease");
            long pQs = getMapLong(st.platformSeconds, "qishui");
            long pOther = Math.max(0L, st.totalSeconds - pQq - pNcm - pQs);
            long sumP = Math.max(1L, pQq + pNcm + pQs + pOther);
            float barX = 384f;
            float barW = 472f;
            float barY = 304f;
            pFill.setColor(MotionKit.scaleAlpha(Color.argb(52, 255, 255, 255), heroA));
            canvas.drawRoundRect(barX, barY, barX + barW, barY + 12f, 6f, 6f, pFill);
            float curX = barX;
            long[] pVals = {pQq, pNcm, pQs, pOther};
            int[] pCols = {Models.Platform.QQ.color, Models.Platform.NETEASE.color, Models.Platform.QISHUI.color, Color.rgb(92, 158, 255)};
            for (int i = 0; i < pVals.length; i++) {
                if (pVals[i] <= 0L) continue;
                float segW = Math.max(8f, barW * (pVals[i] / (float) sumP));
                pFill.setColor(MotionKit.scaleAlpha(pCols[i], heroA));
                canvas.drawRoundRect(curX, barY, Math.min(barX + barW, curX + segW), barY + 12f, 6f, 6f, pFill);
                curX += segW + 2f;
            }
            setText(14, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(190, 212, 226, 248), heroA), Paint.Align.LEFT);
            canvas.drawText("QQ " + formatDurationShort(pQq) + "  ·  网易云 " + formatDurationShort(pNcm)
                + "  ·  汽水 " + formatDurationShort(pQs), 384, 342, tp);

            // Quick Action Button inside Hero Card (focusZone == CONTENT && statsFocusArea == 1)
            boolean btnFoc = focusZone == FocusZone.CONTENT && statsFocusArea == 1;
            float bft = focusTracker.get("st_btn", btnFoc);
            float bps = itemPressScale("st_btn", frameNowMs);
            canvas.save();
            canvas.translate(504f, 418f - 3f * bft);
            canvas.scale((1f + 0.03f * bft) * bps, (1f + 0.03f * bft) * bps);
            canvas.translate(-504f, -418f);
            tmpRect2.set(384, 390, 648, 446);
            pFill.setColor(MotionKit.scaleAlpha(
                MotionKit.lerpColor(Color.argb(225, 38, 122, 255), Color.WHITE, bft), heroA));
            canvas.drawRoundRect(tmpRect2, 28, 28, pFill);
            if (bft > 0.02f) drawFocusRingAlpha(canvas, tmpRect2, 28, bft * heroA);
            setText(18, Typeface.BOLD, MotionKit.scaleAlpha(
                MotionKit.lerpColor(Color.WHITE, Color.rgb(16, 24, 42), bft), heroA), Paint.Align.CENTER);
            String btnLabel = neteaseLoggedIn ? "▶ 立即继续听歌打卡" : "扫码登录网易云开启同步";
            canvas.drawText(btnLabel, tmpRect2.centerX(), tmpRect2.centerY() + 6f, tp);
            canvas.restore();

            // Right side of Hero Card: Circular Daily Goal Ring (echoing 映集TV's animated ring!)
            float ringCx = 1046f;
            float ringCy = 290f;
            float ringR = 112f;
            float goalFrac = MotionKit.clamp01(st.todaySeconds / 1800f); // 30-min daily goal
            pStroke.setColor(MotionKit.scaleAlpha(Color.argb(46, 255, 255, 255), heroA));
            pStroke.setStrokeWidth(16f);
            canvas.drawCircle(ringCx, ringCy, ringR, pStroke);

            tmpRect2.set(ringCx - ringR, ringCy - ringR, ringCx + ringR, ringCy + ringR);
            pStroke.setStrokeCap(Paint.Cap.ROUND);
            pStroke.setColor(MotionKit.scaleAlpha(Color.rgb(92, 186, 255), heroA));
            canvas.drawArc(tmpRect2, -90f, Math.max(8f, 360f * goalFrac * heroA), false, pStroke);
            pStroke.setStrokeCap(Paint.Cap.BUTT);

            // Subtle accent dot at arc tip
            double tipRad = Math.toRadians(-90.0 + 360.0 * goalFrac * heroA);
            pFill.setColor(MotionKit.scaleAlpha(Color.WHITE, heroA));
            canvas.drawCircle(ringCx + (float) Math.cos(tipRad) * ringR, ringCy + (float) Math.sin(tipRad) * ringR, 7f, pFill);

            setText(42, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, heroA), Paint.Align.CENTER);
            canvas.drawText(Math.round(goalFrac * 100f) + "%", ringCx, ringCy + 10f, tp);
            setText(15, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(190, 200, 218, 246), heroA), Paint.Align.CENTER);
            canvas.drawText("今日 30 分目标", ringCx, ringCy + 42f, tp);
            canvas.restore();
        }

        // 2) Top-Right Interactive 7-Day Calendar & Daily Tracks Card (x=1244..1876, y=96..490, Video 3 style!)
        float calA = sectionStagger(pageEnterMs, 80, 300);
        if (calA > 0.01f && !st.recentDays.isEmpty()) {
            statsDayIdx = clampInt(statsDayIdx, 0, st.recentDays.size() - 1);
            Models.DayStat selDay = st.recentDays.get(statsDayIdx);
            float dy = 22f * (1f - calA);
            canvas.save();
            canvas.translate(0f, dy);

            tmpRect.set(1244, 96, 1876, 490);
            pFill.setColor(MotionKit.scaleAlpha(Color.argb(165, 22, 29, 46), calA));
            canvas.drawRoundRect(tmpRect, 28, 28, pFill);
            pStroke.setColor(MotionKit.scaleAlpha(Color.argb(48, 120, 184, 255), calA));
            pStroke.setStrokeWidth(1.6f);
            canvas.drawRoundRect(tmpRect, 28, 28, pStroke);

            setText(42, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, calA), Paint.Align.LEFT);
            canvas.drawText(selDay.dayNum, 1278, 158, tp);
            setText(20, Typeface.BOLD, MotionKit.scaleAlpha(Color.rgb(122, 188, 255), calA), Paint.Align.LEFT);
            canvas.drawText(selDay.weekday + (statsDayIdx == 6 ? " · 今天" : ""), 1346, 140, tp);
            setText(15, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(190, 200, 214, 238), calA), Paint.Align.LEFT);
            canvas.drawText("听歌 " + formatDurationShort(selDay.seconds) + " · " + selDay.playCount + " 首（← → 切换日期）", 1346, 166, tp);

            // Interactive 7-day selector strip with elastic pill!
            float dayW = 76f;
            float dayGap = 7f;
            float dayStartX = 1274f;
            float dayTop = 188f;
            float dayBot = 278f;
            boolean calFocused = focusZone == FocusZone.CONTENT && statsFocusArea == 0;
            statsDayPill.setTarget(dayStartX + statsDayIdx * (dayW + dayGap), dayW, calA);

            long maxDaySec = 60L;
            for (Models.DayStat d : st.recentDays) maxDaySec = Math.max(maxDaySec, d.seconds);

            for (int i = 0; i < st.recentDays.size(); i++) {
                float dx = dayStartX + i * (dayW + dayGap);
                tmpRect2.set(dx, dayTop, dx + dayW, dayBot);
                pFill.setColor(MotionKit.scaleAlpha(Color.argb(46, 255, 255, 255), calA));
                canvas.drawRoundRect(tmpRect2, 16, 16, pFill);
            }
            drawElasticHorizontalPill(canvas, statsDayPill, dayTop, dayBot, 16,
                calFocused ? Color.rgb(38, 122, 255) : Color.argb(120, 66, 142, 255),
                calFocused, "st_day:" + statsDayIdx);

            for (int i = 0; i < st.recentDays.size(); i++) {
                Models.DayStat d = st.recentDays.get(i);
                float dx = dayStartX + i * (dayW + dayGap);
                boolean sel = (i == statsDayIdx);
                setText(13, Typeface.NORMAL, MotionKit.scaleAlpha(sel ? Color.WHITE : Color.argb(170, 195, 210, 232), calA), Paint.Align.CENTER);
                canvas.drawText(d.weekday, dx + dayW * 0.5f, dayTop + 24f, tp);
                setText(20, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, calA), Paint.Align.CENTER);
                canvas.drawText(d.dayNum, dx + dayW * 0.5f, dayTop + 52f, tp);
                // Activity mini-bar inside day pill
                float barFrac = MotionKit.clamp01(d.seconds / (float) maxDaySec);
                float bw = Math.max(8f, (dayW - 24f) * barFrac);
                pFill.setColor(MotionKit.scaleAlpha(sel ? Color.WHITE : Color.rgb(92, 178, 255), calA));
                canvas.drawRoundRect(dx + (dayW - bw) * 0.5f, dayBot - 16f, dx + (dayW + bw) * 0.5f, dayBot - 10f, 3f, 3f, pFill);
            }

            // Daily listened songs list below calendar strip
            setText(16, Typeface.BOLD, MotionKit.scaleAlpha(Color.argb(190, 210, 224, 246), calA), Paint.Align.LEFT);
            canvas.drawText("当日听歌足迹", 1278, 314, tp);
            if (selDay.songs.isEmpty()) {
                setText(16, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(135, 185, 200, 224), calA), Paint.Align.LEFT);
                canvas.drawText("该日暂无听歌记录，去挑一首好歌吧 ♪", 1278, 358, tp);
            } else {
                int show = Math.min(4, selDay.songs.size());
                for (int i = 0; i < show; i++) {
                    float sy = 330f + i * 38f;
                    tmpRect2.set(1274, sy, 1846, sy + 32f);
                    pFill.setColor(MotionKit.scaleAlpha(Color.argb(58, 36, 48, 76), calA));
                    canvas.drawRoundRect(tmpRect2, 10, 10, pFill);
                    setText(15, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(232, 236, 244, 255), calA), Paint.Align.LEFT);
                    canvas.drawText((i + 1) + ".  " + ellipsize(selDay.songs.get(i), 520f), 1290, sy + 22f, tp);
                }
            }
            canvas.restore();
        }

        // 3) Bottom 4 Metric Cards with Mini Trend Sparklines (y=516..718)
        String[] mTitles = {"今日听歌", "本周累计", "累计播放", "网易云打卡"};
        String[] mValues = {
            formatDurationShort(st.todaySeconds),
            formatDurationShort(st.weekSeconds),
            st.totalPlays + " 首",
            st.neteaseScrobbled + " 次"
        };
        String[] mSubs = {
            "每 5 秒自动记录真实收听",
            "近 7 天累计听歌时长",
            "三平台与本地全部统计",
            neteaseLoggedIn ? "真实播放 ≥25s 自动同步" : "登录网易云后自动同步"
        };
        int[] mAccent = {
            Color.rgb(66, 152, 255),
            Color.rgb(49, 194, 124),
            Color.rgb(245, 166, 52),
            Color.rgb(236, 73, 73)
        };
        float cardW = 368f;
        float cardGap = 20f;
        for (int i = 0; i < 4; i++) {
            float ca = sectionStagger(pageEnterMs, 110 + i * 45, 280);
            if (ca <= 0.01f) continue;
            float cx = 344 + i * (cardW + cardGap);
            float cy = 516 + 20f * (1f - ca);
            tmpRect.set(cx, cy, cx + cardW, cy + 196);
            pFill.setColor(MotionKit.scaleAlpha(Color.argb(150, 22, 29, 44), ca));
            canvas.drawRoundRect(tmpRect, 22, 22, pFill);
            pStroke.setColor(MotionKit.scaleAlpha(withAlpha(mAccent[i], 90), ca));
            pStroke.setStrokeWidth(1.5f);
            canvas.drawRoundRect(tmpRect, 22, 22, pStroke);

            setText(16, Typeface.BOLD, MotionKit.scaleAlpha(mAccent[i], ca), Paint.Align.LEFT);
            canvas.drawText(mTitles[i], cx + 24, cy + 40, tp);
            setText(36, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, ca), Paint.Align.LEFT);
            canvas.drawText(mValues[i], cx + 24, cy + 96, tp);
            setText(14, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(170, 195, 210, 232), ca), Paint.Align.LEFT);
            canvas.drawText(mSubs[i], cx + 24, cy + 128, tp);

            // Mini 7-day sparkline curve at bottom of each stat card
            drawMiniSparkline(canvas, st.recentDays, cx + 24, cy + 144, cardW - 48, 36, MotionKit.scaleAlpha(mAccent[i], ca));
        }

        // 4) Bottom Strip: Most Played Top 3 Tracks (y=738..922)
        float topA = sectionStagger(pageEnterMs, 200, 280);
        if (topA > 0.01f) {
            setText(22, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, topA), Paint.Align.LEFT);
            canvas.drawText("最常听单曲 Top 3", 344, 770 + 10f * (1f - topA), tp);
            if (st.topTracks.isEmpty()) {
                setText(17, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(150, 195, 210, 232), topA), Paint.Align.LEFT);
                canvas.drawText("播放任意歌曲后，这里会自动统计你的最爱单曲排行 ♪", 344, 830, tp);
            } else {
                float tw = 496f;
                float tGap = 22f;
                int count = Math.min(3, st.topTracks.size());
                for (int i = 0; i < count; i++) {
                    Models.TopTrackStat tt = st.topTracks.get(i);
                    float tx = 344 + i * (tw + tGap);
                    float ty = 792 + 16f * (1f - topA);
                    tmpRect.set(tx, ty, tx + tw, ty + 114);
                    pFill.setColor(MotionKit.scaleAlpha(Color.argb(135, 22, 30, 46), topA));
                    canvas.drawRoundRect(tmpRect, 20, 20, pFill);

                    setText(28, Typeface.BOLD, MotionKit.scaleAlpha(Color.rgb(92, 168, 255), topA), Paint.Align.CENTER);
                    canvas.drawText("#" + (i + 1), tx + 42, ty + 68, tp);
                    setText(20, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, topA), Paint.Align.LEFT);
                    canvas.drawText(ellipsize(tt.name, tw - 190), tx + 78, ty + 48, tp);
                    setText(15, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(175, 195, 210, 232), topA), Paint.Align.LEFT);
                    canvas.drawText(ellipsize(tt.artist, tw - 190), tx + 78, ty + 78, tp);
                    setText(15, Typeface.BOLD, MotionKit.scaleAlpha(Color.rgb(122, 196, 255), topA), Paint.Align.RIGHT);
                    canvas.drawText(tt.plays + " 次 · " + formatDurationShort(tt.seconds), tx + tw - 20, ty + 64, tp);
                }
            }
        }
    }

    private void drawMiniSparkline(Canvas canvas, List<Models.DayStat> days, float x, float y, float w, float h, int color) {
        if (days == null || days.size() < 2) return;
        long maxSec = 60L;
        for (Models.DayStat d : days) maxSec = Math.max(maxSec, d.seconds);
        clipPath.reset();
        float stepX = w / (days.size() - 1);
        for (int i = 0; i < days.size(); i++) {
            float px = x + i * stepX;
            float frac = MotionKit.clamp01(days.get(i).seconds / (float) maxSec);
            float py = y + h - 4f - frac * (h - 8f);
            if (i == 0) clipPath.moveTo(px, py);
            else clipPath.lineTo(px, py);
        }
        pStroke.setColor(color);
        pStroke.setStrokeWidth(2.6f);
        pStroke.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawPath(clipPath, pStroke);
        pStroke.setStrokeCap(Paint.Cap.BUTT);
    }

    private static String formatDurationHero(long sec) {
        if (sec < 60L) return sec + " 秒";
        if (sec < 3600L) return (sec / 60L) + " 分钟";
        return String.format(java.util.Locale.US, "%.1f 小时", sec / 3600.0);
    }

    private static String formatDurationShort(long sec) {
        if (sec <= 0L) return "0 分钟";
        if (sec < 60L) return sec + " 秒";
        if (sec < 3600L) return (sec / 60L) + " 分钟";
        return String.format(java.util.Locale.US, "%.1f 小时", sec / 3600.0);
    }

    private static long getMapLong(java.util.Map<String, Long> map, String key) {
        if (map == null) return 0L;
        Long v = map.get(key);
        return v == null ? 0L : v;
    }

    // ---- Tab 6: My Playlists (NetEase + QQ Music + Qishui Music + Local) ----

    private void drawMyLibraryTab(Canvas canvas) {
        float hdrT = sectionStagger(pageEnterMs, 0, 260);
        setText(34, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, hdrT), Paint.Align.LEFT);
        canvas.drawText("歌单与本地音乐", 344, 72 + 12f * (1f - hdrT), tp);

        List<Models.Track> localTracks = client.getLocalTracks();
        String[] subLabels = {
            "网易云歌单 (" + userPlaylists.size() + ")",
            "QQ音乐歌单 (" + qqUserPlaylists.size() + ")",
            "汽水音乐歌单 (" + qishuiUserPlaylists.size() + ")",
            "本地与传歌 (" + localTracks.size() + ")",
            "+ 导入本地音频"
        };
        float[] sLeft = new float[subLabels.length];
        float[] sW = new float[subLabels.length];
        float sx = 344f;
        setText(18, Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
        for (int i = 0; i < subLabels.length; i++) {
            float sw = tp.measureText(subLabels[i]) + 36f;
            sLeft[i] = sx;
            sW[i] = sw;
            sx += sw + 12f;
        }
        boolean subFocused = focusZone == FocusZone.CONTENT && myLibFocusArea == 0;
        myLibSubPill.setTarget(sLeft[myLibSubTab], sW[myLibSubTab], hdrT);

        for (int i = 0; i < subLabels.length; i++) {
            tmpRect.set(sLeft[i], 102, sLeft[i] + sW[i], 152);
            pFill.setColor(MotionKit.scaleAlpha(Color.argb(28, 255, 255, 255), hdrT));
            canvas.drawRoundRect(tmpRect, 25, 25, pFill);
        }
        drawElasticHorizontalPill(canvas, myLibSubPill, 102, 152, 25,
            subFocused ? Color.rgb(38, 122, 255) : Color.argb(82, 255, 255, 255),
            subFocused, "ml_tab:" + myLibSubTab);
        for (int i = 0; i < subLabels.length; i++) {
            boolean sel = myLibSubTab == i;
            setText(18, Typeface.BOLD, MotionKit.scaleAlpha(sel ? Color.WHITE : Color.argb(210, 224, 234, 250), hdrT), Paint.Align.CENTER);
            canvas.drawText(subLabels[i], sLeft[i] + sW[i] * 0.5f, 133f, tp);
        }

        if (myLibSubTab == 0 || myLibSubTab == 1 || myLibSubTab == 2) {
            boolean isLogged = myLibSubTab == 0 ? neteaseLoggedIn : (myLibSubTab == 1 ? qqLoggedIn : qishuiLoggedIn);
            List<Models.Playlist> pls = myLibSubTab == 0 ? userPlaylists : (myLibSubTab == 1 ? qqUserPlaylists : qishuiUserPlaylists);
            if (!isLogged) {
                float cardA = sectionStagger(pageEnterMs, 60, 280);
                tmpRect.set(344, 210 + 18f * (1f - cardA), 1260, 368 + 18f * (1f - cardA));
                pFill.setColor(MotionKit.scaleAlpha(Color.argb(130, 24, 32, 48), cardA));
                canvas.drawRoundRect(tmpRect, 24, 24, pFill);
                setText(24, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, cardA), Paint.Align.LEFT);
                String titleMsg = myLibSubTab == 0 ? "扫码登录网易云账号同步全部歌单"
                    : (myLibSubTab == 1 ? "扫码登录 QQ 音乐同步个人歌单与无损权益" : "扫码登录汽水音乐同步红心与个人歌单");
                String subMsg = myLibSubTab == 0 ? "按确认键立即打开网易云扫码登录"
                    : (myLibSubTab == 1 ? "按确认键立即打开 QQ / 微信扫码登录" : "按确认键立即打开汽水音乐 App 扫码登录");
                canvas.drawText(titleMsg, 384, 268 + 18f * (1f - cardA), tp);
                setText(18, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(180, 198, 214, 238), cardA), Paint.Align.LEFT);
                canvas.drawText(subMsg, 384, 314 + 18f * (1f - cardA), tp);
                return;
            }
            if (pls.isEmpty()) {
                setText(20, Typeface.NORMAL, Color.argb(155, 200, 212, 232), Paint.Align.LEFT);
                canvas.drawText("正在加载歌单或当前账号暂无公开歌单...", 344, 240, tp);
                return;
            }
            int cols = 5;
            float cardSize = 290f;
            float gapX = 20f;
            float rowStep = 368f;
            int totalRows = (pls.size() + cols - 1) / cols;
            int curRow = myLibItemIdx / cols;
            if (curRow < myLibScroll) myLibScroll = curRow;
            if (curRow >= myLibScroll + 2) myLibScroll = curRow - 1;
            myLibGridMotion.syncViewport(myLibScroll, 2, frameNowMs);

            float animRow = myLibGridMotion.scrollSpring.value;
            int firstRow = Math.max(0, (int) Math.floor(animRow) - 1);
            int lastRow = Math.min(totalRows - 1, (int) Math.ceil(animRow) + 2);

            canvas.save();
            canvas.clipRect(328, 164, 1894, 944);
            int focusedIdx = -1;
            for (int pass = 0; pass < 2; pass++) {
                for (int r = firstRow; r <= lastRow; r++) {
                    float baseCy = 186f + (r - animRow) * rowStep;
                    float edgeA = 1f;
                    if (baseCy < 186f) edgeA = MotionKit.clamp01(1f - (186f - baseCy) / (rowStep * 0.65f));
                    else if (baseCy + cardSize > 932f) edgeA = MotionKit.clamp01(1f - (baseCy + cardSize - 932f) / (rowStep * 0.65f));
                    if (edgeA <= 0.01f) continue;

                    for (int c = 0; c < cols; c++) {
                        int idx = r * cols + c;
                        if (idx >= pls.size()) break;
                        boolean focused = focusZone == FocusZone.CONTENT && myLibFocusArea == 1 && myLibItemIdx == idx;
                        if (pass == 0 && focused) {
                            focusedIdx = idx;
                            continue;
                        }
                        if (pass == 1 && idx != focusedIdx) continue;

                        int visSlot = Math.max(0, (r - myLibScroll) * 2 + c);
                        myLibGridMotion.evaluate(r, visSlot, frameNowMs - c * 28L, 30f, 35, 36, tmpMotion3);
                        float a = tmpMotion3[0] * edgeA;
                        if (a <= 0.01f) continue;
                        float cx = 344 + c * (cardSize + gapX);
                        drawPlaylistCard(canvas, pls.get(idx), cx, baseCy + tmpMotion3[1], cardSize, focused,
                            "ml:" + myLibSubTab + ":" + idx, a, tmpMotion3[2]);
                    }
                }
            }
            canvas.restore();
        } else {
            if (localTracks.isEmpty()) {
                setText(20, Typeface.NORMAL, Color.argb(165, 195, 210, 232), Paint.Align.LEFT);
                canvas.drawText("暂无本地音频。可点击上方「+ 导入本地音频」，或在「音源与设置」中手机扫码无线传歌！", 344, 240, tp);
                return;
            }
            drawTrackTable(canvas, localTracks, 344, 176, 1532, 768,
                focusZone == FocusZone.CONTENT && myLibFocusArea == 1, myLibItemIdx, myLibScroll, true,
                myLibTableMotion, "ml_loc");
        }
    }

    // ---- Tab 7: Settings & LAN Companion ----

    private void drawSettingsTab(Canvas canvas) {
        float hdrT = sectionStagger(pageEnterMs, 0, 260);
        setText(34, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, hdrT), Paint.Align.LEFT);
        canvas.drawText("音源与设置", 344, 72 + 12f * (1f - hdrT), tp);
        setText(16, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(165, 196, 212, 238), hdrT), Paint.Align.LEFT);
        canvas.drawText("听屿 lsleon v" + appVersionText + " · 大眼橙 C3 专属原生音乐客户端（支持应用内一键在线更新）", 344, 108 + 12f * (1f - hdrT), tp);

        String customDisplay = ellipsize(client.getCustomSourceSummary(), 400);
        String accSummary = "网易:" + (neteaseLoggedIn ? "✓" : "-")
            + " · QQ:" + (qqLoggedIn ? "✓" : "-")
            + " · 汽水:" + (qishuiLoggedIn ? "✓" : "-")
            + " · 酷狗:" + (kugouLoggedIn ? "✓" : "-")
            + " · 酷我:" + (kuwoLoggedIn ? "✓" : "-");
        String updateVal;
        if (updateChecking) {
            updateVal = "正在检查新版本...";
        } else if (updateDownloading) {
            int pct = updateTotalBytes > 0 ? Math.min(100, (int) ((updateDlBytes * 100L) / updateTotalBytes)) : 0;
            updateVal = "正在下载 " + pct + "%（点击查看）";
        } else if (availableUpdate != null) {
            updateVal = "发现新版本 v" + availableUpdate.versionName + " · 按确认更新";
        } else {
            updateVal = "当前 v" + appVersionText + " · 点击检查";
        }
        String[][] rows = {
            {"检查软件更新", updateVal, "内置多线路国内加速下载，原地覆盖升级保留全部账号与歌单"},
            {"启动默认界面", client.getStartupPage().label, "可切换：默认主界面 / 默认歌曲详情页 / 记住上次界面"},
            {"开机自启动", client.isBootAutoStartEnabled() ? "已开启" : "已关闭", "投影仪/电视开机后自动打开听屿并恢复上次播放（部分系统需在系统设置允许自启）"},
            {"播放页底部粒子", client.getParticleSummaryText(), "实时物理渲染星尘粒子（仅播放页显示）：可调密度 / 底雾亮度 / 飘升速度"},
            {"OLED 锁屏氛围设置", client.getAutoLockLabel(), "点击配置自动待机开关 / 无操作时长 / 防烧屏缓移 · 按 → 亦可直接预览"},
            {"音源优选模式", client.getSourceMode().label, "遇到 VIP/灰歌时严格按原唱匹配 B站高音质 / 酷我全曲"},
            {"期望播放音质", client.getPreferredQuality().label, "支持标准 128K / 320K / 无损 FLAC / Hi-Res"},
            {"AMLL 逐字歌词优选", client.isAmllEnabled() ? "已开启" : "已关闭", "自动优选 AMLL TTML / 网易云 YRC / QQ 同步歌词"},
            {"播放源 API 管理", customDisplay, "支持 4 组自定义播放源 API 一键切换与连通测速（{name} {artist} {id} {source}）"},
            {"导入本地 / U 盘音乐", "点击选择文件", "支持直接播放 FLAC / MP3 / M4A / WAV 无损音频"},
            {"多平台账号登录", accSummary, "点击打开网易云 / QQ / 汽水 / 酷狗 / 酷我 五平台登录中心"}
        };

        int focRow = -1;
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < rows.length; i++) {
                boolean focused = focusZone == FocusZone.CONTENT && settingsIdx == i;
                if (pass == 0 && focused) {
                    focRow = i;
                    continue;
                }
                if (pass == 1 && i != focRow) continue;

                float appear = sectionStagger(pageEnterMs, 20 + i * 22, 230);
                if (appear <= 0.01f) continue;
                String sKey = "set:" + i;
                float ft = focusTracker.get(sKey, focused);
                float ps = itemPressScale(sKey, frameNowMs);
                float rowH = 70f;
                float y = 136 + i * 78f + 16f * (1f - appear);
                float cx = 812f;
                float cy = y + rowH * 0.5f;

                canvas.save();
                canvas.translate(cx, cy - 2.2f * ft);
                float sc = (0.97f + 0.03f * appear) * (1f + 0.014f * ft) * ps;
                canvas.scale(sc, sc);
                canvas.translate(-cx, -cy);

                if (ft > 0.02f) {
                    tmpRect.set(344, y + 4f + 4f * ft, 1280, y + rowH + 5f + 5f * ft);
                    pFill.setColor(MotionKit.scaleAlpha(Color.argb(Math.round(85f * ft), 0, 0, 0), appear));
                    canvas.drawRoundRect(tmpRect, 16, 16, pFill);
                }

                tmpRect.set(344, y, 1280, y + rowH);
                int idleRowBg = (i == 0 && availableUpdate != null) ? Color.argb(155, 22, 54, 44) : Color.argb(135, 22, 28, 42);
                pFill.setColor(MotionKit.scaleAlpha(
                    MotionKit.lerpColor(idleRowBg, Color.argb(235, 34, 112, 242), ft), appear));
                canvas.drawRoundRect(tmpRect, 16, 16, pFill);
                if (ft > 0.02f) drawFocusRingAlpha(canvas, tmpRect, 16, ft * appear);

                setText(18.5f, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, appear), Paint.Align.LEFT);
                canvas.drawText(rows[i][0], 374, y + 29, tp);
                int subC = MotionKit.lerpColor(Color.argb(165, 185, 202, 226), Color.argb(232, 238, 248, 255), ft);
                setText(13f, Typeface.NORMAL, MotionKit.scaleAlpha(subC, appear), Paint.Align.LEFT);
                canvas.drawText(rows[i][2], 374, y + 53, tp);

                int idleValC = (i == 0 && availableUpdate != null) ? Color.rgb(92, 236, 156) : Color.rgb(112, 184, 255);
                int valC = MotionKit.lerpColor(idleValC, Color.WHITE, ft);
                setText(15.5f, Typeface.BOLD, MotionKit.scaleAlpha(valC, appear), Paint.Align.RIGHT);
                canvas.drawText(ellipsize(rows[i][1], 440), 1248, y + 40, tp);
                canvas.restore();
            }
        }

        // Right Column: LAN Companion QR Card (gently staggered rise)
        float qrA = sectionStagger(pageEnterMs, 110, 320);
        if (qrA > 0.01f) {
            float dy = 24f * (1f - qrA);
            canvas.save();
            canvas.translate(0f, dy);
            tmpRect.set(1316, 148, 1876, 902);
            pFill.setColor(MotionKit.scaleAlpha(Color.argb(150, 20, 27, 42), qrA));
            canvas.drawRoundRect(tmpRect, 26, 26, pFill);
            pStroke.setColor(MotionKit.scaleAlpha(Color.argb(42, 110, 178, 255), qrA));
            pStroke.setStrokeWidth(1.8f);
            canvas.drawRoundRect(tmpRect, 26, 26, pStroke);

            setText(26, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, qrA), Paint.Align.CENTER);
            canvas.drawText("手机局域网伴侣", 1596, 204, tp);
            setText(16, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(190, 186, 206, 236), qrA), Paint.Align.CENTER);
            canvas.drawText("同一 Wi-Fi 下微信或浏览器扫码", 1596, 238, tp);

            tmpRect2.set(1436, 268, 1756, 588);
            pFill.setColor(MotionKit.scaleAlpha(Color.WHITE, qrA));
            canvas.drawRoundRect(tmpRect2, 22, 22, pFill);
            if (lanQrBitmap != null) {
                tmpRect.set(tmpRect2.left + 16, tmpRect2.top + 16, tmpRect2.right - 16, tmpRect2.bottom - 16);
                pBitmap.setAlpha(Math.round(255f * qrA));
                canvas.drawBitmap(lanQrBitmap, null, tmpRect, pBitmap);
                pBitmap.setAlpha(255);
            }

            setText(18, Typeface.BOLD, MotionKit.scaleAlpha(Color.rgb(116, 186, 255), qrA), Paint.Align.CENTER);
            canvas.drawText(lanUrlText.isEmpty() ? "正在启动局域网服务..." : lanUrlText, 1596, 634, tp);

            setText(17, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(215, 222, 232, 248), qrA), Paint.Align.LEFT);
            String[] tips = {
                "• 手机打字直接搜歌发送到投影仪",
                "• 一键控制播放 / 暂停 / 切歌 / 全屏歌词",
                "• 粘贴网易云 / 汽水 Cookie 或自定义音源 API",
                "• 无线上传无损 FLAC / MP3 到投影仪"
            };
            float ty = 692;
            for (String tip : tips) {
                canvas.drawText(tip, 1364, ty, tp);
                ty += 42;
            }
            canvas.restore();
        }
    }

    // ---- Playlist Detail (Staggered Entrance + Scroll Reveal!) ----

    private void drawPlaylistDetail(Canvas canvas) {
        Models.Playlist pl = detailPlaylist;
        Bitmap cover = host.lookupBitmap(pl.coverUrl);
        if (cover == null && !detailTracks.isEmpty()) {
            cover = host.lookupBitmap(detailTracks.get(0).coverUrl);
        }
        ArtworkPalette.Colors plColors = cover != null ? ArtworkPalette.extract(cover, pl.coverUrl) : ArtworkPalette.Colors.FALLBACK;

        float banT = sectionStagger(detailEnterMs, 0, 300);
        float banDy = 24f * (1f - banT);
        float banScale = 0.98f + 0.02f * banT;

        canvas.save();
        canvas.translate(1110f, 123f + banDy);
        canvas.scale(banScale, banScale);
        canvas.translate(-1110f, -123f);

        tmpRect.set(344, 22, 1876, 224);
        pFill.setAlpha(255);
        pFill.setShader(new LinearGradient(
            344, 22, 1876, 224,
            MotionKit.scaleAlpha(withAlpha(plColors.primary, 210), banT),
            MotionKit.scaleAlpha(withAlpha(plColors.secondary, 185), banT),
            Shader.TileMode.CLAMP
        ));
        canvas.drawRoundRect(tmpRect, 24, 24, pFill);
        pFill.setShader(null);

        tmpRect2.set(372, 42, 534, 204);
        if (cover != null) {
            pBitmap.setAlpha(Math.round(255f * banT));
            drawRoundedBitmap(canvas, cover, tmpRect2, 18);
            pBitmap.setAlpha(255);
        } else if ("radar".equals(pl.kind) || "qishui_mode".equals(pl.kind) || "qq_guess".equals(pl.id)) {
            drawDynamicFeedCoverArt(canvas, pl, tmpRect2, 18f, banT);
        } else {
            pFill.setColor(MotionKit.scaleAlpha(Color.argb(120, 20, 26, 40), banT));
            canvas.drawRoundRect(tmpRect2, 18, 18, pFill);
        }

        setText(32, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, banT), Paint.Align.LEFT);
        canvas.drawText(ellipsize(pl.name, 1220), 566, 90, tp);
        setText(17, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(220, 235, 242, 252), banT), Paint.Align.LEFT);
        String meta = detailTracks.size() + " 首歌曲" + (pl.formattedPlayCount().isEmpty() ? "" : "  ·  " + pl.formattedPlayCount());
        if (!pl.subtitle.isEmpty()) meta = pl.subtitle + "  ·  " + meta;
        canvas.drawText(ellipsize(meta, 1220), 566, 126, tp);

        float btn0A = sectionStagger(detailEnterMs, 55, 250);
        boolean playAllFocus = focusZone == FocusZone.CONTENT && detailFocusArea == 0 && detailBtnIdx == 0;
        float pf0 = focusTracker.get("dt_btn:0", playAllFocus);
        float ps0 = itemPressScale("dt_btn:0", frameNowMs);
        canvas.save();
        canvas.translate(660f, 177f - 3f * pf0);
        float sc0 = (1f + 0.032f * pf0) * ps0;
        canvas.scale(sc0, sc0);
        canvas.translate(-660f, -177f);
        tmpRect.set(566, 152, 754, 202);
        pFill.setColor(MotionKit.scaleAlpha(MotionKit.lerpColor(Color.argb(230, 34, 120, 255), Color.WHITE, pf0), btn0A));
        canvas.drawRoundRect(tmpRect, 25, 25, pFill);
        if (pf0 > 0.02f) drawFocusRingAlpha(canvas, tmpRect, 25, pf0 * btn0A);
        setText(19, Typeface.BOLD, MotionKit.scaleAlpha(MotionKit.lerpColor(Color.WHITE, Color.rgb(16, 24, 42), pf0), btn0A), Paint.Align.CENTER);
        canvas.drawText("▶  播放全部", tmpRect.centerX(), tmpRect.centerY() + 6, tp);
        canvas.restore();

        float btn1A = sectionStagger(detailEnterMs, 95, 250);
        boolean backFocus = focusZone == FocusZone.CONTENT && detailFocusArea == 0 && detailBtnIdx == 1;
        float pf1 = focusTracker.get("dt_btn:1", backFocus);
        float ps1 = itemPressScale("dt_btn:1", frameNowMs);
        canvas.save();
        canvas.translate(843f, 177f - 3f * pf1);
        float sc1 = (1f + 0.032f * pf1) * ps1;
        canvas.scale(sc1, sc1);
        canvas.translate(-843f, -177f);
        tmpRect.set(774, 152, 912, 202);
        pFill.setColor(MotionKit.scaleAlpha(MotionKit.lerpColor(Color.argb(72, 255, 255, 255), Color.rgb(38, 122, 255), pf1), btn1A));
        canvas.drawRoundRect(tmpRect, 25, 25, pFill);
        if (pf1 > 0.02f) drawFocusRingAlpha(canvas, tmpRect, 25, pf1 * btn1A);
        setText(18, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, btn1A), Paint.Align.CENTER);
        canvas.drawText("← 返回", tmpRect.centerX(), tmpRect.centerY() + 6, tp);
        canvas.restore();

        // Real-Time Refresh Button for Radars / QQ Guess You Like / Qishui Live Modes / Daily Recommend
        boolean isDynamic = MultiPlatformClient.isDynamicFeedPlaylist(pl);
        boolean isQishuiMode = MultiPlatformClient.isQishuiModePlaylist(pl);
        if (isDynamic) {
            float btn2A = sectionStagger(detailEnterMs, 125, 250);
            boolean refFocus = focusZone == FocusZone.CONTENT && detailFocusArea == 0 && detailBtnIdx == 2;
            float pf2 = focusTracker.get("dt_btn:2", refFocus);
            float ps2 = itemPressScale("dt_btn:2", frameNowMs);
            canvas.save();
            canvas.translate(1022f, 177f - 3f * pf2);
            float sc2 = (1f + 0.032f * pf2) * ps2;
            canvas.scale(sc2, sc2);
            canvas.translate(-1022f, -177f);
            tmpRect.set(932, 152, 1112, 202);
            int refBg = MotionKit.lerpColor(Color.argb(115, 24, 166, 134), Color.rgb(32, 198, 152), pf2);
            pFill.setColor(MotionKit.scaleAlpha(refBg, btn2A));
            canvas.drawRoundRect(tmpRect, 25, 25, pFill);
            if (pf2 > 0.02f) drawFocusRingAlpha(canvas, tmpRect, 25, pf2 * btn2A);
            setText(17.5f, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, btn2A), Paint.Align.CENTER);
            canvas.drawText("↻ 实时换一批", tmpRect.centerX(), tmpRect.centerY() + 6, tp);
            canvas.restore();
        }

        // Official 4 Qishui Mode Switcher Pills right inside Qishui Radar / Qishui Mode header!
        if (isQishuiMode) {
            Models.QishuiFeedMode[] qModes = Models.QishuiFeedMode.values();
            Models.QishuiFeedMode curQMode = resolveActiveQishuiModeForPlaylist(pl);
            float qx = 1138f;
            float btnModeA = sectionStagger(detailEnterMs, 145, 250);
            setText(16.5f, Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
            for (int m = 0; m < qModes.length; m++) {
                Models.QishuiFeedMode qm = qModes[m];
                float mw = tp.measureText(qm.label) + 42f;
                int bIdx = 3 + m;
                boolean mFoc = focusZone == FocusZone.CONTENT && detailFocusArea == 0 && detailBtnIdx == bIdx;
                boolean mSel = qm == curQMode;
                float pm = focusTracker.get("dt_btn:" + bIdx, mFoc);
                float psm = itemPressScale("dt_btn:" + bIdx, frameNowMs);
                float mcx = qx + mw * 0.5f;
                canvas.save();
                canvas.translate(mcx, 177f - 2.5f * pm);
                float scm = (1f + 0.032f * pm) * psm;
                canvas.scale(scm, scm);
                canvas.translate(-mcx, -177f);
                tmpRect.set(qx, 154f, qx + mw, 200f);
                int idleBg = mSel ? Color.argb(210, 0, 198, 156) : Color.argb(68, 255, 255, 255);
                int bg = MotionKit.lerpColor(idleBg, Color.rgb(38, 122, 255), pm);
                pFill.setColor(MotionKit.scaleAlpha(bg, btnModeA));
                canvas.drawRoundRect(tmpRect, 23f, 23f, pFill);
                if (pm > 0.02f) drawFocusRingAlpha(canvas, tmpRect, 23f, pm * btnModeA);
                setText(16.5f, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, btnModeA), Paint.Align.CENTER);
                canvas.drawText(qm.label, tmpRect.centerX(), tmpRect.centerY() + 5.5f, tp);
                canvas.restore();
                qx += mw + 12f;
            }
        }

        canvas.restore();

        if (detailLoading) {
            setText(22, Typeface.NORMAL, Color.argb(175, 210, 224, 246), Paint.Align.LEFT);
            canvas.drawText(isDynamic ? "正在实时拉取官方最新推荐曲目..." : "正在加载歌单曲目...", 364, 300, tp);
            return;
        }
        drawTrackTable(canvas, detailTracks, 344, 240, 1532, 702,
            focusZone == FocusZone.CONTENT && detailFocusArea == 1, detailTrackIdx, detailScroll, true,
            detailTableMotion, "dt");
    }

    // ---- Shared Track Table (9 rows/page + Smooth Scroll + Scroll Reveal + Staggered Entrance + Restrained Hover Lift) ----

    private void drawTrackTable(
        Canvas canvas, List<Models.Track> tracks, float x, float y, float w, float h,
        boolean hasFocus, int selectedIdx, int scrollIdx, boolean showPlatformBadge,
        MotionKit.ScrollRevealState motion, String keyPrefix
    ) {
        drawTrackTable(canvas, tracks, x, y, w, h, hasFocus, selectedIdx, scrollIdx, showPlatformBadge, motion, keyPrefix, 1f);
    }

    private void drawTrackTable(
        Canvas canvas, List<Models.Track> tracks, float x, float y, float w, float h,
        boolean hasFocus, int selectedIdx, int scrollIdx, boolean showPlatformBadge,
        MotionKit.ScrollRevealState motion, String keyPrefix, float masterAlpha
    ) {
        if (masterAlpha <= 0.015f) return;
        float rowH = 70f;
        float gap = 7f;
        float step = rowH + gap;
        int visible = Math.max(1, (int) ((h + gap) / step));
        int start = clampInt(scrollIdx, 0, Math.max(0, tracks.size() - 1));
        motion.syncViewport(start, visible, frameNowMs);

        float animStart = motion.scrollSpring.value;
        int firstIdx = Math.max(0, (int) Math.floor(animStart) - 1);
        int lastIdx = Math.min(tracks.size() - 1, (int) Math.ceil(animStart) + visible);

        canvas.save();
        canvas.clipRect(x - 16f, y - 10f, x + w + 16f, y + h + 14f);

        int focusedRowIdx = -1;
        for (int pass = 0; pass < 2; pass++) {
            for (int idx = firstIdx; idx <= lastIdx; idx++) {
                boolean focused = hasFocus && idx == selectedIdx;
                if (pass == 0 && focused) {
                    focusedRowIdx = idx;
                    continue;
                }
                if (pass == 1 && idx != focusedRowIdx) continue;

                float baseRy = y + (idx - animStart) * step;
                // Smooth viewport edge fade for rows scrolling in/out of bounds
                float edgeA = 1f;
                if (baseRy < y) edgeA = MotionKit.clamp01(1f - (y - baseRy) / (rowH * 0.85f));
                else if (baseRy + rowH > y + h) edgeA = MotionKit.clamp01(1f - (baseRy + rowH - (y + h)) / (rowH * 0.85f));
                if (edgeA <= 0.01f) continue;

                int visSlot = idx - start;
                motion.evaluate(idx, visSlot, frameNowMs, 26f, 65, 34, tmpMotion3);
                float rowAlpha = tmpMotion3[0] * edgeA * masterAlpha;
                if (rowAlpha <= 0.01f) continue;
                float ry = baseRy + tmpMotion3[1];
                float revealScale = tmpMotion3[2];

                Models.Track t = tracks.get(idx);
                boolean current = isCurrentTrack(t);
                String rKey = keyPrefix + ":" + idx;
                float ft = focusTracker.get(rKey, focused);
                float ps = itemPressScale(rKey, frameNowMs);

                // Subtle restrained hover lift for rows: -2.5px vertical lift & +1.1% scale
                float liftY = -2.5f * ft;
                float sc = revealScale * (1f + 0.011f * ft) * ps;
                float cx = x + w * 0.5f;
                float cy = ry + rowH * 0.5f;

                canvas.save();
                canvas.translate(cx, cy + liftY);
                canvas.scale(sc, sc);
                canvas.translate(-cx, -cy);

                if (ft > 0.02f) {
                    tmpRect.set(x - 1f, ry + 5f + 5f * ft, x + w + 1f, ry + rowH + 6f + 6f * ft);
                    pFill.setShader(null);
                    pFill.setColor(MotionKit.scaleAlpha(Color.argb(Math.round(78f * ft), 0, 0, 0), rowAlpha));
                    canvas.drawRoundRect(tmpRect, 15, 15, pFill);
                }

                tmpRect.set(x, ry, x + w, ry + rowH);
                int idleBg = current ? Color.argb(66, 66, 148, 255) : Color.argb(105, 22, 28, 42);
                pFill.setColor(MotionKit.scaleAlpha(MotionKit.lerpColor(idleBg, Color.argb(238, 36, 114, 245), ft), rowAlpha));
                canvas.drawRoundRect(tmpRect, 15, 15, pFill);
                if (ft > 0.02f) drawFocusRingAlpha(canvas, tmpRect, 15, ft * rowAlpha);

                int idxColor = current ? Color.rgb(122, 198, 255) : Color.argb(150, 190, 204, 226);
                setText(16, Typeface.BOLD, MotionKit.scaleAlpha(MotionKit.lerpColor(idxColor, Color.WHITE, ft), rowAlpha), Paint.Align.CENTER);
                canvas.drawText(current ? "♪" : String.valueOf(idx + 1), x + 34, ry + 41, tp);

                tmpRect2.set(x + 62, ry + 9, x + 114, ry + 61);
                Bitmap bmp = host.lookupBitmap(t.coverUrl);
                if (bmp != null) {
                    pBitmap.setAlpha(Math.round(255f * rowAlpha));
                    drawRoundedBitmap(canvas, bmp, tmpRect2, 9);
                    pBitmap.setAlpha(255);
                } else {
                    pFill.setColor(MotionKit.scaleAlpha(Color.rgb(34, 44, 66), rowAlpha));
                    canvas.drawRoundRect(tmpRect2, 9, 9, pFill);
                }

                setText(20, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, rowAlpha), Paint.Align.LEFT);
                canvas.drawText(ellipsize(t.name, w * 0.45f), x + 132, ry + 32, tp);
                int subC = MotionKit.lerpColor(Color.argb(165, 188, 202, 226), Color.argb(238, 242, 248, 255), ft);
                setText(15, Typeface.NORMAL, MotionKit.scaleAlpha(subC, rowAlpha), Paint.Align.LEFT);
                canvas.drawText(ellipsize(t.subtitle(), w * 0.48f), x + 132, ry + 55, tp);

                if (showPlatformBadge) {
                    setText(14, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, rowAlpha), Paint.Align.CENTER);
                    String pLabel = t.platform.label;
                    float bw = tp.measureText(pLabel) + 22;
                    tmpRect2.set(x + w - 210 - bw, ry + 21, x + w - 210, ry + 49);
                    pFill.setColor(MotionKit.scaleAlpha(
                        MotionKit.lerpColor(withAlpha(t.platform.color, 195), Color.argb(76, 255, 255, 255), ft), rowAlpha));
                    canvas.drawRoundRect(tmpRect2, 9, 9, pFill);
                    canvas.drawText(pLabel, tmpRect2.centerX(), tmpRect2.centerY() + 5, tp);
                }

                if (host.isTrackLiked(t)) {
                    drawHeartIcon(canvas, x + w - 140, ry + 35, 9f, true, MotionKit.scaleAlpha(Color.rgb(255, 92, 114), rowAlpha));
                }

                setText(16, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(195, 222, 232, 248), rowAlpha), Paint.Align.RIGHT);
                canvas.drawText(t.formattedDuration(), x + w - 26, ry + 42, tp);
                canvas.restore();
            }
        }
        canvas.restore();
    }

    // ---- Floating Frosted Pill Mini-Player ----

    private void drawFloatingMiniPlayer(Canvas canvas, boolean playing) {
        tmpRect.set(336, 958, 1884, 1048);
        pFill.setColor(Color.argb(232, 24, 30, 44));
        canvas.drawRoundRect(tmpRect, 45, 45, pFill);
        pStroke.setColor(focusZone == FocusZone.MINI_BAR ? Color.argb(160, 120, 188, 255) : Color.argb(42, 255, 255, 255));
        pStroke.setStrokeWidth(1.8f);
        canvas.drawRoundRect(tmpRect, 45, 45, pStroke);

        Models.Track cur = activeDisplayTrack();
        Models.ResolvedStream stream = audio.currentStream();

        boolean expandFocused = focusZone == FocusZone.MINI_BAR && miniBarFocus == 0;
        float expFt = focusTracker.get("mb:0", expandFocused);
        float expPs = itemPressScale("mb:0", frameNowMs);
        if (expFt > 0.02f) {
            canvas.save();
            canvas.translate(592f, 1003f - 2f * expFt);
            float sc = (1f + 0.014f * expFt) * expPs;
            canvas.scale(sc, sc);
            canvas.translate(-592f, -1003f);
            tmpRect2.set(346, 966, 838, 1040);
            pFill.setColor(MotionKit.scaleAlpha(Color.argb(190, 36, 116, 248), expFt));
            canvas.drawRoundRect(tmpRect2, 37, 37, pFill);
            drawFocusRingAlpha(canvas, tmpRect2, 37, expFt);
            canvas.restore();
        }

        RectF thumb = new RectF(356, 972, 418, 1034);
        if (npOpenSpring.value > 0.008f) {
            // Cover has lifted off into Shared-Element flight -> show subtle empty recessed socket
            pFill.setColor(Color.argb(115, 14, 18, 30));
            canvas.drawRoundRect(thumb, 16, 16, pFill);
        } else {
            Bitmap cover = cur == null ? null : host.lookupBitmap(cur.coverUrl);
            if (cover != null) drawRoundedBitmap(canvas, cover, thumb, 16);
            else {
                pFill.setColor(Color.rgb(40, 50, 74));
                canvas.drawRoundRect(thumb, 16, 16, pFill);
                setText(26, Typeface.BOLD, Color.argb(150, 255, 255, 255), Paint.Align.CENTER);
                canvas.drawText("♪", thumb.centerX(), thumb.centerY() + 9, tp);
            }
        }

        setText(20, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
        canvas.drawText(cur == null ? "未在播放" : ellipsize(cur.name, 390), 434, 998, tp);
        setText(15, Typeface.NORMAL, Color.argb(190, 200, 214, 238), Paint.Align.LEFT);
        String sub = cur == null ? "选择任意歌曲开始聆听"
            : ellipsize(cur.artist + (stream != null ? ("  ·  " + stream.badgeText()) : ""), 390);
        canvas.drawText(sub, 434, 1024, tp);

        long pos = audio.position();
        long dur = audio.duration();
        boolean miniHold = longPressScrubActive && longPressOnMiniBar;
        float frac = touchScrubbingMini ? touchScrubFrac
            : (miniHold ? (dur > 0 ? clamp(longPressScrubMs / dur, 0f, 1f) : 0f)
            : (dur > 0 ? clamp((float) pos / dur, 0f, 1f) : 0f));
        long displayPos = touchScrubbingMini ? Math.round(dur * frac) : (miniHold ? Math.round(longPressScrubMs) : pos);
        boolean sliderFocused = focusZone == FocusZone.MINI_BAR && miniBarFocus == 1;
        drawSoundwaveSlider(
            canvas, 858f, 1284f, 1000f,
            frac, displayPos, dur,
            miniSliderExpandSpring.value,
            sliderFocused || miniHold, miniBarScrubbing || touchScrubbingMini || miniHold, playing,
            true
        );

        float bx = 1318;
        for (int i = 0; i < 6; i++) {
            int idx = i + 2; // 0=song card, 1=soundwave seekbar, 2..7=transport/like/source/queue
            boolean focused = focusZone == FocusZone.MINI_BAR && miniBarFocus == idx;
            String mKey = "mb:" + idx;
            float ft = focusTracker.get(mKey, focused);
            float ps = itemPressScale(mKey, frameNowMs);
            float bw = (i == 4) ? 78f : ((i == 5) ? 116f : 58f);
            tmpRect.set(bx, 975, bx + bw, 1031);
            float cx = tmpRect.centerX();
            float cy = tmpRect.centerY();

            canvas.save();
            canvas.translate(cx, cy - 3f * ft);
            float sc = (1f + 0.06f * ft) * ps;
            canvas.scale(sc, sc);
            canvas.translate(-cx, -cy);

            int idleBg = (i == 1) ? Color.argb(46, 255, 255, 255)
                : ((i == 5) ? Color.argb(34, 255, 255, 255) : Color.TRANSPARENT);
            int bg = MotionKit.lerpColor(idleBg, Color.rgb(38, 122, 255), ft);
            if (Color.alpha(bg) > 2) {
                pFill.setColor(bg);
                canvas.drawRoundRect(tmpRect, 28, 28, pFill);
            }
            if (ft > 0.02f) drawFocusRingAlpha(canvas, tmpRect, 28, ft);

            int color = (i == 3 && host.isTrackLiked(cur) && ft < 0.5f) ? Color.rgb(255, 92, 114) : Color.WHITE;
            if (i == 0) drawSkipIcon(canvas, cx, cy, 11f, true, color);
            else if (i == 1) {
                if (playing) drawPauseIcon(canvas, cx, cy, 11f, color);
                else drawPlayIcon(canvas, cx + 2f, cy, 12f, color);
            } else if (i == 2) drawSkipIcon(canvas, cx, cy, 11f, false, color);
            else if (i == 3) drawHeartIcon(canvas, cx, cy, 11f, host.isTrackLiked(cur), color);
            else if (i == 4) {
                setText(16, Typeface.BOLD, color, Paint.Align.CENTER);
                canvas.drawText("音源", cx, cy + 6, tp);
            } else {
                drawQueueIcon(canvas, tmpRect.left + 24f, cy, color);
                setText(15, Typeface.BOLD, color, Paint.Align.LEFT);
                String qLabel = currentQueue.isEmpty() ? "列表" : ("列表 " + currentQueue.size());
                canvas.drawText(ellipsize(qLabel, bw - 40f), tmpRect.left + 38f, cy + 5.5f, tp);
            }
            canvas.restore();
            bx += bw + 12f;
        }
    }

    /**
     * Video 1 "01 音浪滑块" (Soundwave Slider) Seekbar:
     * - Idle: sleek slim capsule track with subtle vertical tick dots & white waveform knob.
     * - Focused / Scrubbing: track smoothly expands vertically (12px -> 30px), filled blue left section
     *   springs alive with animated vertical audio waveform bars ("音浪"), unfilled right section shows
     *   crisp vertical tick dashes, white circular knob scales up with 3-bar wave icon, and a floating
     *   dark time tooltip pill pops up directly above the moving knob!
     */
    private void drawSoundwaveSlider(
        Canvas canvas, float x1, float x2, float cy,
        float frac, long posMs, long durMs,
        float expandVal, boolean focused, boolean scrubbing, boolean playing,
        boolean showMiniTimeLabels
    ) {
        drawSoundwaveSlider(canvas, x1, x2, cy, frac, posMs, durMs, expandVal, focused, scrubbing, playing, showMiniTimeLabels, 1f);
    }

    private void drawSoundwaveSlider(
        Canvas canvas, float x1, float x2, float cy,
        float frac, long posMs, long durMs,
        float expandVal, boolean focused, boolean scrubbing, boolean playing,
        boolean showMiniTimeLabels, float masterAlpha
    ) {
        float ma = MotionKit.clamp01(masterAlpha);
        if (ma <= 0.015f) return;
        float ex = MotionKit.clamp01(expandVal);
        float f = clamp(frac, 0f, 1f);
        float w = Math.max(40f, x2 - x1);
        float knobX = x1 + w * f;
        float trackH = 12f + 18f * ex; // 12px idle -> 30px focused/scrubbing!
        float r = trackH * 0.5f;
        float top = cy - r;
        float bot = cy + r;

        // 1. Outer frosted glass capsule track
        tmpRect.set(x1, top, x2, bot);
        pFill.setShader(null);
        pFill.setColor(Color.argb(Math.round((52f + 56f * ex) * ma), 220, 234, 255));
        canvas.drawRoundRect(tmpRect, r, r, pFill);

        // 2. Filled left electric blue gradient section + animated soundwave bars ("音浪")
        if (knobX > x1 + 2f) {
            canvas.save();
            clipPath.reset();
            clipPath.addRoundRect(x1, top, Math.min(x2, knobX + r * 0.5f), bot, r, r, Path.Direction.CW);
            canvas.clipPath(clipPath);

            pFill.setAlpha(255);
            pFill.setShader(new LinearGradient(
                x1, top, Math.max(x1 + 20f, knobX), top,
                MotionKit.scaleAlpha(Color.rgb(30, 114, 255), ma),
                MotionKit.scaleAlpha(Color.rgb(86, 178, 255), ma),
                Shader.TileMode.CLAMP
            ));
            canvas.drawRect(x1, top, Math.min(x2, knobX + r * 0.5f), bot, pFill);
            pFill.setShader(null);

            // Animated vertical soundwave bars inside the filled left track!
            float scrubBoost = (frameNowMs - lastScrubActionMs < 400L)
                ? (1f - (frameNowMs - lastScrubActionMs) / 400f) : 0f;
            float step = 8.5f;
            int barIdx = 0;
            for (float bx = x1 + 10f; bx < knobX - 8f; bx += step) {
                float distToKnob = Math.abs(bx - knobX);
                float proximity = MotionKit.clamp01(1f - distToKnob / 90f);
                float wave;
                if (playing || ex > 0.05f || scrubBoost > 0.01f) {
                    float s1 = (float) Math.sin(fluidPhase * 6.8f + barIdx * 0.72f);
                    float s2 = (float) Math.cos(fluidPhase * 3.7f - barIdx * 0.41f);
                    wave = 0.30f + 0.70f * Math.abs(s1 * s2);
                    wave = Math.min(1f, wave + 0.35f * proximity * (ex + scrubBoost));
                } else {
                    wave = 0.28f;
                }
                float minBh = 3.5f;
                float maxBh = Math.max(4f, trackH - 8f);
                float bh = minBh + (maxBh - minBh) * wave * (0.35f + 0.65f * ex);
                pFill.setColor(Color.argb(Math.round((175f + 75f * ex) * ma), 236, 248, 255));
                canvas.drawRoundRect(bx - 1.5f, cy - bh * 0.5f, bx + 1.5f, cy + bh * 0.5f, 1.5f, 1.5f, pFill);
                barIdx++;
            }
            canvas.restore();
        }

        // 3. Unfilled right vertical tick dashes
        float step = 8.5f;
        for (float bx = Math.max(x1 + 12f, knobX + 14f); bx < x2 - 8f; bx += step) {
            float tickH = 3.5f + 5.5f * ex;
            pFill.setColor(Color.argb(Math.round((78f + 58f * ex) * ma), 210, 226, 250));
            canvas.drawRoundRect(bx - 1.2f, cy - tickH * 0.5f, bx + 1.2f, cy + tickH * 0.5f, 1.2f, 1.2f, pFill);
        }

        // 3b. Official Chorus Segment Shimmer + Luminous Chorus Point Pin ("高潮点") + Magnetic Snap Ripple!
        Models.ChorusInfo chorus = activeChorus();
        boolean hasChorus = chorus != null && durMs > 25_000L && chorus.isValid(durMs);
        float chStartFrac = 0f;
        float chX = 0f;
        boolean snappedChorus = false;
        float snapPulse = 0f;
        if (hasChorus) {
            chStartFrac = clamp(chorus.startMs / (float) durMs, 0.03f, 0.96f);
            float chEndFrac = clamp(Math.max(chorus.endMs, chorus.startMs + 22_000L) / (float) durMs, chStartFrac + 0.04f, 0.98f);
            chX = x1 + w * chStartFrac;
            float chEndX = x1 + w * chEndFrac;
            long snapAge = frameNowMs - chorusSnapAtMs;
            if (snapAge >= 0L && snapAge < 1400L) {
                snapPulse = 1f - (snapAge / 1400f);
            }
            boolean nearChorus = Math.abs(posMs - chorus.startMs) <= 1_800L;
            snappedChorus = touchSnappedChorus || holdSnappedChorus || snapPulse > 0.05f || ((focused || scrubbing) && nearChorus);

            // Subtle warm amber-gold chorus segment highlight inside rounded rail
            canvas.save();
            clipPath.reset();
            clipPath.addRoundRect(tmpRect, r, r, Path.Direction.CW);
            canvas.clipPath(clipPath);
            pFill.setShader(new LinearGradient(
                chX, top, chEndX, top,
                new int[]{
                    Color.argb(Math.round((88f + 52f * ex + 50f * snapPulse) * ma), 255, 208, 86),
                    Color.argb(Math.round((56f + 36f * ex) * ma), 255, 190, 64),
                    Color.argb(Math.round((14f + 16f * ex) * ma), 255, 180, 56)
                },
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP
            ));
            canvas.drawRect(chX, top, chEndX, bot, pFill);
            pFill.setShader(null);
            canvas.restore();

            // Magnetic snap expanding golden shockwave halo around chorus pin!
            if (snapPulse > 0.01f) {
                float ringR = (10f + 8f * ex) + 26f * (1f - snapPulse);
                pStroke.setColor(Color.argb(Math.round(215f * snapPulse * ma), 255, 214, 96));
                pStroke.setStrokeWidth(2.6f * snapPulse + 0.8f);
                canvas.drawCircle(chX, cy, ringR, pStroke);
            }

            // Crisp luminous golden Chorus Point Marker Pin right at chX
            float haloR = 7.5f + 5.5f * ex + 4.5f * snapPulse;
            pFill.setShader(null);
            pFill.setColor(Color.argb(Math.round((84f + 56f * ex + 65f * snapPulse) * ma), 255, 206, 72));
            canvas.drawCircle(chX, cy, haloR, pFill);

            float pinW = 2.6f + 1.4f * ex;
            float pinH = trackH + 4f + 4f * ex;
            pFill.setColor(Color.argb(Math.round((232f + 23f * ex) * ma), 255, 224, 118));
            canvas.drawRoundRect(chX - pinW * 0.5f, cy - pinH * 0.5f, chX + pinW * 0.5f, cy + pinH * 0.5f, pinW * 0.5f, pinW * 0.5f, pFill);

            // Bright crisp top diamond dot on the chorus pin
            pFill.setColor(Color.argb(Math.round(255f * ma), 255, 246, 204));
            canvas.drawCircle(chX, cy - pinH * 0.5f - 1.5f, 2.5f + 1.2f * ex, pFill);
        }

        // Focus / scrub outline on track
        if (ex > 0.02f) {
            pStroke.setColor(snappedChorus
                ? MotionKit.scaleAlpha(Color.rgb(255, 214, 96), ex * ma)
                : (scrubbing
                    ? MotionKit.scaleAlpha(Color.rgb(118, 202, 255), ex * ma)
                    : MotionKit.scaleAlpha(Color.argb(220, 255, 255, 255), ex * ma)));
            pStroke.setStrokeWidth(scrubbing ? 2.8f : 2.2f);
            canvas.drawRoundRect(tmpRect, r, r, pStroke);
        }

        // 4. White Circular Knob with 3-bar audio waveform glyph ("|‖|") + Magnetic Gold Glow on Chorus Snap!
        float knobR = 11.5f + 5.5f * ex + (snappedChorus ? 1.8f : 0f);
        // Soft drop shadow
        pFill.setColor(Color.argb(Math.round((70f + 55f * ex) * ma), 0, 0, 0));
        canvas.drawCircle(knobX, cy + 2.5f, knobR + 1.5f, pFill);
        // Pure white thumb
        pFill.setColor(MotionKit.scaleAlpha(snappedChorus ? Color.rgb(255, 248, 224) : Color.WHITE, ma));
        canvas.drawCircle(knobX, cy, knobR, pFill);
        if (scrubbing || snappedChorus) {
            pStroke.setColor(MotionKit.scaleAlpha(snappedChorus ? Color.rgb(255, 202, 66) : Color.rgb(46, 138, 255), ma));
            pStroke.setStrokeWidth(snappedChorus ? 3.6f : 3f);
            canvas.drawCircle(knobX, cy, knobR + 1.6f, pStroke);
        }
        // Centered 3-bar waveform glyph inside knob (turns warm amber-gold when magnetically snapped to chorus!)
        int glyphCol = MotionKit.scaleAlpha(
            snappedChorus ? Color.rgb(222, 136, 14) : (scrubbing ? Color.rgb(24, 108, 255) : Color.rgb(44, 128, 248)),
            ma
        );
        pFill.setColor(glyphCol);
        float gw = 2.2f;
        float gGap = 4.4f;
        float ghMid = 5.5f + 2.8f * ex;
        float ghSide = 3.2f + 1.8f * ex;
        canvas.drawRoundRect(knobX - gGap - gw * 0.5f, cy - ghSide, knobX - gGap + gw * 0.5f, cy + ghSide, 1.1f, 1.1f, pFill);
        canvas.drawRoundRect(knobX - gw * 0.5f, cy - ghMid, knobX + gw * 0.5f, cy + ghMid, 1.1f, 1.1f, pFill);
        canvas.drawRoundRect(knobX + gGap - gw * 0.5f, cy - ghSide, knobX + gGap + gw * 0.5f, cy + ghSide, 1.1f, 1.1f, pFill);

        // 5. Floating Dark Pill Time Tooltip Bubble above Knob (glows warm gold when magnetically snapped to Chorus!)
        float tipLeftEdge = Float.MAX_VALUE;
        float tipRightEdge = -Float.MAX_VALUE;
        if (ex > 0.04f && ma > 0.25f) {
            float tipA = ex * ma;
            int pct = Math.round(f * 100f);
            String tipText;
            if (snappedChorus && hasChorus) {
                tipText = longPressScrubActive
                    ? ("✦ " + Models.formatTime(chorus.startMs) + " · 高潮点（松手即播）")
                    : ("✦ " + Models.formatTime(chorus.startMs) + " · 已吸附高潮点");
            } else if (longPressScrubActive) {
                tipText = (longPressSeekDir > 0 ? "⏩ 快进 " : "⏪ 后退 ") + Models.formatTime(posMs) + " · " + pct + "%";
            } else if (scrubbing) {
                tipText = Models.formatTime(posMs) + " · " + pct + "%  ← → 微调 / 长按连进";
            } else {
                tipText = Models.formatTime(posMs) + " · " + pct + "%  按OK拖动";
            }
            setText(14f, Typeface.BOLD,
                MotionKit.scaleAlpha(snappedChorus ? Color.rgb(255, 228, 130) : Color.WHITE, tipA),
                Paint.Align.CENTER);
            float bw = tp.measureText(tipText) + 26f;
            float bh = 28f;
            float bxCenter = clamp(knobX, x1 + bw * 0.5f, x2 - bw * 0.5f);
            float byBot = top - 10f - 6f * (1f - ex);
            tipLeftEdge = bxCenter - bw * 0.5f;
            tipRightEdge = bxCenter + bw * 0.5f;
            tmpRect2.set(tipLeftEdge, byBot - bh, tipRightEdge, byBot);
            pFill.setColor(MotionKit.scaleAlpha(snappedChorus ? Color.argb(244, 38, 28, 12) : Color.argb(242, 16, 22, 36), tipA));
            canvas.drawRoundRect(tmpRect2, 14f, 14f, pFill);
            pStroke.setColor(MotionKit.scaleAlpha(
                snappedChorus ? Color.rgb(255, 208, 84) : (scrubbing ? Color.rgb(92, 182, 255) : Color.argb(135, 160, 206, 255)),
                tipA
            ));
            pStroke.setStrokeWidth(snappedChorus ? 2.0f : 1.6f);
            canvas.drawRoundRect(tmpRect2, 14f, 14f, pStroke);
            canvas.drawText(tipText, bxCenter, byBot - 9f, tp);
        }

        // Compact "高潮" micro-tag above chorus pin ONLY when completely clear of the tooltip pill (zero overlap!)
        if (hasChorus && ex > 0.25f && !showMiniTimeLabels && !snappedChorus) {
            float tagA = MotionKit.clamp01((ex - 0.25f) / 0.75f) * ma;
            setText(12.5f, Typeface.BOLD, Color.argb(Math.round(240f * tagA), 255, 224, 116), Paint.Align.CENTER);
            float tw = tp.measureText("高潮") + 16f;
            float tx = clamp(chX, x1 + tw * 0.5f, x2 - tw * 0.5f);
            float tLeft = tx - tw * 0.5f;
            float tRight = tx + tw * 0.5f;
            boolean overlapsTip = (tRight + 8f >= tipLeftEdge) && (tLeft - 8f <= tipRightEdge);
            if (!overlapsTip) {
                tmpRect2.set(tLeft, top - 28f, tRight, top - 8f);
                pFill.setColor(Color.argb(Math.round(188f * tagA), 34, 26, 12));
                canvas.drawRoundRect(tmpRect2, 10f, 10f, pFill);
                pStroke.setColor(Color.argb(Math.round(175f * tagA), 255, 210, 88));
                pStroke.setStrokeWidth(1.2f);
                canvas.drawRoundRect(tmpRect2, 10f, 10f, pStroke);
                canvas.drawText("高潮", tx, top - 13.5f, tp);
            }
        }

        // 6. Time labels below bar
        if (showMiniTimeLabels) {
            setText(13f, Typeface.NORMAL, Color.argb(Math.round(175f * ma), 200, 214, 238), Paint.Align.LEFT);
            canvas.drawText(Models.formatTime(posMs), x1, cy + 28f, tp);
            setText(13f, Typeface.NORMAL, Color.argb(Math.round(175f * ma), 200, 214, 238), Paint.Align.RIGHT);
            canvas.drawText(Models.formatTime(durMs), x2, cy + 28f, tp);
        }
    }

    private void drawQueueIcon(Canvas canvas, float cx, float cy, int color) {
        pFill.setShader(null);
        pFill.setColor(color);
        canvas.drawRoundRect(cx - 9f, cy - 7.5f, cx + 9f, cy - 5f, 1.5f, 1.5f, pFill);
        canvas.drawRoundRect(cx - 9f, cy - 1.2f, cx + 9f, cy + 1.3f, 1.5f, 1.5f, pFill);
        canvas.drawRoundRect(cx - 9f, cy + 5f, cx + 5f, cy + 7.5f, 1.5f, 1.5f, pFill);
    }

    // ---- Full-Screen Now Playing + Shared-Element Hero Cover Morph (Zero-FBO 60fps) ----

    /**
     * Shared-element album cover gliding along a subtle curved S-arc between the bottom
     * mini-player thumbnail [356, 972, 418, 1034] and the Now Playing hero artwork showcase.
     * Used seamlessly across both Phase A and Phase B with zero discontinuity.
     */
    private void drawHeroTransitionCover(Canvas canvas, Models.Track cur, float coverT, float targetLeft, float targetTop, float targetSize) {
        float t = MotionKit.clamp01(coverT);
        float startCx = 387f;
        float startCy = 1003f;
        float startSize = 62f;
        float endCx = targetLeft + targetSize * 0.5f;
        float endCy = targetTop + targetSize * 0.5f;

        float arcWave = (float) Math.sin(t * Math.PI);
        float cx = startCx + (endCx - startCx) * t - 42f * arcWave;
        float cy = startCy + (endCy - startCy) * t - 18f * arcWave;
        float sz = startSize + (targetSize - startSize) * t;
        float rad = 16f + (28f - 16f) * t;

        float left = cx - sz * 0.5f;
        float top = cy - sz * 0.5f;

        // Luminous trailing color halo during flight ("04 封面先动，背景跟上")
        if (t > 0.03f && t < 0.99f) {
            drawGlowOrb(canvas, cx, cy, sz * 0.85f, withAlpha(curPrimary, Math.round(135f * arcWave)));
        }

        // Grounded shadow scaling smoothly with cover lift
        float shX = 2f + 4f * t;
        float shY = 4f + 14f * t;
        tmpRect.set(left + shX, top + shY, left + sz + shX, top + sz + shY);
        pFill.setShader(null);
        pFill.setColor(Color.argb(Math.round(52f + 63f * t), 0, 0, 0));
        canvas.drawRoundRect(tmpRect, rad + 2f, rad + 2f, pFill);

        tmpRect.set(left, top, left + sz, top + sz);
        Bitmap cover = cur == null ? null : host.lookupBitmap(cur.coverUrl);
        if (cover != null) {
            drawRoundedBitmap(canvas, cover, tmpRect, rad);
        } else {
            pFill.setColor(Color.argb(160, 26, 34, 52));
            canvas.drawRoundRect(tmpRect, rad, rad, pFill);
            setText(24f + 72f * t, Typeface.BOLD, Color.argb(130, 255, 255, 255), Paint.Align.CENTER);
            canvas.drawText("♪", tmpRect.centerX(), tmpRect.centerY() + (8f + 26f * t), tp);
        }

        // Delicate specular glass rim during hero flight
        if (t > 0.02f && t < 0.985f) {
            pStroke.setColor(MotionKit.scaleAlpha(Color.argb(130, 255, 255, 255), arcWave));
            pStroke.setStrokeWidth(2f);
            canvas.drawRoundRect(tmpRect, rad, rad, pStroke);
        }
    }

    private void drawNowPlayingFullscreen(Canvas canvas, float dt, boolean playing, float npT) {
        boolean entering = nowPlayingFullscreen && npEnterStartMs > 0L && (frameNowMs - npEnterStartMs) < 980L;
        boolean closing = !nowPlayingFullscreen && npT < 0.992f;

        float bgFollow;
        if (entering) {
            bgFollow = sectionStagger(npEnterStartMs, 95, 380);
        } else if (closing) {
            bgFollow = MotionKit.easeOutCubic(MotionKit.clamp01((npT - 0.34f) / 0.66f));
        } else {
            bgFollow = 1f;
        }
        drawFluidBackground(canvas, true, bgFollow);
        drawBottomAmbientParticles(canvas);

        Models.Track cur = activeDisplayTrack();
        Models.ResolvedStream stream = audio.currentStream();

        // Distinct choreographed ENTER stagger (rhythmic ~780ms cascade) vs crisp EXIT reverse (exact npT)
        float hdrT = entering ? sectionStagger(npEnterStartMs, 135, 250)
            : (closing ? MotionKit.easeOutCubic(MotionKit.clamp01((npT - 0.36f) / 0.36f)) : 1f);
        float titleT = entering ? sectionStagger(npEnterStartMs, 180, 260)
            : (closing ? MotionKit.easeOutCubic(MotionKit.clamp01((npT - 0.42f) / 0.36f)) : 1f);
        float barT = entering ? sectionStagger(npEnterStartMs, 235, 270)
            : (closing ? MotionKit.easeOutCubic(MotionKit.clamp01((npT - 0.48f) / 0.38f)) : 1f);
        float rightT = entering ? sectionStagger(npEnterStartMs, 260, 290)
            : (closing ? MotionKit.easeOutCubic(MotionKit.clamp01((npT - 0.54f) / 0.44f)) : 1f);

        if (hdrT > 0.015f) {
            float hdrDy = -16f * (1f - hdrT);
            setText(16, Typeface.BOLD, Color.argb(Math.round(175f * hdrT), 255, 255, 255), Paint.Align.LEFT);
            canvas.drawText("听屿 lsleon  ·  沉浸播放", 112, 54f + hdrDy, tp);
            Models.LyricBundle curLyr = activeLyrics();
            String rightHint = (curLyr.sourceLabel.isEmpty() ? "" : curLyr.sourceLabel + "  ·  ")
                + "长按 ← → 快进/后退  ·  ↑ 浏览右侧  ·  菜单键 换源";
            setText(15, Typeface.NORMAL, Color.argb(Math.round(155f * hdrT), 232, 240, 255), Paint.Align.RIGHT);
            canvas.drawText(rightHint, 1812, 54f + hdrDy, tp);
        }

        // Song Title & Artist gliding softly up below cover
        if (titleT > 0.015f) {
            float tDy = 28f * (1f - titleT);
            setText(34, Typeface.BOLD, Color.argb(Math.round(255f * titleT), 255, 255, 255), Paint.Align.LEFT);
            canvas.drawText(cur == null ? "未在播放" : ellipsize(cur.name, 590), 112, 610f + tDy, tp);
            setText(21, Typeface.NORMAL, Color.argb(Math.round(200f * titleT), 230, 238, 252), Paint.Align.LEFT);
            canvas.drawText(cur == null ? "" : ellipsize(cur.subtitle(), 590), 112, 644f + tDy, tp);
        }

        // Soundwave Progress Slider + Timestamps + Quality Badge
        long pos = audio.position();
        long dur = audio.duration();
        boolean npHold = longPressScrubActive && !longPressOnMiniBar;
        if (barT > 0.015f) {
            float bDy = 32f * (1f - barT);
            float frac = touchScrubbingNp ? touchScrubFrac
                : (npHold ? (dur > 0 ? clamp(longPressScrubMs / dur, 0f, 1f) : 0f)
                : (dur > 0 ? clamp((float) pos / dur, 0f, 1f) : 0f));
            long displayPos = touchScrubbingNp ? Math.round(dur * frac) : (npHold ? Math.round(longPressScrubMs) : pos);
            float pLeft = 112f;
            float pRight = 700f;
            float pY = 722f + bDy;
            boolean npSliderFoc = (focusZone == FocusZone.NOW_PLAYING_CONTROLS && npControlFocus == 7);
            drawSoundwaveSlider(
                canvas, pLeft, pRight, pY,
                frac, displayPos, dur,
                npSliderExpandSpring.value,
                npSliderFoc || npHold, npSliderFoc || touchScrubbingNp || npHold, playing,
                false, barT
            );

            setText(16, Typeface.NORMAL, Color.argb(Math.round(185f * barT), 235, 242, 255), Paint.Align.LEFT);
            canvas.drawText(Models.formatTime(displayPos), pLeft, pY + 38, tp);
            setText(16, Typeface.NORMAL, Color.argb(Math.round(185f * barT), 235, 242, 255), Paint.Align.RIGHT);
            canvas.drawText(dur > 0 ? ("-" + Models.formatTime(Math.max(0, dur - displayPos))) : "0:00", pRight, pY + 38, tp);

            String qBadge = audio.isBuffering() ? "缓冲中..." : (stream != null ? stream.badgeText() : "准备音源...");
            setText(15, Typeface.BOLD, Color.argb(Math.round(235f * barT), 245, 248, 255), Paint.Align.CENTER);
            float qW = tp.measureText(qBadge) + 34;
            tmpRect.set((pLeft + pRight) / 2f - qW / 2f, pY + 20, (pLeft + pRight) / 2f + qW / 2f, pY + 46);
            pFill.setColor(Color.argb(Math.round(58f * barT), 255, 255, 255));
            canvas.drawRoundRect(tmpRect, 15, 15, pFill);
            canvas.drawText(qBadge, tmpRect.centerX(), tmpRect.centerY() + 5, tp);
        }

        // Transport Controls with crisp left-to-right staggered ripple wave
        String modeIcon = playMode == Models.PlayMode.SINGLE ? "↻1" : (playMode == Models.PlayMode.SHUFFLE ? "⇄" : "↻");
        float[] tx = {144, 248, 366, 484, 588};
        float ty = 828;
        for (int i = 0; i < 5; i++) {
            float btnT = entering
                ? sectionStagger(npEnterStartMs, 285 + i * 40, 255)
                : (closing ? MotionKit.easeOutCubic(MotionKit.clamp01((npT - (0.50f + i * 0.025f)) / 0.34f)) : 1f);
            if (btnT <= 0.015f) continue;

            boolean focused = focusZone == FocusZone.NOW_PLAYING_CONTROLS && npControlFocus == i;
            String nKey = "npc:" + i;
            float ft = focusTracker.get(nKey, focused);
            float ps = itemPressScale(nKey, frameNowMs);
            float r = (i == 2) ? 44f : 32f;
            float bDy = 30f * (1f - btnT);
            float enterSc = 0.85f + 0.15f * btnT;

            canvas.save();
            canvas.translate(tx[i], ty + bDy - 3.5f * ft);
            float sc = enterSc * (1f + 0.08f * ft) * ps;
            canvas.scale(sc, sc);
            canvas.translate(-tx[i], -ty);

            int idleFill = (i == 2) ? Color.argb(58, 255, 255, 255) : Color.TRANSPARENT;
            int fill = MotionKit.scaleAlpha(MotionKit.lerpColor(idleFill, Color.WHITE, ft), btnT);
            if (Color.alpha(fill) > 2) {
                pFill.setColor(fill);
                canvas.drawCircle(tx[i], ty, r + 3f * ft, pFill);
            }
            if (ft > 0.02f) {
                pStroke.setColor(MotionKit.scaleAlpha(Color.rgb(92, 174, 255), ft * btnT));
                pStroke.setStrokeWidth(3.8f);
                canvas.drawCircle(tx[i], ty, r + 5f * ft, pStroke);
            }

            int baseGlyph = (i == 4 && host.isTrackLiked(cur)) ? Color.rgb(255, 92, 114) : Color.WHITE;
            int glyphColor = MotionKit.scaleAlpha(MotionKit.lerpColor(baseGlyph, Color.rgb(16, 22, 36), ft), btnT);
            if (i == 0) {
                setText(22, Typeface.BOLD, glyphColor, Paint.Align.CENTER);
                canvas.drawText(modeIcon, tx[i], ty + 8, tp);
            } else if (i == 1) drawSkipIcon(canvas, tx[i], ty, 14f, true, glyphColor);
            else if (i == 2) {
                if (playing) drawPauseIcon(canvas, tx[i], ty, 17f, glyphColor);
                else drawPlayIcon(canvas, tx[i] + 3f, ty, 18f, glyphColor);
            } else if (i == 3) drawSkipIcon(canvas, tx[i], ty, 14f, false, glyphColor);
            else drawHeartIcon(canvas, tx[i], ty, 14f, host.isTrackLiked(cur), glyphColor);
            canvas.restore();
        }

        // Bottom Left 3-Pill Action Row with per-pill staggered lift (视图切换 | 音源换源 | 锁屏氛围)
        String[] panelNames = {"歌词", "热评", "队列"};
        npRightPanel = clampInt(npRightPanel, 0, panelNames.length - 1);
        float pillCloseT = closing ? MotionKit.easeOutCubic(MotionKit.clamp01((npT - 0.58f) / 0.38f)) : 1f;
        float[] pillCenters = {205f, 406f, 607f};
        float[] pillLefts = {112f, 313f, 514f};
        int[] pillCtrlIds = {5, 6, 8};
        String[] pillLabels = {"视图：" + panelNames[npRightPanel], "音源 / 换源", "锁屏氛围"};
        for (int p = 0; p < 3; p++) {
            float pT = entering ? sectionStagger(npEnterStartMs, 355 + p * 48, 250) : pillCloseT;
            if (pT <= 0.015f) continue;
            float pDy = 26f * (1f - pT);
            int cid = pillCtrlIds[p];
            boolean pFocus = focusZone == FocusZone.NOW_PLAYING_CONTROLS && npControlFocus == cid;
            String pKey = "npc:" + cid;
            float pFt = focusTracker.get(pKey, pFocus);
            float pPs = itemPressScale(pKey, frameNowMs);
            canvas.save();
            canvas.translate(pillCenters[p], 947f + pDy - 3f * pFt);
            canvas.scale((1f + 0.035f * pFt) * pPs, (1f + 0.035f * pFt) * pPs);
            canvas.translate(-pillCenters[p], -947f);
            tmpRect.set(pillLefts[p], 918, pillLefts[p] + 186f, 976);
            pFill.setColor(MotionKit.scaleAlpha(MotionKit.lerpColor(Color.argb(46, 255, 255, 255), Color.WHITE, pFt), pT));
            canvas.drawRoundRect(tmpRect, 29, 29, pFill);
            if (pFt > 0.02f) drawFocusRingAlpha(canvas, tmpRect, 29, pFt * pT);
            setText(18, Typeface.BOLD, MotionKit.scaleAlpha(MotionKit.lerpColor(Color.WHITE, Color.rgb(16, 22, 36), pFt), pT), Paint.Align.CENTER);
            canvas.drawText(pillLabels[p], tmpRect.centerX(), tmpRect.centerY() + 6.5f, tp);
            canvas.restore();
        }

        // Right Column: 3-Tab Pills (歌词 | 热评 | 队列) + Per-Line Cascading Lyrics Waterfall!
        float tabW = 112f;
        float tabX = 812f;
        npRightTabPill.setTarget(812f + npRightPanel * (tabW + 12f), tabW, 1f);
        if (entering || rightT > 0.015f) {
            float activeTabT = entering ? sectionStagger(npEnterStartMs, 260 + npRightPanel * 42, 250) : rightT;
            float closeDx = closing ? 44f * (1f - rightT) : 0f;

            // 1) Inactive tab pill backdrops stagger individually from right
            for (int i = 0; i < panelNames.length; i++) {
                float tProg = entering ? sectionStagger(npEnterStartMs, 260 + i * 42, 250) : rightT;
                if (tProg <= 0.015f) continue;
                float txPill = tabX + i * (tabW + 12f) + (entering ? 34f * (1f - tProg) : closeDx);
                tmpRect.set(txPill, 88, txPill + tabW, 130);
                pFill.setColor(Color.argb(Math.round(38f * tProg), 255, 255, 255));
                canvas.drawRoundRect(tmpRect, 21, 21, pFill);
            }
            // 2) Active elastic white tab indicator glides in smoothly with its tab
            if (activeTabT > 0.015f) {
                canvas.save();
                canvas.translate(entering ? 34f * (1f - activeTabT) : closeDx, 0f);
                drawElasticHorizontalPill(canvas, npRightTabPill, 88, 130, 21, Color.argb(Math.round(238f * activeTabT), 255, 255, 255), false, "np_tab");
                canvas.restore();
            }
            // 3) Tab pill labels stagger cleanly on top
            for (int i = 0; i < panelNames.length; i++) {
                float tProg = entering ? sectionStagger(npEnterStartMs, 260 + i * 42, 250) : rightT;
                if (tProg <= 0.015f) continue;
                float txPill = tabX + i * (tabW + 12f) + (entering ? 34f * (1f - tProg) : closeDx);
                boolean active = (npRightPanel == i);
                int tc = active ? Color.rgb(16, 22, 36) : Color.argb(210, 232, 240, 255);
                setText(17, Typeface.BOLD, MotionKit.scaleAlpha(tc, tProg), Paint.Align.CENTER);
                canvas.drawText(panelNames[i], txPill + tabW * 0.5f, 115f, tp);
            }

            float rpT = sectionStagger(npRightSwitchMs, 0, 280);
            long lyricCascadeStart = entering ? npEnterStartMs : 0L;
            float colAlpha = entering ? 1f : rightT;
            long visualPos = touchScrubbingNp ? Math.round(dur * touchScrubFrac)
                : (npHold ? Math.round(longPressScrubMs) : pos);
            long lyricPos = lyricPositionMs(visualPos, stream);
            canvas.save();
            canvas.clipRect(780, 144, 1848, 1026);
            if (npRightPanel == 0) {
                // Karaoke lyrics handle their OWN per-line horizontal+vertical staggered waterfall!
                if (!entering && closeDx > 0.3f) canvas.translate(closeDx, 0f);
                else if (!entering && rpT < 0.99f) canvas.translate(22f * (1f - rpT), 0f);
                drawKaraokeLyricsColumn(canvas, dt, lyricPos, colAlpha, lyricCascadeStart);
            } else if (npRightPanel == 1) {
                if (closeDx > 0.3f) canvas.translate(closeDx, 0f);
                drawCommentsColumn(canvas, colAlpha);
            } else {
                if (closeDx > 0.3f) canvas.translate(closeDx, 0f);
                drawQueueColumn(canvas, colAlpha);
            }
            canvas.restore();
        }

        // Hero Album Cover drawn on foreground z-plane so flying cover never gets occluded by fading text!
        float artSize = playing ? 464f : 444f;
        float artLeft = 112f + (464f - artSize) * 0.5f;
        float artTop = 104f + (464f - artSize) * 0.5f;
        float coverT;
        if (npT >= 0.992f) {
            coverT = 1f;
        } else {
            float rawCover = MotionKit.clamp01(npT / 0.82f);
            coverT = rawCover * (2f - rawCover);
        }
        drawHeroTransitionCover(canvas, cur, coverT, artLeft, artTop, artSize);
    }

    /**
     * Minimalist OLED Burn-In-Safe Lock-Screen Ambient Mode ("OLED 防烧屏氛围模式"):
     * - Deep pitch-black OLED canvas (#030407) with subtle artwork-tinted aura solely around cover.
     * - STRICTLY ZERO bottom particles (clean uninterrupted black floor).
     * - Gentle ~90s figure-8 anti-burn-in pixel orbit.
     * - Left: Rounded square album art + whisper-thin 3px progress hairline directly underneath.
     * - Right: Giant ultra-thin digital clock + Chinese date/weekday, compact quality pill + hint,
     *   bold song title & artist, fading hairline divider, and live 2-line synced lyrics.
     */
    private void drawLockScreenAmbient(Canvas canvas, boolean playing, float contentT) {
        // 1. True pitch-black OLED canvas (zero clutter, zero bottom particles!)
        pFill.setShader(null);
        pFill.setAlpha(255);
        pFill.setColor(Color.rgb(3, 4, 7));
        canvas.drawRect(0f, 0f, W, H, pFill);

        float a = MotionKit.clamp01(contentT);
        if (a <= 0.015f) return;

        Models.Track cur = activeDisplayTrack();
        Models.ResolvedStream stream = audio.currentStream();

        // Slow OLED burn-in protection orbit (±24px X, ±15px Y over ~90s, toggleable in Lock Settings!)
        float orbitX = client.isLockBurnInOrbitEnabled() ? (24f * (float) Math.sin(ambientOrbitPhase * 0.07f)) : 0f;
        float orbitY = client.isLockBurnInOrbitEnabled() ? (15f * (float) Math.sin(ambientOrbitPhase * 0.11f + 0.8f)) : 0f;
        float enterDy = 18f * (1f - a);

        canvas.save();
        canvas.translate(orbitX, orbitY + enterDy);

        // 2. Left Column: Album Cover (420x420) + Ultra-Subtle Cover Aura + Hairline Progress Bar
        float coverLeft = 142f;
        float coverTop = 308f;
        float coverSize = 420f;
        float coverCx = coverLeft + coverSize * 0.5f;
        float coverCy = coverTop + coverSize * 0.5f;

        // Whisper-soft artwork-tinted ambient halo ONLY hugging behind cover (keeps borders pure OLED black)
        drawGlowOrb(canvas, coverCx, coverCy, 460f, withAlpha(curPrimary, Math.round(44f * a)));

        // Subtle grounded shadow
        tmpRect.set(coverLeft + 4f, coverTop + 14f, coverLeft + coverSize + 4f, coverTop + coverSize + 14f);
        pFill.setShader(null);
        pFill.setColor(Color.argb(Math.round(135f * a), 0, 0, 0));
        canvas.drawRoundRect(tmpRect, 26f, 26f, pFill);

        // Album Cover Bitmap
        tmpRect.set(coverLeft, coverTop, coverLeft + coverSize, coverTop + coverSize);
        Bitmap cover = cur == null ? null : host.lookupBitmap(cur.coverUrl);
        if (cover != null) {
            pBitmap.setAlpha(Math.round(255f * a));
            drawRoundedBitmap(canvas, cover, tmpRect, 24f);
            pBitmap.setAlpha(255);
        } else {
            pFill.setColor(Color.argb(Math.round(190f * a), 18, 22, 32));
            canvas.drawRoundRect(tmpRect, 24f, 24f, pFill);
            setText(92f, Typeface.BOLD, Color.argb(Math.round(115f * a), 255, 255, 255), Paint.Align.CENTER);
            canvas.drawText("♪", coverCx, coverCy + 32f, tp);
        }

        // Delicate 1.2px specular rim around cover
        pStroke.setColor(Color.argb(Math.round(30f * a), 255, 255, 255));
        pStroke.setStrokeWidth(1.2f);
        canvas.drawRoundRect(tmpRect, 24f, 24f, pStroke);

        // Minimalist 3px Hairline Progress Bar directly underneath cover
        long pos = audio.position();
        long dur = audio.duration();
        float frac = dur > 0 ? clamp((float) pos / dur, 0f, 1f) : 0f;
        float barLeft = coverLeft + 4f;
        float barRight = coverLeft + coverSize - 4f;
        float barY = coverTop + coverSize + 24f;
        pFill.setShader(null);
        pFill.setColor(Color.argb(Math.round(42f * a), 255, 255, 255));
        canvas.drawRoundRect(barLeft, barY - 1.5f, barRight, barY + 1.5f, 1.5f, 1.5f, pFill);
        float fillW = (barRight - barLeft) * frac;
        if (fillW > 2f) {
            pFill.setColor(Color.argb(Math.round(215f * a), 232, 240, 255));
            canvas.drawRoundRect(barLeft, barY - 1.5f, barLeft + fillW, barY + 1.5f, 1.5f, 1.5f, pFill);
        }

        // 3. Right Column: Giant Ultra-Thin Clock + Date + Quality Pill + Title/Artist + Hairline + 2-Line Lyrics
        float rx = 636f;
        float maxW = 1120f;

        // 3a) Real-Time Thin Digital Clock ("19:47") + Chinese Date & Weekday ("12月14日 · 周一")
        Calendar cal = Calendar.getInstance();
        String clockText = String.format(Locale.US, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
        int dow = cal.get(Calendar.DAY_OF_WEEK);
        String weekCn = (dow >= 1 && dow <= 7) ? WEEKDAY_CN[dow] : "";
        String dateText = (cal.get(Calendar.MONTH) + 1) + "月" + cal.get(Calendar.DAY_OF_MONTH) + "日 · " + weekCn;

        setText(124f, Typeface.NORMAL, Color.argb(Math.round(244f * a), 245, 248, 252), Paint.Align.LEFT);
        tp.setTypeface(thinClockTypeface);
        tp.setLetterSpacing(-0.02f);
        float clockW = tp.measureText(clockText);
        canvas.drawText(clockText, rx, 418f, tp);
        tp.setLetterSpacing(0f);

        setText(28f, Typeface.NORMAL, Color.argb(Math.round(172f * a), 194, 204, 222), Paint.Align.LEFT);
        canvas.drawText(dateText, rx + clockW + 24f, 414f, tp);

        // 3b) Compact Quality Badge Pill (FLAC / Hi-Res / 320K / HQ) + OLED Anti-Burn-In Hint
        String shortQ = "HQ";
        if (stream != null && stream.qualityLabel != null && !stream.qualityLabel.isEmpty()) {
            String upper = stream.qualityLabel.toUpperCase(Locale.US);
            if (upper.contains("FLAC") || stream.qualityLabel.contains("无损")) shortQ = "FLAC";
            else if (upper.contains("HI-RES") || upper.contains("HIRES")) shortQ = "Hi-Res";
            else if (upper.contains("320")) shortQ = "320K";
            else if (upper.contains("128")) shortQ = "128K";
            else shortQ = stream.qualityLabel;
        }
        setText(14.5f, Typeface.BOLD, Color.argb(Math.round(232f * a), 242, 246, 255), Paint.Align.CENTER);
        float qPillW = Math.max(58f, tp.measureText(shortQ) + 26f);
        float qTop = 456f;
        float qBot = 486f;
        tmpRect.set(rx, qTop, rx + qPillW, qBot);
        pFill.setShader(null);
        pFill.setColor(Color.argb(Math.round(42f * a), 255, 255, 255));
        canvas.drawRoundRect(tmpRect, 15f, 15f, pFill);
        pStroke.setColor(Color.argb(Math.round(38f * a), 255, 255, 255));
        pStroke.setStrokeWidth(1.1f);
        canvas.drawRoundRect(tmpRect, 15f, 15f, pStroke);
        canvas.drawText(shortQ, tmpRect.centerX(), tmpRect.centerY() + 5f, tp);

        String modeHint = playing
            ? "OLED 防烧屏氛围模式 · 按任意键返回"
            : "OLED 防烧屏氛围模式 · 已暂停 · 按任意键返回";
        setText(17.5f, Typeface.NORMAL, Color.argb(Math.round(134f * a), 184, 196, 218), Paint.Align.LEFT);
        canvas.drawText(modeHint, rx + qPillW + 16f, 477f, tp);

        // 3c) Bold Song Title + Understated Artist Subtitle
        setText(56f, Typeface.BOLD, Color.argb(Math.round(255f * a), 255, 255, 255), Paint.Align.LEFT);
        canvas.drawText(cur == null ? "未在播放" : ellipsize(cur.name, maxW), rx, 558f, tp);
        setText(25f, Typeface.NORMAL, Color.argb(Math.round(162f * a), 196, 206, 224), Paint.Align.LEFT);
        String artistLine = cur == null ? "" : (cur.artist.isEmpty() ? cur.subtitle() : cur.artist);
        canvas.drawText(ellipsize(artistLine, maxW), rx, 600f, tp);

        // 3d) Subtle Fading Horizontal Hairline Divider
        float divY = 640f;
        pFill.setAlpha(255);
        pFill.setShader(new LinearGradient(
            rx, divY, rx + maxW, divY,
            new int[]{
                Color.argb(Math.round(46f * a), 255, 255, 255),
                Color.argb(Math.round(24f * a), 255, 255, 255),
                Color.TRANSPARENT
            },
            new float[]{0f, 0.72f, 1f},
            Shader.TileMode.CLAMP
        ));
        canvas.drawRect(rx, divY, rx + maxW, divY + 1.4f, pFill);
        pFill.setShader(null);

        // 3e) Silky Rolling + Progressive Karaoke-Sweep 2-Line Lyrics (zero FBO, 60fps spring!)
        List<Models.LyricLine> lines = activeLyrics().lines;
        if (!lines.isEmpty()) {
            drawFluidRollingLyrics(
                canvas, cur, lines, lyricPositionMs(pos, stream),
                rx, rx - 8f, rx + maxW + 8f,
                648f, 784f, 702f, 46f, maxW,
                37f, 24f, Paint.Align.LEFT, a, false
            );
        } else {
            String line1 = playing ? "沉浸聆听中" : "听屿 lsleon · 锁屏氛围";
            String line2 = (cur != null && !cur.album.isEmpty()) ? ("专辑《" + cur.album + "》") : "纯音乐 / 暂无歌词";
            setText(37f, Typeface.BOLD, Color.argb(Math.round(246f * a), 246, 249, 255), Paint.Align.LEFT);
            canvas.drawText(ellipsize(line1, maxW), rx, 702f, tp);
            setText(24f, Typeface.NORMAL, Color.argb(Math.round(122f * a), 182, 194, 214), Paint.Align.LEFT);
            canvas.drawText(ellipsize(line2, maxW), rx, 746f, tp);
        }

        canvas.restore();
    }

    /**
     * Unified Apple-Music-grade Fluid Rolling & Karaoke-Sweep Ambient Lyric Renderer (zero FBO, 60fps):
     * - Smooth damped spring vertical roll (old line glides up & dissolves, active line scales up into
     *   spotlight with real-time word/time karaoke highlight sweep, upcoming line rises smoothly below).
     * - Shared by BOTH Now Playing "氛围" view AND OLED Lock-Screen Ambient Mode!
     */
    private void drawFluidRollingLyrics(
        Canvas canvas, Models.Track cur, List<Models.LyricLine> lines, long posMs,
        float anchorX, float clipLeft, float clipRight,
        float clipTop, float clipBot, float activeBaseY, float linePitch, float maxW,
        float activeFontSize, float inactiveFontSize, Paint.Align align,
        float masterAlpha, boolean useGlow
    ) {
        if (lines == null || lines.isEmpty() || masterAlpha <= 0.015f) return;
        int activeIdx = Math.max(0, LyricEngine.findActiveIndex(lines, posMs));
        String tid = cur == null ? "" : cur.id;
        if (!tid.equals(ambientLyricTrackId) || !ambientLyricSpring.initialized
            || Math.abs(activeIdx - ambientLyricSpring.value) > 2.5f) {
            ambientLyricTrackId = tid;
            ambientLyricSpring.snap(activeIdx);
        } else {
            ambientLyricSpring.setTarget(activeIdx);
        }

        float animIdx = ambientLyricSpring.value;
        Models.LyricLine curLineObj = lines.get(activeIdx);
        boolean bilingual = !curLineObj.translation.isEmpty();

        canvas.save();
        canvas.clipRect(clipLeft, clipTop, clipRight, clipBot);

        int first = Math.max(0, (int) Math.floor(animIdx) - 1);
        int last = Math.min(lines.size() - 1, (int) Math.ceil(animIdx) + (bilingual ? 1 : 2));
        float minScale = inactiveFontSize / Math.max(1f, activeFontSize);

        for (int i = first; i <= last; i++) {
            float rel = i - animIdx;
            if (bilingual && rel > 0.85f) continue;

            float rawFocus = MotionKit.clamp01(1f - Math.abs(rel));
            float focus = rawFocus * rawFocus * (3f - 2f * rawFocus); // smoothstep

            float lineAlpha;
            if (rel < 0f) {
                lineAlpha = MotionKit.clamp01(1f + rel * 1.18f);
            } else if (rel <= 1f) {
                lineAlpha = 0.44f + 0.56f * focus;
            } else {
                lineAlpha = 0.44f * MotionKit.clamp01(2f - rel);
            }
            lineAlpha *= masterAlpha;
            if (lineAlpha <= 0.015f) continue;

            Models.LyricLine line = lines.get(i);
            float y = activeBaseY + rel * linePitch;
            float morphScale = minScale + (1f - minScale) * focus;

            setText(activeFontSize, Typeface.BOLD, Color.WHITE, align);
            String text = line.text;
            float fullW = tp.measureText(text);
            float fitScale = fullW > maxW ? (maxW / fullW) : 1f;
            float sc = morphScale * fitScale;

            canvas.save();
            canvas.translate(anchorX, y);
            canvas.scale(sc, sc);

            if (i == activeIdx && focus > 0.20f) {
                float hlFrac;
                if (line.isWordSynced()) {
                    float cursor = 0f;
                    float hlX = 0f;
                    for (Models.LyricSyllable syl : line.syllables) {
                        float sw = tp.measureText(syl.text);
                        if (posMs >= syl.endMs) {
                            cursor += sw;
                            hlX = cursor;
                        } else if (posMs > syl.startMs) {
                            float f = clamp((float) (posMs - syl.startMs) / Math.max(1L, syl.endMs - syl.startMs), 0f, 1f);
                            hlX = cursor + sw * f;
                            break;
                        } else {
                            hlX = cursor;
                            break;
                        }
                    }
                    hlFrac = fullW > 1f ? clamp(hlX / fullW, 0f, 1f) : 1f;
                } else {
                    hlFrac = clamp((float) (posMs - line.timeMs) / Math.max(400L, line.durationMs), 0f, 1f);
                }

                // Un-sung dim layer
                tp.setColor(Color.argb(Math.round((112f + 46f * (1f - focus)) * lineAlpha), 218, 228, 248));
                tp.clearShadowLayer();
                canvas.drawText(text, 0f, 0f, tp);

                // Luminous sung highlight layer sweeping smoothly left -> right
                float leftEdge = (align == Paint.Align.CENTER) ? (-fullW * 0.5f) : 0f;
                float sweepRight = leftEdge + fullW * hlFrac;
                canvas.save();
                canvas.clipRect(leftEdge - 10f, -activeFontSize * 1.3f, sweepRight + 2f, activeFontSize * 0.45f);
                tp.setColor(Color.argb(Math.round(255f * lineAlpha), 255, 255, 255));
                if (useGlow && masterAlpha >= 0.95f && focus > 0.65f) {
                    tp.setShadowLayer(14f, 0f, 0f, withAlpha(curAccent, Math.round(195f * focus)));
                }
                canvas.drawText(text, 0f, 0f, tp);
                tp.clearShadowLayer();
                canvas.restore();
            } else {
                tp.setTypeface(focus > 0.55f ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                tp.setColor(Color.argb(Math.round(236f * lineAlpha), 212, 224, 244));
                tp.clearShadowLayer();
                canvas.drawText(text, 0f, 0f, tp);
            }
            canvas.restore();

            if (bilingual && i == activeIdx) {
                float transAlpha = masterAlpha * focus * 0.72f;
                if (transAlpha > 0.02f) {
                    float transY = y + linePitch + 8f * (1f - focus);
                    setText(inactiveFontSize, Typeface.NORMAL, Color.argb(Math.round(225f * transAlpha), 206, 218, 240), align);
                    canvas.drawText(ellipsize(line.translation, maxW), anchorX, transY, tp);
                }
            }
        }

        canvas.restore();
    }

    private void drawKaraokeLyricsColumn(Canvas canvas, float dt, long posMs, float panelAlpha, long cascadeStartMs) {
        Models.Track cur = activeDisplayTrack();
        String tid = cur == null ? "" : cur.id;
        if (!tid.equals(lastLyricScrollTrackId)) {
            lastLyricScrollTrackId = tid;
            lyricScrollY = 0f;
        }

        Models.LyricBundle bundle = activeLyrics();
        List<Models.LyricLine> lines = bundle.lines;
        if (lines.isEmpty()) {
            float emptyT = cascadeStartMs > 0L ? sectionStagger(cascadeStartMs, 320, 300) : 1f;
            float a = panelAlpha * emptyT;
            if (a <= 0.015f) return;
            setText(30, Typeface.BOLD, Color.argb(Math.round(175f * a), 255, 255, 255), Paint.Align.LEFT);
            canvas.drawText(bundle.sourceLabel.isEmpty() ? "纯音乐 / 暂无歌词" : bundle.sourceLabel, 820f + 42f * (1f - emptyT), 520f + 16f * (1f - emptyT), tp);
            return;
        }

        int activeIdx = LyricEngine.findActiveIndex(lines, posMs);
        int focusIdx = (focusZone == FocusZone.NOW_PLAYING_RIGHT)
            ? clampInt(npRightFocusIdx, 0, lines.size() - 1)
            : Math.max(0, activeIdx);

        // Balanced symmetrical vertical rhythm:
        // Inactive 34px (ascent ~29, descent ~7), Active 44px (ascent ~38, descent ~9)
        // Base pitch 72px -> inactive visual gap 36px; active nudged +4px above & 74px to next ->
        // visual gap above active = 31px, visual gap below active = 36px (harmonious & symmetrical!)
        float[] heights = new float[lines.size()];
        float[] yOffsets = new float[lines.size()];
        float runningY = 0f;
        for (int i = 0; i < lines.size(); i++) {
            Models.LyricLine line = lines.get(i);
            boolean active = (i == activeIdx);
            if (active && i > 0) {
                runningY += 4f; // Subtle top cushion to balance larger active ascent
            }
            float basePitch = active ? 74f : 72f;
            float transExtra = line.translation.isEmpty() ? 0f : (active ? 38f : 34f);
            float lh = basePitch + transExtra;
            yOffsets[i] = runningY;
            heights[i] = lh;
            runningY += lh;
        }

        float targetScroll = yOffsets[focusIdx] - 320f;
        lyricScrollY += (targetScroll - lyricScrollY) * Math.min(1f, dt * 8.5f);

        float baseX = 824f;
        float maxW = 980f;
        int visSlot = 0;

        for (int i = 0; i < lines.size(); i++) {
            float y = 196f + yOffsets[i] - lyricScrollY;
            if (y + heights[i] < 130f || y > 1050f) continue;

            // Per-line staggered waterfall entrance ("右侧歌词逐行错峰入场", zero FBO!)
            float lineT = cascadeStartMs > 0L ? sectionStagger(cascadeStartMs, 310 + visSlot * 52, 320) : 1f;
            visSlot++;
            float lineAlpha = panelAlpha * lineT;
            if (lineAlpha <= 0.015f) continue;

            float lineX = baseX + (cascadeStartMs > 0L ? 46f * (1f - lineT) : 0f);
            float lineY = y + (cascadeStartMs > 0L ? 18f * (1f - lineT) : 0f);

            Models.LyricLine line = lines.get(i);
            boolean isActive = (i == activeIdx);
            boolean isRemoteFocused = (focusZone == FocusZone.NOW_PLAYING_RIGHT && i == focusIdx);
            int dist = Math.abs(i - focusIdx);

            if (isRemoteFocused) {
                tmpRect.set(lineX - 24, lineY - 40, lineX + maxW + 10, lineY + (line.translation.isEmpty() ? 20 : 52));
                pFill.setColor(Color.argb(Math.round(46f * lineAlpha), 255, 255, 255));
                canvas.drawRoundRect(tmpRect, 18, 18, pFill);
            }

            if (isActive) {
                drawActiveKaraokeLine(canvas, line, posMs, lineX, lineY, maxW, lineAlpha);
            } else {
                int alpha = Math.round((dist == 1 ? 116 : (dist == 2 ? 76 : (dist == 3 ? 46 : 26))) * lineAlpha);
                setText(34, Typeface.BOLD, Color.argb(alpha, 255, 255, 255), Paint.Align.LEFT);
                canvas.drawText(ellipsize(line.text, maxW), lineX, lineY, tp);
                if (!line.translation.isEmpty()) {
                    setText(21, Typeface.NORMAL, Color.argb(Math.round(Math.max(18, (dist == 1 ? 100 : 54)) * lineAlpha), 232, 240, 255), Paint.Align.LEFT);
                    canvas.drawText(ellipsize(line.translation, maxW), lineX, lineY + 32, tp);
                }
            }
        }
    }

    private void drawActiveKaraokeLine(Canvas canvas, Models.LyricLine line, long posMs, float x, float y, float maxW, float panelAlpha) {
        final float origX = x;
        final float origY = y;
        setText(44, Typeface.BOLD, Color.argb(Math.round(95f * panelAlpha), 255, 255, 255), Paint.Align.LEFT);
        String fullText = line.text;
        float fullWidth = tp.measureText(fullText);
        float scale = fullWidth > maxW ? (maxW / fullWidth) : 1f;

        canvas.save();
        if (scale < 1f) {
            canvas.translate(origX, origY);
            canvas.scale(scale, scale);
            x = 0;
            y = 0;
        }

        float highlightX = x;
        if (line.isWordSynced()) {
            float cursor = x;
            for (Models.LyricSyllable syl : line.syllables) {
                float sw = tp.measureText(syl.text);
                if (posMs >= syl.endMs) {
                    cursor += sw;
                    highlightX = cursor;
                } else if (posMs > syl.startMs) {
                    float f = clamp((float) (posMs - syl.startMs) / Math.max(1L, syl.endMs - syl.startMs), 0f, 1f);
                    highlightX = cursor + sw * f;
                    break;
                } else {
                    highlightX = cursor;
                    break;
                }
            }
        } else {
            float f = clamp((float) (posMs - line.timeMs) / Math.max(400L, line.durationMs), 0f, 1f);
            highlightX = x + fullWidth * f;
        }

        tp.setColor(Color.argb(Math.round(96f * panelAlpha), 255, 255, 255));
        tp.clearShadowLayer();
        canvas.drawText(fullText, x, y, tp);

        canvas.save();
        canvas.clipRect(x - 12, y - 62, highlightX + 2, y + 24);
        tp.setColor(Color.argb(Math.round(255f * panelAlpha), 255, 255, 255));
        if (panelAlpha >= 0.96f) {
            tp.setShadowLayer(16f, 0f, 0f, withAlpha(curAccent, 210));
        }
        canvas.drawText(fullText, x, y, tp);
        tp.clearShadowLayer();
        canvas.restore();
        canvas.restore();

        if (!line.translation.isEmpty()) {
            setText(23, Typeface.NORMAL, Color.argb(Math.round(215f * panelAlpha), 240, 246, 255), Paint.Align.LEFT);
            canvas.drawText(ellipsize(line.translation, maxW), origX, origY + 34, tp);
        }
    }

    private void drawCommentsColumn(Canvas canvas, float panelAlpha) {
        setText(24, Typeface.BOLD, Color.argb(Math.round(255f * panelAlpha), 255, 255, 255), Paint.Align.LEFT);
        canvas.drawText("精彩热评 (" + currentComments.size() + ")", 816, 174, tp);
        if (currentComments.isEmpty()) {
            setText(21, Typeface.NORMAL, Color.argb(Math.round(165f * panelAlpha), 224, 232, 248), Paint.Align.LEFT);
            canvas.drawText("正在加载热评或暂无评论", 816, 248, tp);
            return;
        }
        int visible = 5;
        int start = clampInt(commentsScroll, 0, Math.max(0, currentComments.size() - 1));
        npCommentsMotion.syncViewport(start, visible, frameNowMs);
        float animStart = npCommentsMotion.scrollSpring.value;
        int firstIdx = Math.max(0, (int) Math.floor(animStart) - 1);
        int lastIdx = Math.min(currentComments.size() - 1, (int) Math.ceil(animStart) + visible);

        canvas.save();
        canvas.clipRect(796, 190, 1832, 1018);
        for (int idx = firstIdx; idx <= lastIdx; idx++) {
            float baseCy = 198f + (idx - animStart) * 162f;
            float edgeA = 1f;
            if (baseCy < 198f) edgeA = MotionKit.clamp01(1f - (198f - baseCy) / 110f);
            else if (baseCy + 148f > 1010f) edgeA = MotionKit.clamp01(1f - (baseCy + 148f - 1010f) / 110f);
            if (edgeA <= 0.01f) continue;

            npCommentsMotion.evaluate(idx, idx - start, frameNowMs, 26f, 25, 38, tmpMotion3);
            float a = tmpMotion3[0] * edgeA * panelAlpha;
            if (a <= 0.01f) continue;
            float cy = baseCy + tmpMotion3[1];

            Models.CommentItem item = currentComments.get(idx);
            boolean focused = focusZone == FocusZone.NOW_PLAYING_RIGHT && npRightFocusIdx == idx;
            float ft = focusTracker.get("cm:" + idx, focused);

            canvas.save();
            float cx = 1314f;
            float midY = cy + 74f;
            canvas.translate(cx, midY - 3f * ft);
            float sc = tmpMotion3[2] * (1f + 0.013f * ft);
            canvas.scale(sc, sc);
            canvas.translate(-cx, -midY);

            tmpRect.set(812, cy, 1816, cy + 148);
            pFill.setColor(MotionKit.scaleAlpha(
                MotionKit.lerpColor(Color.argb(38, 255, 255, 255), Color.argb(88, 255, 255, 255), ft), a));
            canvas.drawRoundRect(tmpRect, 20, 20, pFill);
            if (ft > 0.02f) drawFocusRingAlpha(canvas, tmpRect, 20, ft * a);

            setText(19, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, a), Paint.Align.LEFT);
            canvas.drawText(ellipsize(item.author, 540), 840, cy + 36, tp);
            setText(16, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(190, 255, 180, 190), a), Paint.Align.RIGHT);
            canvas.drawText("♥ " + item.formattedLikes() + (item.timeText.isEmpty() ? "" : "  ·  " + item.timeText), 1788, cy + 36, tp);

            setText(20, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(232, 242, 246, 255), a), Paint.Align.LEFT);
            drawWrappedLines(canvas, item.content, 840, cy + 70, 944, 27, 3);
            canvas.restore();
        }
        canvas.restore();
    }

    private void drawQueueColumn(Canvas canvas, float panelAlpha) {
        setText(24, Typeface.BOLD, Color.argb(Math.round(255f * panelAlpha), 255, 255, 255), Paint.Align.LEFT);
        canvas.drawText("播放队列 (" + currentQueue.size() + ")", 816, 174, tp);
        if (currentQueue.isEmpty()) {
            setText(21, Typeface.NORMAL, Color.argb(Math.round(165f * panelAlpha), 224, 232, 248), Paint.Align.LEFT);
            canvas.drawText("播放队列为空", 816, 248, tp);
            return;
        }
        drawTrackTable(canvas, currentQueue, 812, 198, 1004, 810,
            focusZone == FocusZone.NOW_PLAYING_RIGHT, npRightFocusIdx, queueScroll, true,
            npQueueMotion, "npq", panelAlpha);
    }

    // ---- Multi-Platform QR Login Modal (Weighty Spring Panel + Elastic 4-Platform Tabs) ----

    private void drawLoginModal(Canvas canvas, float mT) {
        float eased = MotionKit.easeOutCubic(mT);
        pFill.setShader(null);
        pFill.setColor(MotionKit.scaleAlpha(Color.argb(196, 4, 6, 12), eased));
        canvas.drawRect(0, 0, W, H, pFill);

        int layer = mT < 0.99f ? canvas.saveLayerAlpha(360, 80, 1560, 1000, Math.round(255f * eased)) : canvas.save();
        float sc = 0.93f + 0.07f * eased;
        float dy = 38f * (1f - eased);
        canvas.translate(960f, 540f + dy);
        canvas.scale(sc, sc);
        canvas.translate(-960f, -540f);

        tmpRect.set(390, 114, 1530, 966);
        pFill.setColor(Color.rgb(20, 26, 40));
        canvas.drawRoundRect(tmpRect, 30, 30, pFill);
        pStroke.setColor(Color.argb(65, 120, 188, 255));
        pStroke.setStrokeWidth(2f);
        canvas.drawRoundRect(tmpRect, 30, 30, pStroke);

        setText(30, Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
        canvas.drawText("多平台音乐账号扫码登录", 960, 178, tp);

        // 6 Elastic Switchable Platform Tabs (← / →)
        Models.LoginChannel[] channels = Models.LoginChannel.values();
        float tabW = 172f;
        float tabGap = 10f;
        float startX = 960f - (channels.length * tabW + (channels.length - 1) * tabGap) / 2f;
        int activeOrd = activeLoginChannel.ordinal();
        loginTabPill.setTarget(startX + activeOrd * (tabW + tabGap), tabW, 1f);
        for (int i = 0; i < channels.length; i++) {
            float tx = startX + i * (tabW + tabGap);
            tmpRect.set(tx, 206, tx + tabW, 258);
            pFill.setColor(Color.argb(46, 255, 255, 255));
            canvas.drawRoundRect(tmpRect, 26, 26, pFill);
        }
        int selColor;
        if (activeLoginChannel == Models.LoginChannel.NETEASE) selColor = Color.rgb(220, 62, 62);
        else if (activeLoginChannel == Models.LoginChannel.QISHUI) selColor = Color.rgb(0, 178, 134);
        else if (activeLoginChannel == Models.LoginChannel.KUGOU) selColor = Color.rgb(34, 126, 252);
        else if (activeLoginChannel == Models.LoginChannel.KUWO) selColor = Color.rgb(218, 154, 16);
        else selColor = Color.rgb(36, 178, 112);
        drawElasticHorizontalPill(canvas, loginTabPill, 206, 258, 26, selColor, true, "lg_tab:" + activeOrd);
        for (int i = 0; i < channels.length; i++) {
            Models.LoginChannel ch = channels[i];
            float tx = startX + i * (tabW + tabGap);
            boolean isChLogged;
            if (ch == Models.LoginChannel.NETEASE) isChLogged = neteaseLoggedIn;
            else if (ch == Models.LoginChannel.QISHUI) isChLogged = qishuiLoggedIn;
            else if (ch == Models.LoginChannel.KUGOU) isChLogged = kugouLoggedIn;
            else if (ch == Models.LoginChannel.KUWO) isChLogged = kuwoLoggedIn;
            else isChLogged = qqLoggedIn;
            String label = ch.label + (isChLogged ? " ✓" : "");
            setText(16, Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
            canvas.drawText(label, tx + tabW * 0.5f, 238f, tp);
        }

        boolean loggedThis = isCurrentChannelLoggedIn();
        if (!loggedThis) {
            tmpRect2.set(770, 292, 1150, 672);
            pFill.setColor(Color.WHITE);
            canvas.drawRoundRect(tmpRect2, 24, 24, pFill);
            if (loginQrBitmap != null) {
                tmpRect.set(tmpRect2.left + 18, tmpRect2.top + 18, tmpRect2.right - 18, tmpRect2.bottom - 18);
                canvas.drawBitmap(loginQrBitmap, null, tmpRect, pBitmap);
            } else {
                setText(20, Typeface.BOLD, Color.rgb(30, 42, 66), Paint.Align.CENTER);
                canvas.drawText(
                    activeLoginChannel == Models.LoginChannel.QISHUI ? "正在加载汽水签名与二维码..." : "正在获取二维码...",
                    tmpRect2.centerX(), tmpRect2.centerY() + 6, tp
                );
            }
        } else {
            String nick = currentChannelNickname();
            tmpRect.set(570, 390, 1350, 560);
            pFill.setColor(Color.argb(46, 66, 214, 130));
            canvas.drawRoundRect(tmpRect, 24, 24, pFill);
            setText(28, Typeface.BOLD, Color.rgb(98, 224, 152), Paint.Align.CENTER);
            canvas.drawText("✓ 已登录：" + nick, 960, 466, tp);
            setText(19, Typeface.NORMAL, Color.argb(220, 224, 238, 252), Paint.Align.CENTER);
            canvas.drawText("可按 ← → 切换其他平台登录，或按确认键退出当前账号", 960, 516, tp);
        }

        // Live polling heartbeat status banner
        int statusColor = loginScannedWaitingConfirm ? Color.rgb(98, 232, 156) : Color.argb(235, 224, 234, 252);
        setText(22, Typeface.BOLD, statusColor, Paint.Align.CENTER);
        canvas.drawText(ellipsize(loginQrStatus, 1060), 960, 738, tp);

        if (!loggedThis && loginPollCount > 0) {
            float pulse = 0.5f + 0.5f * (float) Math.sin(fluidPhase * 5f);
            pFill.setColor(withAlpha(Color.rgb(86, 198, 255), Math.round(110 + 145 * pulse)));
            canvas.drawCircle(766, 780, 6, pFill);
            setText(16, Typeface.NORMAL, Color.argb(190, 170, 206, 248), Paint.Align.LEFT);
            canvas.drawText("正在实时自动检测手机确认状态（第 " + loginPollCount + " 次）", 784, 786, tp);
        }

        if (!loggedThis && activeLoginChannel == Models.LoginChannel.QISHUI) {
            setText(15, Typeface.NORMAL, Color.argb(175, 132, 228, 198), Paint.Align.CENTER);
            canvas.drawText("提示：请使用汽水音乐 App 扫一扫；如触发官方二次验证将自动弹出验证窗口，遥控器可直接操作", 960, 846, tp);
        } else if (!loggedThis && activeLoginChannel == Models.LoginChannel.KUGOU) {
            setText(15, Typeface.NORMAL, Color.argb(185, 146, 204, 255), Paint.Align.CENTER);
            canvas.drawText("提示：请打开手机「酷狗音乐」App → 扫一扫上方二维码，确认后投影仪自动同步账号", 960, 846, tp);
        } else if (!loggedThis && activeLoginChannel == Models.LoginChannel.KUWO) {
            setText(15, Typeface.NORMAL, Color.argb(200, 250, 214, 120), Paint.Align.CENTER);
            canvas.drawText("提示：微信或手机浏览器扫上方伴侣码粘贴酷我 Cookie（或按确认键用遥控器直接输入）", 960, 846, tp);
        }

        setText(17, Typeface.NORMAL, Color.argb(165, 182, 200, 228), Paint.Align.CENTER);
        canvas.drawText("← → 切换登录平台  ·  OK 刷新二维码 / 退出账号  ·  返回键 关闭", 960, 906, tp);
        canvas.restoreToCount(layer);
    }

    private void drawSourcePickerModal(Canvas canvas, float mT) {
        float eased = MotionKit.easeOutCubic(mT);
        pFill.setShader(null);
        pFill.setColor(MotionKit.scaleAlpha(Color.argb(185, 4, 6, 12), eased));
        canvas.drawRect(0, 0, W, H, pFill);

        int layer = mT < 0.99f ? canvas.saveLayerAlpha(490, 160, 1430, 920, Math.round(255f * eased)) : canvas.save();
        float sc = 0.93f + 0.07f * eased;
        float dy = 38f * (1f - eased);
        canvas.translate(960f, 535f + dy);
        canvas.scale(sc, sc);
        canvas.translate(-960f, -535f);

        tmpRect.set(520, 190, 1400, 880);
        pFill.setColor(Color.rgb(20, 26, 40));
        canvas.drawRoundRect(tmpRect, 30, 30, pFill);
        pStroke.setColor(Color.argb(65, 120, 188, 255));
        pStroke.setStrokeWidth(2f);
        canvas.drawRoundRect(tmpRect, 30, 30, pStroke);

        setText(30, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
        canvas.drawText("音源优选 / 手动换源", 568, 256, tp);
        setText(16, Typeface.NORMAL, Color.argb(175, 192, 210, 236), Paint.Align.LEFT);
        Models.Track cur = audio.currentTrack();
        canvas.drawText(cur == null ? "" : (cur.name + " · " + cur.artist + "（严格匹配原唱，切换自动续播）"), 568, 292, tp);

        if (probingSources) {
            setText(22, Typeface.NORMAL, Color.argb(200, 210, 226, 250), Paint.Align.CENTER);
            canvas.drawText("正在并行探测 QQ音乐 / 网易云 / B站高音质 / 酷我 原唱音源...", 960, 520, tp);
        } else if (probedSources.isEmpty()) {
            setText(22, Typeface.NORMAL, Color.argb(190, 210, 226, 250), Paint.Align.CENTER);
            canvas.drawText("暂未探测到更多原唱音源", 960, 520, tp);
        } else {
            for (int i = 0; i < Math.min(4, probedSources.size()); i++) {
                float appear = sectionStagger(modalEnterMs, 50 + i * 44, 260);
                if (appear <= 0.01f) continue;
                Models.ResolvedStream s = probedSources.get(i);
                float ry = 332 + i * 114f + 22f * (1f - appear);
                boolean focused = i == sourcePickerIdx;
                String sKey = "src:" + i;
                float ft = focusTracker.get(sKey, focused);
                float ps = itemPressScale(sKey, frameNowMs);

                canvas.save();
                canvas.translate(960f, ry + 49f - 3f * ft);
                float rowSc = (0.97f + 0.03f * appear) * (1f + 0.016f * ft) * ps;
                canvas.scale(rowSc, rowSc);
                canvas.translate(-960f, -(ry + 49f));

                tmpRect.set(564, ry, 1356, ry + 98);
                pFill.setColor(MotionKit.scaleAlpha(
                    MotionKit.lerpColor(Color.argb(135, 30, 38, 56), Color.rgb(38, 122, 255), ft), appear));
                canvas.drawRoundRect(tmpRect, 18, 18, pFill);
                if (ft > 0.02f) drawFocusRingAlpha(canvas, tmpRect, 18, ft * appear);

                setText(23, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, appear), Paint.Align.LEFT);
                canvas.drawText(s.sourceLabel + "  ·  " + s.qualityLabel, 598, ry + 44, tp);
                setText(15, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(215, 226, 236, 252), appear), Paint.Align.LEFT);
                canvas.drawText(s.isTrial ? "仅试听片段" : "完整原唱音频流 · 按确认键立即切换", 598, ry + 75, tp);
                canvas.restore();
            }
        }
        setText(16, Typeface.NORMAL, Color.argb(150, 175, 194, 224), Paint.Align.CENTER);
        canvas.drawText("↑ ↓ 选择音源 · OK 立即续播 · 返回键关闭", 960, 842, tp);
        canvas.restoreToCount(layer);
    }

    private void drawQueueDrawerModal(Canvas canvas, float mT) {
        float eased = MotionKit.easeOutCubic(mT);
        pFill.setShader(null);
        pFill.setColor(MotionKit.scaleAlpha(Color.argb(176, 4, 6, 12), eased));
        canvas.drawRect(0, 0, W, H, pFill);

        int layer = mT < 0.99f ? canvas.saveLayerAlpha(480, 60, 1900, 980, Math.round(255f * eased)) : canvas.save();
        float sc = 0.955f + 0.045f * eased;
        float dx = 56f * (1f - eased);
        float dy = 24f * (1f - eased);
        canvas.translate(1196f + dx, 520f + dy);
        canvas.scale(sc, sc);
        canvas.translate(-1196f, -520f);

        tmpRect.set(520, 96, 1872, 944);
        pFill.setColor(Color.rgb(18, 24, 38));
        canvas.drawRoundRect(tmpRect, 28, 28, pFill);
        pStroke.setColor(Color.argb(72, 112, 184, 255));
        pStroke.setStrokeWidth(2f);
        canvas.drawRoundRect(tmpRect, 28, 28, pStroke);

        setText(28, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
        canvas.drawText("当前播放列表 (" + currentQueue.size() + " 首)", 560, 152, tp);

        setText(16, Typeface.BOLD, Color.rgb(122, 194, 255), Paint.Align.RIGHT);
        canvas.drawText(playMode.label + "  ·  ↑ ↓ 选歌 · OK 立即播放 · 返回键关闭", 1832, 150, tp);

        if (currentQueue.isEmpty()) {
            setText(22, Typeface.NORMAL, Color.argb(175, 200, 214, 238), Paint.Align.CENTER);
            canvas.drawText("播放列表为空", 1196, 520, tp);
            canvas.restoreToCount(layer);
            return;
        }
        drawTrackTable(canvas, currentQueue, 556, 178, 1280, 742,
            true, queueDrawerIdx, queueDrawerScroll, true,
            queueDrawerMotion, "qd");
        canvas.restoreToCount(layer);
    }

    private void drawUpdateModal(Canvas canvas, float mT) {
        float eased = MotionKit.easeOutCubic(mT);
        pFill.setShader(null);
        pFill.setColor(MotionKit.scaleAlpha(Color.argb(182, 4, 6, 12), eased));
        canvas.drawRect(0, 0, W, H, pFill);

        int layer = mT < 0.99f ? canvas.saveLayerAlpha(460, 170, 1460, 890, Math.round(255f * eased)) : canvas.save();
        float sc = 0.93f + 0.07f * eased;
        float dy = 24f * (1f - eased);
        canvas.translate(960f, 530f + dy);
        canvas.scale(sc, sc);
        canvas.translate(-960f, -530f);

        tmpRect.set(500, 200, 1420, 860);
        pFill.setColor(Color.rgb(18, 24, 38));
        canvas.drawRoundRect(tmpRect, 30, 30, pFill);
        pStroke.setColor(Color.argb(96, 98, 180, 255));
        pStroke.setStrokeWidth(2.2f);
        canvas.drawRoundRect(tmpRect, 30, 30, pStroke);

        AppUpdater.UpdateInfo info = availableUpdate;
        String verTitle = info != null ? ("发现新版本  v" + info.versionName) : "软件更新";
        setText(32, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
        canvas.drawText(verTitle, 552, 268, tp);

        // Version transition pill
        String verDiff = "v" + appVersionText + "  →  v" + (info != null ? info.versionName : appVersionText);
        if (info != null && info.sizeBytes > 0) {
            verDiff += "   ·   " + AppUpdater.formatBytes(info.sizeBytes);
        }
        setText(16, Typeface.BOLD, Color.rgb(112, 198, 255), Paint.Align.LEFT);
        canvas.drawText(verDiff, 552, 306, tp);

        if (info != null && !info.sourceLabel.isEmpty()) {
            setText(15, Typeface.BOLD, Color.rgb(92, 232, 152), Paint.Align.RIGHT);
            canvas.drawText("通道：" + info.sourceLabel, 1368, 266, tp);
        }

        // Release notes box
        tmpRect2.set(552, 334, 1368, 600);
        pFill.setColor(Color.argb(135, 12, 17, 28));
        canvas.drawRoundRect(tmpRect2, 20, 20, pFill);
        pStroke.setColor(Color.argb(40, 255, 255, 255));
        pStroke.setStrokeWidth(1.4f);
        canvas.drawRoundRect(tmpRect2, 20, 20, pStroke);

        setText(16, Typeface.BOLD, Color.argb(185, 196, 214, 240), Paint.Align.LEFT);
        canvas.drawText("更新内容", 580, 370, tp);

        String notes = (info != null && !info.releaseNotes.isEmpty()) ? info.releaseNotes : "性能优化与体验提升";
        String[] rawLines = notes.split("\n");
        setText(18, Typeface.NORMAL, Color.argb(235, 236, 244, 255), Paint.Align.LEFT);
        float ny = 408f;
        int shown = 0;
        for (String line : rawLines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            canvas.drawText(ellipsize(trimmed, 760f), 580, ny, tp);
            ny += 34f;
            shown++;
            if (shown >= 5) break;
        }

        // Progress bar area (y = 626..704)
        float frac = (updateTotalBytes > 0L) ? clamp((float) updateDlBytes / updateTotalBytes, 0f, 1f) : (updateReadyToInstall ? 1f : 0f);
        if (updateDownloading || updateReadyToInstall || !updateStatusLine.isEmpty()) {
            tmpRect2.set(552, 636, 1368, 656);
            pFill.setColor(Color.argb(82, 255, 255, 255));
            canvas.drawRoundRect(tmpRect2, 10, 10, pFill);
            if (frac > 0.005f) {
                float fillW = Math.max(20f, (1368f - 552f) * frac);
                tmpRect2.set(552, 636, 552 + fillW, 656);
                pFill.setShader(new LinearGradient(552, 636, 552 + fillW, 656,
                    Color.rgb(52, 148, 255), Color.rgb(66, 224, 152), Shader.TileMode.CLAMP));
                canvas.drawRoundRect(tmpRect2, 10, 10, pFill);
                pFill.setShader(null);
            }
            String leftStat = updateStatusLine.isEmpty() ? "准备下载..." : updateStatusLine;
            String rightStat = updateDownloading
                ? (Math.round(frac * 100f) + "%  ·  " + AppUpdater.formatBytes(updateDlBytes)
                    + (updateSpeedBytes > 0 ? ("  ·  " + AppUpdater.formatBytes(updateSpeedBytes) + "/s") : ""))
                : (updateReadyToInstall ? "下载完成，可立即安装" : "");
            setText(16, Typeface.BOLD, Color.argb(225, 212, 228, 252), Paint.Align.LEFT);
            canvas.drawText(ellipsize(leftStat, 460f), 552, 690, tp);
            setText(16, Typeface.BOLD, Color.rgb(118, 198, 255), Paint.Align.RIGHT);
            canvas.drawText(rightStat, 1368, 690, tp);
        } else {
            setText(16, Typeface.NORMAL, Color.argb(175, 192, 208, 234), Paint.Align.LEFT);
            canvas.drawText("下载完成后将自动拉起系统安装界面，覆盖升级保留全部账号与歌单数据", 552, 668, tp);
        }

        // Action Buttons (y = 736..806)
        String primaryLabel = updateDownloading ? "取消下载" : (updateReadyToInstall ? "立即安装" : "立即下载并安装");
        String secondaryLabel = updateDownloading ? "后台下载" : "稍后再说";
        String[] btns = {primaryLabel, secondaryLabel};
        float[] bx = {552f, 976f};
        float bw = 392f;
        for (int i = 0; i < 2; i++) {
            boolean foc = (updateDialogBtnIdx == i);
            String bKey = "upd_btn:" + i;
            float ft = focusTracker.get(bKey, foc);
            float ps = itemPressScale(bKey, frameNowMs);
            float cx = bx[i] + bw * 0.5f;
            float cy = 771f;
            canvas.save();
            canvas.translate(cx, cy - 3f * ft);
            float bsc = (1f + 0.025f * ft) * ps;
            canvas.scale(bsc, bsc);
            canvas.translate(-cx, -cy);

            tmpRect2.set(bx[i], 736f, bx[i] + bw, 806f);
            int idleBg = (i == 0) ? Color.argb(195, 34, 108, 232) : Color.argb(120, 34, 42, 60);
            int focBg = (i == 0 && updateDownloading) ? Color.rgb(214, 68, 76) : Color.rgb(46, 136, 255);
            pFill.setColor(MotionKit.lerpColor(idleBg, focBg, ft));
            canvas.drawRoundRect(tmpRect2, 20, 20, pFill);
            if (ft > 0.02f) drawFocusRingAlpha(canvas, tmpRect2, 20, ft);
            setText(21, Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
            canvas.drawText(btns[i], cx, 779f, tp);
            canvas.restore();
        }

        canvas.restoreToCount(layer);
    }

    private void drawApiManagerModal(Canvas canvas, float mT) {
        float eased = MotionKit.easeOutCubic(mT);
        pFill.setShader(null);
        pFill.setColor(MotionKit.scaleAlpha(Color.argb(185, 4, 6, 12), eased));
        canvas.drawRect(0, 0, W, H, pFill);

        int layer = mT < 0.99f ? canvas.saveLayerAlpha(460, 140, 1460, 940, Math.round(255f * eased)) : canvas.save();
        float sc = 0.93f + 0.07f * eased;
        float dy = 24f * (1f - eased);
        canvas.translate(960f, 540f + dy);
        canvas.scale(sc, sc);
        canvas.translate(-960f, -540f);

        tmpRect.set(480, 160, 1440, 920);
        pFill.setColor(Color.rgb(18, 24, 38));
        canvas.drawRoundRect(tmpRect, 30, 30, pFill);
        pStroke.setColor(Color.argb(92, 92, 186, 255));
        pStroke.setStrokeWidth(2.2f);
        canvas.drawRoundRect(tmpRect, 30, 30, pStroke);

        setText(30, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
        canvas.drawText("播放源 API 管理（内置 4 源 · 支持自定义）", 528, 224, tp);
        setText(15, Typeface.NORMAL, Color.argb(185, 188, 208, 236), Paint.Align.LEFT);
        canvas.drawText("已内置 4 组直连音源自动级联容灾 · 任意槽位按 OK 均可替换为自建 HTTP API（留空恢复内置）", 528, 258, tp);

        String[] slots = client.getCustomSourceSlots();
        int activeSlot = client.getActiveCustomSourceSlot();
        for (int i = 0; i < 4; i++) {
            float ry = 290f + i * 116f;
            boolean focused = (apiManagerIdx == i);
            boolean isActive = (activeSlot == i);
            String k = "api_s:" + i;
            float ft = focusTracker.get(k, focused);
            float ps = itemPressScale(k, frameNowMs);

            canvas.save();
            canvas.translate(960f, ry + 48f - 2.5f * ft);
            float rsc = (1f + 0.014f * ft) * ps;
            canvas.scale(rsc, rsc);
            canvas.translate(-960f, -(ry + 48f));

            tmpRect2.set(528, ry, 1392, ry + 98);
            int idleBg = isActive ? Color.argb(150, 22, 48, 72) : Color.argb(128, 26, 33, 50);
            pFill.setColor(MotionKit.lerpColor(idleBg, Color.rgb(36, 118, 248), ft));
            canvas.drawRoundRect(tmpRect2, 18, 18, pFill);
            if (ft > 0.02f) drawFocusRingAlpha(canvas, tmpRect2, 18, ft);

            String title = MultiPlatformClient.getCustomSourceSlotTitle(i, slots[i]) + (isActive ? "   [当前优先]" : "");
            setText(20, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
            canvas.drawText(title, 558, ry + 40, tp);

            String urlPreview = ellipsize(MultiPlatformClient.getCustomSourceSlotDesc(slots[i]), 650f);
            setText(14.5f, Typeface.NORMAL, MotionKit.lerpColor(Color.argb(180, 192, 210, 236), Color.argb(242, 240, 248, 255), ft), Paint.Align.LEFT);
            canvas.drawText(urlPreview, 558, ry + 72, tp);

            setText(14, Typeface.BOLD, MotionKit.lerpColor(Color.rgb(118, 198, 255), Color.WHITE, ft), Paint.Align.RIGHT);
            canvas.drawText("← 启用 · OK 编辑 · → 测速", 1364, ry + 54, tp);
            canvas.restore();
        }

        if (!apiTestStatus.isEmpty()) {
            setText(17, Typeface.BOLD, Color.rgb(98, 232, 156), Paint.Align.CENTER);
            canvas.drawText(ellipsize(apiTestStatus, 840f), 960, 816, tp);
        }

        setText(16, Typeface.NORMAL, Color.argb(170, 184, 202, 230), Paint.Align.CENTER);
        canvas.drawText("↑ ↓ 选槽位  ·  ← 切换启用  ·  OK 编辑地址  ·  → 连通测速  ·  返回键关闭", 960, 876, tp);
        canvas.restoreToCount(layer);
    }

    private void drawParticleSettingsModal(Canvas canvas, float mT) {
        float eased = MotionKit.easeOutCubic(mT);
        pFill.setShader(null);
        pFill.setColor(MotionKit.scaleAlpha(Color.argb(188, 4, 6, 12), eased));
        canvas.drawRect(0, 0, W, H, pFill);

        int layer = mT < 0.99f ? canvas.saveLayerAlpha(460, 120, 1460, 960, Math.round(255f * eased)) : canvas.save();
        float sc = 0.93f + 0.07f * eased;
        float dy = 24f * (1f - eased);
        canvas.translate(960f, 540f + dy);
        canvas.scale(sc, sc);
        canvas.translate(-960f, -540f);

        tmpRect.set(480, 140, 1440, 940);
        pFill.setColor(Color.rgb(15, 20, 32));
        canvas.drawRoundRect(tmpRect, 30, 30, pFill);
        pStroke.setColor(Color.argb(90, 140, 198, 255));
        pStroke.setStrokeWidth(2.2f);
        canvas.drawRoundRect(tmpRect, 30, 30, pStroke);

        setText(30, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
        canvas.drawText("播放页底部星尘粒子设置（实时预览）", 528, 204, tp);
        setText(15, Typeface.NORMAL, Color.argb(180, 188, 208, 236), Paint.Align.LEFT);
        canvas.drawText("纯原生 Canvas 60fps 实时物理演算 · 仅在全屏沉浸播放页显示，暂停时缓缓沉落消失", 528, 236, tp);

        String[] densityOpts = {"轻柔 (90 颗)", "适中 (150 颗 · 默认)", "繁星 (220 颗)"};
        String[] mistOpts = {"关闭 (0%)", "微雾 (30%)", "柔和 (50% · 默认)", "明亮 (80%)"};
        String[] speedOpts = {"舒缓 (0.7x)", "标准 (1.0x · 默认)", "灵动 (1.4x)"};

        String[][] items = {
            {"底部粒子开关", client.isBottomParticlesEnabled() ? "已开启" : "已关闭"},
            {"颗粒数量密度", densityOpts[client.getParticleDensityLevel()]},
            {"底部白雾亮度", mistOpts[client.getParticleMistLevel()]},
            {"粒子飘升速度", speedOpts[client.getParticleSpeedLevel()]}
        };

        for (int i = 0; i < 4; i++) {
            float ry = 264f + i * 94f;
            boolean foc = (particleSettingsIdx == i);
            String k = "ps_row:" + i;
            float ft = focusTracker.get(k, foc);
            float ps = itemPressScale(k, frameNowMs);

            canvas.save();
            canvas.translate(960f, ry + 39f - 2f * ft);
            float rsc = (1f + 0.014f * ft) * ps;
            canvas.scale(rsc, rsc);
            canvas.translate(-960f, -(ry + 39f));

            tmpRect2.set(528, ry, 1392, ry + 78);
            pFill.setColor(MotionKit.lerpColor(Color.argb(135, 24, 31, 48), Color.rgb(36, 118, 248), ft));
            canvas.drawRoundRect(tmpRect2, 18, 18, pFill);
            if (ft > 0.02f) drawFocusRingAlpha(canvas, tmpRect2, 18, ft);

            setText(21, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
            canvas.drawText(items[i][0], 560, ry + 47, tp);
            setText(19, Typeface.BOLD, MotionKit.lerpColor(Color.rgb(122, 200, 255), Color.WHITE, ft), Paint.Align.RIGHT);
            canvas.drawText("‹  " + items[i][1] + "  ›", 1360, ry + 47, tp);
            canvas.restore();
        }

        // Live Real-Time Particle Preview Window inside modal (y = 656..864)!
        tmpRect2.set(528, 656, 1392, 864);
        pFill.setColor(Color.rgb(8, 11, 18));
        canvas.drawRoundRect(tmpRect2, 20, 20, pFill);
        pStroke.setColor(Color.argb(56, 255, 255, 255));
        pStroke.setStrokeWidth(1.5f);
        canvas.drawRoundRect(tmpRect2, 20, 20, pStroke);

        orbitLensPath.reset();
        orbitLensPath.addRoundRect(tmpRect2, 20, 20, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(orbitLensPath);
        canvas.translate(528f, 864f - H * 0.45f);
        canvas.scale(864f / W, 0.45f);
        drawBottomAmbientParticles(canvas);
        canvas.restore();

        setText(14, Typeface.BOLD, Color.argb(165, 210, 224, 246), Paint.Align.LEFT);
        canvas.drawText("实时效果预览", 550, 686, tp);

        setText(16, Typeface.NORMAL, Color.argb(170, 184, 202, 230), Paint.Align.CENTER);
        canvas.drawText("↑ ↓ 选参数  ·  ← → / OK 实时调整  ·  返回键保存并关闭", 960, 906, tp);
        canvas.restoreToCount(layer);
    }

    private void drawLockSettingsModal(Canvas canvas, float mT) {
        float eased = MotionKit.easeOutCubic(mT);
        pFill.setShader(null);
        pFill.setColor(MotionKit.scaleAlpha(Color.argb(192, 4, 6, 12), eased));
        canvas.drawRect(0, 0, W, H, pFill);

        int layer = mT < 0.99f ? canvas.saveLayerAlpha(460, 130, 1460, 950, Math.round(255f * eased)) : canvas.save();
        float sc = 0.93f + 0.07f * eased;
        float dy = 24f * (1f - eased);
        canvas.translate(960f, 540f + dy);
        canvas.scale(sc, sc);
        canvas.translate(-960f, -540f);

        tmpRect.set(480, 150, 1440, 930);
        pFill.setColor(Color.rgb(14, 18, 28));
        canvas.drawRoundRect(tmpRect, 30, 30, pFill);
        pStroke.setColor(Color.argb(90, 126, 192, 255));
        pStroke.setStrokeWidth(2.2f);
        canvas.drawRoundRect(tmpRect, 30, 30, pStroke);

        setText(30, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
        canvas.drawText("OLED 锁屏氛围设置", 528, 214, tp);
        setText(15, Typeface.NORMAL, Color.argb(180, 188, 208, 236), Paint.Align.LEFT);
        canvas.drawText("极简纯黑 OLED 时钟与动态滚词待机页（底部无粒子）· 锁屏时按任意键平滑返回", 528, 246, tp);

        boolean autoOn = client.isAutoLockEnabled();
        String[][] items = {
            {"自动待机开关", autoOn ? "已开启" : "已关闭"},
            {"无操作待机进入时长", autoOn ? client.getAutoLockDurationLabel() : (client.getAutoLockDurationLabel() + "（开关已关）")},
            {"OLED 防烧屏缓移", client.isLockBurnInOrbitEnabled() ? "已开启（默认）" : "已关闭"},
            {"立即进入锁屏氛围预览", "按 OK 立即体验 →"}
        };

        for (int i = 0; i < items.length; i++) {
            float ry = 276f + i * 94f;
            boolean focused = (lockSettingsIdx == i);
            String k = "lset:" + i;
            float ft = focusTracker.get(k, focused);
            float ps = itemPressScale(k, frameNowMs);

            canvas.save();
            canvas.translate(960f, ry + 39f - 2f * ft);
            float rsc = (1f + 0.015f * ft) * ps;
            canvas.scale(rsc, rsc);
            canvas.translate(-960f, -(ry + 39f));

            tmpRect2.set(528, ry, 1392, ry + 78);
            int idleBg = (i == 3) ? Color.argb(145, 22, 46, 72) : Color.argb(135, 22, 28, 44);
            pFill.setColor(MotionKit.lerpColor(idleBg, Color.rgb(36, 118, 248), ft));
            canvas.drawRoundRect(tmpRect2, 18, 18, pFill);
            if (ft > 0.02f) drawFocusRingAlpha(canvas, tmpRect2, 18, ft);

            setText(21, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
            canvas.drawText(items[i][0], 560, ry + 47, tp);
            int valColor = (i == 0 && !autoOn) ? Color.rgb(220, 150, 158) : Color.rgb(122, 200, 255);
            setText(19, Typeface.BOLD, MotionKit.lerpColor(valColor, Color.WHITE, ft), Paint.Align.RIGHT);
            String dispVal = (i == 3) ? items[i][1] : ("‹  " + items[i][1] + "  ›");
            canvas.drawText(dispVal, 1360, ry + 47, tp);
            canvas.restore();
        }

        // Miniature OLED Lock-Screen Preview Card inside modal (y = 668..846)
        tmpRect2.set(528, 668, 1392, 846);
        pFill.setColor(Color.rgb(3, 4, 7));
        canvas.drawRoundRect(tmpRect2, 20, 20, pFill);
        pStroke.setColor(Color.argb(56, 255, 255, 255));
        pStroke.setStrokeWidth(1.4f);
        canvas.drawRoundRect(tmpRect2, 20, 20, pStroke);

        Models.Track cur = activeDisplayTrack();
        Bitmap cover = cur == null ? null : host.lookupBitmap(cur.coverUrl);
        RectF miniArt = new RectF(564, 696, 676, 808);
        if (cover != null) {
            drawRoundedBitmap(canvas, cover, miniArt, 14f);
        } else {
            pFill.setColor(Color.rgb(24, 30, 46));
            canvas.drawRoundRect(miniArt, 14f, 14f, pFill);
            setText(36, Typeface.BOLD, Color.argb(120, 255, 255, 255), Paint.Align.CENTER);
            canvas.drawText("♪", miniArt.centerX(), miniArt.centerY() + 12, tp);
        }
        pFill.setColor(Color.argb(46, 255, 255, 255));
        canvas.drawRoundRect(566, 818, 674, 821, 1.5f, 1.5f, pFill);
        pFill.setColor(Color.argb(215, 232, 240, 255));
        canvas.drawRoundRect(566, 818, 624, 821, 1.5f, 1.5f, pFill);

        Calendar cal = Calendar.getInstance();
        String clk = String.format(Locale.US, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
        setText(46f, Typeface.NORMAL, Color.rgb(244, 248, 255), Paint.Align.LEFT);
        tp.setTypeface(thinClockTypeface);
        canvas.drawText(clk, 706, 740, tp);

        setText(15f, Typeface.NORMAL, Color.argb(150, 184, 198, 220), Paint.Align.LEFT);
        String summaryLine = autoOn
            ? ("自动待机已开启：播放中无操作 " + client.getAutoLockDurationLabel() + " 自动进入")
            : "自动待机已关闭：可随时通过播放页「锁屏氛围」手动进入";
        canvas.drawText(summaryLine, 706, 774, tp);
        setText(16f, Typeface.BOLD, Color.argb(225, 236, 242, 255), Paint.Align.LEFT);
        canvas.drawText(cur == null ? "听屿 lsleon · 极简黑底时钟与滚词" : ellipsize(cur.name + "  ·  " + cur.artist, 640), 706, 808, tp);

        setText(16, Typeface.NORMAL, Color.argb(170, 184, 202, 230), Paint.Align.CENTER);
        canvas.drawText("↑ ↓ 选参数  ·  ← → / OK 调整开关与时长  ·  返回键保存并关闭", 960, 896, tp);
        canvas.restoreToCount(layer);
    }

    private void drawToast(Canvas canvas, long now) {
        // Nimble toast ("提示轻快"): 220ms back-pop in, 260ms soft fade out
        float inT = MotionKit.clamp01((now - toastStartMs) / 220f);
        float outT = MotionKit.clamp01((toastUntilMs - now) / 260f);
        float alpha = Math.min(MotionKit.easeOutCubic(inT), MotionKit.easeOutCubic(outT));
        if (alpha <= 0.01f) return;
        float popScale = inT < 1f ? (0.90f + 0.10f * MotionKit.easeOutBack(inT, 1.35f)) : (0.96f + 0.04f * outT);
        float dy = inT < 1f ? (-24f * (1f - MotionKit.easeOutCubic(inT))) : (-12f * (1f - outT));

        setText(19, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, alpha), Paint.Align.CENTER);
        float tw = Math.min(1180, tp.measureText(toastText) + 64);

        canvas.save();
        canvas.translate(960f, 45f + dy);
        canvas.scale(popScale, popScale);
        canvas.translate(-960f, -45f);

        tmpRect.set(960 - tw / 2f, 20, 960 + tw / 2f, 70);
        pFill.setShader(null);
        pFill.setColor(MotionKit.scaleAlpha(Color.argb(238, 22, 32, 52), alpha));
        canvas.drawRoundRect(tmpRect, 25, 25, pFill);
        pStroke.setColor(MotionKit.scaleAlpha(Color.argb(125, 96, 174, 255), alpha));
        pStroke.setStrokeWidth(2f);
        canvas.drawRoundRect(tmpRect, 25, 25, pStroke);
        canvas.drawText(ellipsize(toastText, tw - 44), 960, 52, tp);
        canvas.restore();
    }

    // ---- D-pad Remote Control Handling ----

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        lastUserInputMs = SystemClock.uptimeMillis();
        if (ambientLockActive) {
            // Keep hardware volume keys functional without waking ambient lock screen
            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_MUTE) {
                return super.onKeyDown(keyCode, event);
            }
            // Dedicated media keys control playback cleanly right inside ambient lock mode
            if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY || keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE) {
                host.onTogglePlayPause();
                invalidate();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) {
                host.onNextTrack();
                invalidate();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
                host.onPrevTrack();
                invalidate();
                return true;
            }
            // Any other remote key immediately wakes & returns cleanly ("按任意键返回")
            setAmbientLockActive(false);
            invalidate();
            return true;
        }

        // Long-Press Left/Right Smooth Fast-Forward & Rewind (anywhere in Now Playing OR while scrubbing progress bar!)
        boolean isLR = (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT);
        if (isLR && modal == ModalType.NONE && audio.duration() > 0L) {
            boolean inNowPlaying = nowPlayingFullscreen;
            boolean onNpSeekbar = inNowPlaying && focusZone == FocusZone.NOW_PLAYING_CONTROLS && npControlFocus == 7;
            boolean onMiniSeekbar = !inNowPlaying && focusZone == FocusZone.MINI_BAR && miniBarScrubbing;
            if (inNowPlaying || onMiniSeekbar) {
                int rep = event == null ? 0 : event.getRepeatCount();
                if (rep == 0) {
                    removeCallbacks(holdStartRunnable);
                    holdKeyCode = keyCode;
                    longPressScrubActive = false;
                    if (onNpSeekbar || onMiniSeekbar) {
                        // Immediate gentle 3s fine tap step; holding >= 300ms seamlessly transitions to calm 11s/s glide!
                        holdDeferTapOnUp = false;
                        seekByWithChorusMagnet(keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ? SINGLE_SEEK_STEP_MS : -SINGLE_SEEK_STEP_MS);
                        postDelayed(holdStartRunnable, LONG_PRESS_THRESHOLD_MS);
                    } else {
                        // Elsewhere in Now Playing: defer button focus move to keyUp so holding never jumps focus!
                        holdDeferTapOnUp = true;
                        postDelayed(holdStartRunnable, LONG_PRESS_THRESHOLD_MS);
                    }
                    invalidate();
                    return true;
                } else {
                    // Android repeat event arrived -> start smooth 60fps continuous glide (throttling raw 50ms repeat spam!)
                    if (!longPressScrubActive && holdKeyCode == keyCode) {
                        removeCallbacks(holdStartRunnable);
                        beginLongPressScrub();
                    }
                    return true;
                }
            }
        }

        if (isConfirm(keyCode)) {
            triggerPress(currentFocusedKey());
        }
        if (handleKey(keyCode)) {
            invalidate();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if ((keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) && holdKeyCode == keyCode) {
            removeCallbacks(holdStartRunnable);
            if (longPressScrubActive) {
                cancelLongPressScrub(true);
                return true;
            }
            boolean deferTap = holdDeferTapOnUp;
            holdKeyCode = 0;
            holdDeferTapOnUp = false;
            if (deferTap && modal == ModalType.NONE && !ambientLockActive && nowPlayingFullscreen) {
                if (handleNowPlayingKey(keyCode)) {
                    invalidate();
                    return true;
                }
            }
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    private boolean handleKey(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY || keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE) {
            host.onTogglePlayPause();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) {
            host.onNextTrack();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
            host.onPrevTrack();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_VOICE_ASSIST || keyCode == KeyEvent.KEYCODE_SEARCH) {
            host.onRequestVoiceSearch();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (audio.currentTrack() != null) host.onRequestSourcePicker();
            else {
                activeTab = NAV_SETTINGS;
                sidebarFocus = NAV_SETTINGS;
                detailPlaylist = null;
                nowPlayingFullscreen = false;
                focusZone = FocusZone.CONTENT;
            }
            return true;
        }

        if (modal != ModalType.NONE) return handleModalKey(keyCode);
        if (nowPlayingFullscreen) return handleNowPlayingKey(keyCode);

        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (detailPlaylist != null) {
                detailPlaylist = null;
                pageEnterMs = SystemClock.uptimeMillis();
                focusZone = FocusZone.CONTENT;
                return true;
            }
            if (activeTab == NAV_SEARCH && searchKeyboardOpen && !searchResults.isEmpty()) {
                searchKeyboardOpen = false;
                searchFocusArea = 2;
                return true;
            }
            if (focusZone == FocusZone.MINI_BAR) {
                if (miniBarScrubbing) {
                    miniBarScrubbing = false;
                    return true;
                }
                focusZone = FocusZone.CONTENT;
                return true;
            }
            if (focusZone == FocusZone.CONTENT) {
                focusZone = FocusZone.SIDEBAR;
                sidebarFocus = activeTab;
                return true;
            }
            host.onRequestExit();
            return true;
        }

        if (focusZone == FocusZone.SIDEBAR) return handleSidebarKey(keyCode);
        if (focusZone == FocusZone.MINI_BAR) return handleMiniBarKey(keyCode);
        return handleContentKey(keyCode);
    }

    private boolean handleModalKey(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (modal == ModalType.LOGIN_QR) host.onCancelLoginPolling();
            closeModalSmooth();
            return true;
        }
        if (modal == ModalType.LOGIN_QR) {
            Models.LoginChannel[] all = Models.LoginChannel.values();
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                int idx = (activeLoginChannel.ordinal() - 1 + all.length) % all.length;
                host.onRequestLoginChannel(all[idx]);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                int idx = (activeLoginChannel.ordinal() + 1) % all.length;
                host.onRequestLoginChannel(all[idx]);
                return true;
            }
            if (isConfirm(keyCode)) {
                if (isCurrentChannelLoggedIn()) {
                    host.onLogoutChannel(activeLoginChannel);
                    host.onRequestLoginChannel(activeLoginChannel);
                } else if (activeLoginChannel == Models.LoginChannel.KUWO) {
                    host.onRequestKuwoCookieInput();
                } else {
                    host.onRequestLoginChannel(activeLoginChannel);
                }
                return true;
            }
            return true;
        }
        if (modal == ModalType.SOURCE_PICKER) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP && sourcePickerIdx > 0) {
                sourcePickerIdx--;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && sourcePickerIdx < probedSources.size() - 1) {
                sourcePickerIdx++;
                return true;
            }
            if (isConfirm(keyCode) && !probedSources.isEmpty()) {
                Models.ResolvedStream chosen = probedSources.get(clampInt(sourcePickerIdx, 0, probedSources.size() - 1));
                closeModalSmooth();
                host.onSelectStreamOverride(chosen);
                return true;
            }
            return true;
        }
        if (modal == ModalType.QUEUE_DRAWER) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP && queueDrawerIdx > 0) {
                queueDrawerIdx--;
                if (queueDrawerIdx < queueDrawerScroll) queueDrawerScroll = queueDrawerIdx;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && queueDrawerIdx < currentQueue.size() - 1) {
                queueDrawerIdx++;
                if (queueDrawerIdx >= queueDrawerScroll + 9) queueDrawerScroll = queueDrawerIdx - 8;
                return true;
            }
            if (isConfirm(keyCode) && !currentQueue.isEmpty()) {
                int idx = clampInt(queueDrawerIdx, 0, currentQueue.size() - 1);
                closeModalSmooth();
                host.onPlayTrack(currentQueue, idx);
                return true;
            }
            return true;
        }
        if (modal == ModalType.LOCK_SETTINGS) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP && lockSettingsIdx > 0) {
                lockSettingsIdx--;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && lockSettingsIdx < 3) {
                lockSettingsIdx++;
                return true;
            }
            if (lockSettingsIdx == 3) {
                if (isConfirm(keyCode) || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    closeModalSmooth();
                    setAmbientLockActive(true);
                }
                return true;
            }
            int dir = 0;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) dir = -1;
            else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || isConfirm(keyCode)) dir = 1;
            if (dir != 0) {
                if (lockSettingsIdx == 0) {
                    client.setAutoLockEnabled(!client.isAutoLockEnabled());
                } else if (lockSettingsIdx == 1) {
                    client.stepAutoLockDurationSec(dir);
                    if (!client.isAutoLockEnabled()) client.setAutoLockEnabled(true);
                } else if (lockSettingsIdx == 2) {
                    client.setLockBurnInOrbitEnabled(!client.isLockBurnInOrbitEnabled());
                }
                return true;
            }
            return true;
        }
        if (modal == ModalType.PARTICLE_SETTINGS) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP && particleSettingsIdx > 0) {
                particleSettingsIdx--;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && particleSettingsIdx < 3) {
                particleSettingsIdx++;
                return true;
            }
            int dir = 0;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) dir = -1;
            else if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || isConfirm(keyCode)) dir = 1;
            if (dir != 0) {
                if (particleSettingsIdx == 0) {
                    client.setBottomParticlesEnabled(!client.isBottomParticlesEnabled());
                } else if (particleSettingsIdx == 1) {
                    client.setParticleDensityLevel((client.getParticleDensityLevel() + dir + 3) % 3);
                } else if (particleSettingsIdx == 2) {
                    client.setParticleMistLevel((client.getParticleMistLevel() + dir + 4) % 4);
                } else {
                    client.setParticleSpeedLevel((client.getParticleSpeedLevel() + dir + 3) % 3);
                }
                return true;
            }
            return true;
        }
        if (modal == ModalType.API_MANAGER) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP && apiManagerIdx > 0) {
                apiManagerIdx--;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && apiManagerIdx < 3) {
                apiManagerIdx++;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                host.onSelectCustomSourceSlot(apiManagerIdx);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                host.onTestCustomSourceSlot(apiManagerIdx);
                return true;
            }
            if (isConfirm(keyCode)) {
                host.onEditCustomSourceSlot(apiManagerIdx);
                return true;
            }
            return true;
        }
        if (modal == ModalType.UPDATE_DIALOG) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && updateDialogBtnIdx > 0) {
                updateDialogBtnIdx = 0;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && updateDialogBtnIdx < 1) {
                updateDialogBtnIdx = 1;
                return true;
            }
            if (isConfirm(keyCode)) {
                if (updateDialogBtnIdx == 0) {
                    if (updateDownloading) {
                        host.onCancelUpdateDownload();
                    } else {
                        host.onStartUpdateDownload();
                    }
                } else {
                    closeModalSmooth();
                }
                return true;
            }
            return true;
        }
        return false;
    }

    private boolean handleNowPlayingKey(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (focusZone == FocusZone.NOW_PLAYING_RIGHT) {
                focusZone = FocusZone.NOW_PLAYING_CONTROLS;
                return true;
            }
            setFullscreenNowPlaying(false);
            return true;
        }

        if (focusZone == FocusZone.NOW_PLAYING_RIGHT) {
            List<Models.LyricLine> activeLines = activeLyrics().lines;
            int maxSize = npRightPanel == 0 ? activeLines.size()
                : (npRightPanel == 1 ? currentComments.size() : currentQueue.size());
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                focusZone = FocusZone.NOW_PLAYING_CONTROLS;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                npRightPanel = (npRightPanel + 1) % 3;
                resetRightPanelFocus();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                if (npRightFocusIdx > 0) {
                    npRightFocusIdx--;
                    syncRightScroll();
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (npRightFocusIdx < maxSize - 1) {
                    npRightFocusIdx++;
                    syncRightScroll();
                } else {
                    focusZone = FocusZone.NOW_PLAYING_CONTROLS;
                }
                return true;
            }
            if (isConfirm(keyCode)) {
                if (maxSize > 0) {
                    int idx = clampInt(npRightFocusIdx, 0, maxSize - 1);
                    if (npRightPanel == 0) {
                        Models.ResolvedStream curSt = audio.currentStream();
                        long offset = (curSt != null && curSt.isTrial) ? curSt.trialStartMs : 0L;
                        host.onSeekTo(Math.max(0L, activeLines.get(idx).timeMs - offset));
                        showToast("已跳转到该句歌词");
                    } else if (npRightPanel == 2) {
                        host.onPlayTrack(currentQueue, idx);
                    }
                }
                return true;
            }
            return true;
        }

        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            if (npControlFocus == 5) npControlFocus = 1;
            else if (npControlFocus == 6) npControlFocus = 2;
            else if (npControlFocus == 8) npControlFocus = 3;
            else if (npControlFocus <= 4) {
                npControlFocus = 7; // Move focus directly onto the interactive 01 Soundwave Seekbar!
            } else {
                focusZone = FocusZone.NOW_PLAYING_RIGHT;
                resetRightPanelFocus();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (npControlFocus == 7) npControlFocus = 2;
            else if (npControlFocus <= 1) npControlFocus = 5;
            else if (npControlFocus == 2) npControlFocus = 6;
            else if (npControlFocus <= 4) npControlFocus = 8;
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (npControlFocus == 7) {
                seekByWithChorusMagnet(-SINGLE_SEEK_STEP_MS);
            } else if (npControlFocus > 0 && npControlFocus <= 4) npControlFocus--;
            else if (npControlFocus == 6) npControlFocus = 5;
            else if (npControlFocus == 8) npControlFocus = 6;
            else seekByWithChorusMagnet(-SINGLE_SEEK_STEP_MS);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (npControlFocus == 7) {
                seekByWithChorusMagnet(SINGLE_SEEK_STEP_MS);
            } else if (npControlFocus < 4) npControlFocus++;
            else if (npControlFocus == 5) npControlFocus = 6;
            else if (npControlFocus == 6) npControlFocus = 8;
            else {
                focusZone = FocusZone.NOW_PLAYING_RIGHT;
                resetRightPanelFocus();
            }
            return true;
        }
        if (isConfirm(keyCode)) {
            switch (npControlFocus) {
                case 0: host.onTogglePlayMode(); break;
                case 1: host.onPrevTrack(); break;
                case 2: host.onTogglePlayPause(); break;
                case 3: host.onNextTrack(); break;
                case 4: host.onToggleLikeCurrent(); break;
                case 5:
                    npRightPanel = (npRightPanel + 1) % 3;
                    resetRightPanelFocus();
                    break;
                case 6: host.onRequestSourcePicker(); break;
                case 7: host.onTogglePlayPause(); break;
                case 8: setAmbientLockActive(true); break;
            }
            return true;
        }
        return false;
    }

    private void resetRightPanelFocus() {
        long now = SystemClock.uptimeMillis();
        npRightSwitchMs = now;
        if (npRightPanel == 0) {
            long lPos = lyricPositionMs(audio.position(), audio.currentStream());
            npRightFocusIdx = Math.max(0, LyricEngine.findActiveIndex(activeLyrics().lines, lPos));
        } else if (npRightPanel == 1) {
            npRightFocusIdx = 0;
            commentsScroll = 0;
            npCommentsMotion.triggerCascade(now, 0);
        } else {
            npRightFocusIdx = Math.max(0, currentQueueIdx);
            queueScroll = Math.max(0, currentQueueIdx - 2);
            npQueueMotion.triggerCascade(now, queueScroll);
        }
        syncRightScroll();
    }

    private void syncRightScroll() {
        if (npRightPanel == 1) {
            if (npRightFocusIdx < commentsScroll) commentsScroll = npRightFocusIdx;
            if (npRightFocusIdx >= commentsScroll + 5) commentsScroll = npRightFocusIdx - 4;
        } else if (npRightPanel == 2) {
            if (npRightFocusIdx < queueScroll) queueScroll = npRightFocusIdx;
            if (npRightFocusIdx >= queueScroll + 10) queueScroll = npRightFocusIdx - 9;
        }
    }

    private boolean handleSidebarKey(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            sidebarFocus = Math.max(NAV_ACCOUNT, sidebarFocus - 1);
            if (sidebarFocus != NAV_ACCOUNT) switchToTab(sidebarFocus);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            sidebarFocus = Math.min(NAV_SETTINGS, sidebarFocus + 1);
            if (sidebarFocus != NAV_ACCOUNT) switchToTab(sidebarFocus);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (sidebarFocus != NAV_ACCOUNT) switchToTab(sidebarFocus);
            focusZone = FocusZone.CONTENT;
            return true;
        }
        if (isConfirm(keyCode)) {
            if (sidebarFocus == NAV_ACCOUNT) {
                host.onRequestLoginChannel(activeLoginChannel);
            } else {
                switchToTab(sidebarFocus);
                focusZone = FocusZone.CONTENT;
            }
            return true;
        }
        return false;
    }

    private void switchToTab(int tab) {
        if (activeTab == tab && detailPlaylist == null) return;
        long now = SystemClock.uptimeMillis();
        activeTab = tab;
        detailPlaylist = null;
        pageEnterMs = now;
        if (tab == NAV_HOME) {
            homePlScrollMotion.triggerCascade(now, homePlaylistScroll);
        } else if (tab == NAV_EXPLORE) {
            exploreGridMotion.triggerCascade(now, exploreScrollRow);
        } else if (tab == NAV_MY_LIBRARY) {
            myLibGridMotion.triggerCascade(now, myLibScroll);
            myLibTableMotion.triggerCascade(now, myLibScroll);
            if (neteaseLoggedIn || qqLoggedIn || qishuiLoggedIn) host.onRefreshUserPlaylists();
        } else if (tab == NAV_LIKED) {
            likedTableMotion.triggerCascade(now, likedScroll);
        } else if (tab == NAV_SEARCH) {
            if (searchResults.isEmpty()) {
                searchKeyboardOpen = true;
                searchKbFocusPanel = 0;
            } else {
                searchTableMotion.triggerCascade(now, searchScroll);
            }
        }
    }

    private boolean handleMiniBarKey(int keyCode) {
        if (miniBarScrubbing) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                seekByWithChorusMagnet(-SINGLE_SEEK_STEP_MS);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                seekByWithChorusMagnet(SINGLE_SEEK_STEP_MS);
                return true;
            }
            if (isConfirm(keyCode) || keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
                miniBarScrubbing = false;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                miniBarScrubbing = false;
                focusZone = FocusZone.CONTENT;
                return true;
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            focusZone = FocusZone.CONTENT;
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (miniBarFocus > 0) miniBarFocus--;
            else moveFocusToSidebar();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (miniBarFocus < 7) miniBarFocus++;
            return true;
        }
        if (isConfirm(keyCode)) {
            switch (miniBarFocus) {
                case 0: setFullscreenNowPlaying(true); break;
                case 1:
                    if (activeDisplayTrack() == null || audio.duration() <= 0) {
                        showToast("请先播放一首歌曲后再拖动进度");
                    } else {
                        miniBarScrubbing = true;
                        lastScrubActionMs = SystemClock.uptimeMillis();
                        showToast("音浪进度拖动模式：按 ← → 调节进度，OK 确认");
                    }
                    break;
                case 2: host.onPrevTrack(); break;
                case 3: host.onTogglePlayPause(); break;
                case 4: host.onNextTrack(); break;
                case 5: host.onToggleLikeCurrent(); break;
                case 6: host.onRequestSourcePicker(); break;
                case 7: openQueueDrawer(); break;
            }
            return true;
        }
        return false;
    }

    private boolean handleContentKey(int keyCode) {
        if (detailPlaylist != null) return handleDetailKey(keyCode);
        switch (activeTab) {
            case NAV_HOME: return handleHomeKey(keyCode);
            case NAV_EXPLORE: return handleExploreKey(keyCode);
            case NAV_SEARCH: return handleSearchKey(keyCode);
            case NAV_COVERFLOW: return handleCoverFlowKey(keyCode);
            case NAV_LIKED: return handleLikedKey(keyCode);
            case NAV_STATS: return handleStatsKey(keyCode);
            case NAV_MY_LIBRARY: return handleMyLibKey(keyCode);
            case NAV_SETTINGS: return handleSettingsKey(keyCode);
            default: return false;
        }
    }

    private boolean handleStatsKey(int keyCode) {
        if (statsFocusArea == 0) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (statsDayIdx > 0) statsDayIdx--;
                else statsFocusArea = 1;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (statsDayIdx < 6) statsDayIdx++;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                focusZone = FocusZone.MINI_BAR;
                return true;
            }
            if (isConfirm(keyCode)) {
                Models.ListeningStats st = client.getListeningStats();
                if (!st.recentDays.isEmpty()) {
                    Models.DayStat d = st.recentDays.get(clampInt(statsDayIdx, 0, st.recentDays.size() - 1));
                    showToast(d.dateKey + "（" + d.weekday + "）：听歌 " + formatDurationShort(d.seconds) + " · " + d.playCount + " 首");
                }
                return true;
            }
        } else {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                moveFocusToSidebar();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                statsFocusArea = 0;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                focusZone = FocusZone.MINI_BAR;
                return true;
            }
            if (isConfirm(keyCode)) {
                if (!neteaseLoggedIn) {
                    host.onRequestLoginChannel(Models.LoginChannel.NETEASE);
                } else if (activeDisplayTrack() != null) {
                    setFullscreenNowPlaying(true);
                } else {
                    host.onStartPersonalFm();
                }
                return true;
            }
        }
        return false;
    }

    private boolean handleHomeKey(int keyCode) {
        List<Models.Playlist> activePls = getActiveHomePlaylists();
        if (homeSection == 0) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (homeHeroIdx > 0) homeHeroIdx--;
                else moveFocusToSidebar();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (homeHeroIdx < 4) homeHeroIdx++;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                homeSection = 1;
                return true;
            }
            if (isConfirm(keyCode)) {
                if (homeHeroIdx == 0) host.onOpenQqLikedPlaylist();
                else if (homeHeroIdx == 1) host.onOpenQqGuessYouLike();
                else if (homeHeroIdx == 2) host.onOpenDailyRecommend();
                else if (homeHeroIdx == 3) host.onOpenQishuiModeFeed(client.getQishuiFeedMode());
                else openSearchVirtualKeyboard();
                return true;
            }
        } else if (homeSection == 1) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (homeRefreshFocused) {
                    homeRefreshFocused = false;
                } else if (homePlaylistTab > 0) {
                    homePlaylistTab--;
                    homePlaylistIdx = 0;
                    homePlaylistScroll = 0;
                    homePlScrollMotion.triggerCascade(SystemClock.uptimeMillis(), 0);
                } else moveFocusToSidebar();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (!homeRefreshFocused && homePlaylistTab < HOME_PL_TABS.length - 1) {
                    homePlaylistTab++;
                    homePlaylistIdx = 0;
                    homePlaylistScroll = 0;
                    homePlScrollMotion.triggerCascade(SystemClock.uptimeMillis(), 0);
                } else if (!homeRefreshFocused) {
                    homeRefreshFocused = true;
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                homeRefreshFocused = false;
                homeSection = 0;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                homeRefreshFocused = false;
                if (!activePls.isEmpty()) homeSection = 2;
                else if (!homeNewSongs.isEmpty()) homeSection = 3;
                else focusZone = FocusZone.MINI_BAR;
                return true;
            }
            if (isConfirm(keyCode)) {
                if (homeRefreshFocused) {
                    host.onRefreshHomeDiscovery();
                } else if (!activePls.isEmpty()) {
                    homeSection = 2;
                }
                return true;
            }
        } else if (homeSection == 2) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (homePlaylistIdx > 0) homePlaylistIdx--;
                else moveFocusToSidebar();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (homePlaylistIdx < activePls.size() - 1) homePlaylistIdx++;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                homeSection = 1;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (!homeNewSongs.isEmpty()) homeSection = 3;
                else focusZone = FocusZone.MINI_BAR;
                return true;
            }
            if (isConfirm(keyCode) && !activePls.isEmpty()) {
                host.onOpenPlaylist(activePls.get(clampInt(homePlaylistIdx, 0, activePls.size() - 1)));
                return true;
            }
        } else {
            int count = Math.min(9, homeNewSongs.size());
            if (count == 0) {
                homeSection = 0;
                return true;
            }
            int col = homeSongIdx / 3;
            int row = homeSongIdx % 3;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (col > 0) homeSongIdx = Math.min(count - 1, (col - 1) * 3 + row);
                else moveFocusToSidebar();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                int next = (col + 1) * 3 + row;
                if (next < count) homeSongIdx = next;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                if (row > 0) homeSongIdx--;
                else homeSection = activePls.isEmpty() ? 1 : 2;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (row < 2 && homeSongIdx + 1 < count && (homeSongIdx + 1) / 3 == col) homeSongIdx++;
                else focusZone = FocusZone.MINI_BAR;
                return true;
            }
            if (isConfirm(keyCode)) {
                host.onPlayTrack(homeNewSongs, clampInt(homeSongIdx, 0, homeNewSongs.size() - 1));
                return true;
            }
        }
        return false;
    }

    private boolean handleExploreKey(int keyCode) {
        if (exploreFocusArea == 0) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (exploreCatIdx > 0) {
                    exploreCatIdx--;
                    applyExploreCategory();
                } else moveFocusToSidebar();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (exploreCatIdx < EXPLORE_CATS.length - 1) {
                    exploreCatIdx++;
                    applyExploreCategory();
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && !explorePlaylists.isEmpty()) {
                exploreFocusArea = 1;
                return true;
            }
            if (isConfirm(keyCode)) {
                applyExploreCategory();
                return true;
            }
        } else {
            int cols = 5;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (exploreGridIdx % cols == 0) moveFocusToSidebar();
                else exploreGridIdx--;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (exploreGridIdx + 1 < explorePlaylists.size()) exploreGridIdx++;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                if (exploreGridIdx >= cols) exploreGridIdx -= cols;
                else exploreFocusArea = 0;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (exploreGridIdx + cols < explorePlaylists.size()) exploreGridIdx += cols;
                else focusZone = FocusZone.MINI_BAR;
                return true;
            }
            if (isConfirm(keyCode) && !explorePlaylists.isEmpty()) {
                host.onOpenPlaylist(explorePlaylists.get(clampInt(exploreGridIdx, 0, explorePlaylists.size() - 1)));
                return true;
            }
        }
        return false;
    }

    private void applyExploreCategory() {
        String cat = EXPLORE_CATS[exploreCatIdx];
        if (exploreCatIdx == 0 && !toplists.isEmpty()) setExplorePlaylists(toplists);
        else host.onSelectExploreCategory(cat);
    }

    private boolean handleSearchKey(int keyCode) {
        if (searchKeyboardOpen) return handleVirtualKeyboardKey(keyCode);

        if (searchFocusArea == 0) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                moveFocusToSidebar();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                searchFocusArea = 3;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                searchFocusArea = 1;
                return true;
            }
            if (isConfirm(keyCode)) {
                searchKeyboardOpen = true;
                searchKbFocusPanel = 0;
                return true;
            }
        } else if (searchFocusArea == 3) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                searchFocusArea = 0;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                searchFocusArea = 1;
                return true;
            }
            if (isConfirm(keyCode)) {
                host.onRequestVoiceSearch();
                return true;
            }
        } else if (searchFocusArea == 1) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (searchFilterIdx > 0) searchFilterIdx--;
                else moveFocusToSidebar();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (searchFilterIdx < SEARCH_FILTERS.length - 1) searchFilterIdx++;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                searchFocusArea = 0;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (!searchResults.isEmpty()) searchFocusArea = 2;
                else focusZone = FocusZone.MINI_BAR;
                return true;
            }
            if (isConfirm(keyCode) && !searchQuery.isEmpty()) {
                host.onExecuteSearch(searchQuery, SEARCH_FILTERS[searchFilterIdx]);
                return true;
            }
        } else {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                moveFocusToSidebar();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                if (searchResultIdx > 0) {
                    searchResultIdx--;
                    if (searchResultIdx < searchScroll) searchScroll = searchResultIdx;
                } else searchFocusArea = 1;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (searchResultIdx < searchResults.size() - 1) {
                    searchResultIdx++;
                    if (searchResultIdx >= searchScroll + 9) searchScroll = searchResultIdx - 8;
                } else focusZone = FocusZone.MINI_BAR;
                return true;
            }
            if (isConfirm(keyCode) && !searchResults.isEmpty()) {
                host.onPlayTrack(searchResults, clampInt(searchResultIdx, 0, searchResults.size() - 1));
                return true;
            }
        }
        return false;
    }

    private boolean handleVirtualKeyboardKey(int keyCode) {
        List<Models.SearchSuggestion> suggestions = getVisibleSuggestions();
        int maxSuggest = Math.min(8, suggestions.size());

        if (searchKbFocusPanel == 0) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (kbCol > 0) kbCol--;
                else moveFocusToSidebar();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (kbCol < KB_KEYS[kbRow].length - 1) kbCol++;
                else if (maxSuggest > 0) {
                    searchKbFocusPanel = 1;
                    suggestIdx = clampInt(suggestIdx, 0, maxSuggest - 1);
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                if (kbRow > 0) kbRow--;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (kbRow < KB_KEYS.length - 1) kbRow++;
                else focusZone = FocusZone.MINI_BAR;
                return true;
            }
            if (isConfirm(keyCode)) {
                String key = KB_KEYS[kbRow][kbCol];
                if ("空格".equals(key)) {
                    if (!searchDraft.isEmpty() && !searchDraft.endsWith(" ")) {
                        searchDraft += " ";
                        host.onQuerySuggestions(searchDraft);
                    }
                } else if ("退格".equals(key)) {
                    if (!searchDraft.isEmpty()) {
                        searchDraft = searchDraft.substring(0, searchDraft.length() - 1);
                        if (searchDraft.isEmpty()) liveSuggestions.clear();
                        else host.onQuerySuggestions(searchDraft);
                    }
                } else if ("清空".equals(key)) {
                    searchDraft = "";
                    liveSuggestions.clear();
                } else if ("语音搜歌".equals(key)) {
                    host.onRequestVoiceSearch();
                } else if ("搜索".equals(key)) {
                    if (!searchDraft.trim().isEmpty()) {
                        host.onExecuteSearch(searchDraft.trim(), SEARCH_FILTERS[searchFilterIdx]);
                    } else {
                        showToast("请先输入拼音或点击右侧热门歌曲");
                    }
                } else if ("关闭".equals(key)) {
                    if (!searchResults.isEmpty()) {
                        searchKeyboardOpen = false;
                        searchFocusArea = 2;
                    } else {
                        moveFocusToSidebar();
                    }
                } else {
                    if (searchDraft.length() < 32) {
                        searchDraft += key.toLowerCase();
                        host.onQuerySuggestions(searchDraft);
                    }
                }
                return true;
            }
            return false;
        } else {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                searchKbFocusPanel = 0;
                kbCol = KB_KEYS[kbRow].length - 1;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                if (suggestIdx > 0) suggestIdx--;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (suggestIdx < maxSuggest - 1) suggestIdx++;
                else focusZone = FocusZone.MINI_BAR;
                return true;
            }
            if (isConfirm(keyCode) && maxSuggest > 0) {
                Models.SearchSuggestion picked = suggestions.get(clampInt(suggestIdx, 0, maxSuggest - 1));
                searchDraft = picked.queryText;
                host.onExecuteSearch(picked.queryText, SEARCH_FILTERS[searchFilterIdx]);
                return true;
            }
            return false;
        }
    }

    private boolean handleCoverFlowKey(int keyCode) {
        List<Models.Playlist> items = getCoverFlowItems();
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (coverFlowIdx > 0) coverFlowIdx--;
            else moveFocusToSidebar();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (coverFlowIdx < items.size() - 1) coverFlowIdx++;
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            focusZone = FocusZone.MINI_BAR;
            return true;
        }
        if (isConfirm(keyCode) && !items.isEmpty()) {
            host.onOpenPlaylist(items.get(clampInt(coverFlowIdx, 0, items.size() - 1)));
            return true;
        }
        return false;
    }

    private boolean handleLikedKey(int keyCode) {
        List<Models.Track> list = likedSubTab == 0 ? client.getLikedTracks() : client.getRecentTracks();
        if (likedFocusArea == 0) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (likedSubTab > 0) {
                    likedSubTab = 0;
                    likedListIdx = 0;
                    likedScroll = 0;
                    likedTableMotion.triggerCascade(SystemClock.uptimeMillis(), 0);
                } else moveFocusToSidebar();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                likedSubTab = 1;
                likedListIdx = 0;
                likedScroll = 0;
                likedTableMotion.triggerCascade(SystemClock.uptimeMillis(), 0);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (!list.isEmpty()) likedFocusArea = 1;
                else focusZone = FocusZone.MINI_BAR;
                return true;
            }
        } else {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                moveFocusToSidebar();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                if (likedListIdx > 0) {
                    likedListIdx--;
                    if (likedListIdx < likedScroll) likedScroll = likedListIdx;
                } else likedFocusArea = 0;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (likedListIdx < list.size() - 1) {
                    likedListIdx++;
                    if (likedListIdx >= likedScroll + 10) likedScroll = likedListIdx - 9;
                } else focusZone = FocusZone.MINI_BAR;
                return true;
            }
            if (isConfirm(keyCode) && !list.isEmpty()) {
                host.onPlayTrack(list, clampInt(likedListIdx, 0, list.size() - 1));
                return true;
            }
        }
        return false;
    }

    private boolean handleMyLibKey(int keyCode) {
        if (myLibFocusArea == 0) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (myLibSubTab > 0) {
                    myLibSubTab--;
                    myLibItemIdx = 0;
                    myLibScroll = 0;
                    long now = SystemClock.uptimeMillis();
                    myLibGridMotion.triggerCascade(now, 0);
                    myLibTableMotion.triggerCascade(now, 0);
                } else moveFocusToSidebar();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (myLibSubTab < 4) {
                    myLibSubTab++;
                    myLibItemIdx = 0;
                    myLibScroll = 0;
                    long now = SystemClock.uptimeMillis();
                    myLibGridMotion.triggerCascade(now, 0);
                    myLibTableMotion.triggerCascade(now, 0);
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (myLibSubTab == 0 && !userPlaylists.isEmpty()) myLibFocusArea = 1;
                else if (myLibSubTab == 1 && !qqUserPlaylists.isEmpty()) myLibFocusArea = 1;
                else if (myLibSubTab == 2 && !qishuiUserPlaylists.isEmpty()) myLibFocusArea = 1;
                else if (myLibSubTab == 3 && !client.getLocalTracks().isEmpty()) myLibFocusArea = 1;
                else focusZone = FocusZone.MINI_BAR;
                return true;
            }
            if (isConfirm(keyCode)) {
                if (myLibSubTab == 4) host.onPickLocalAudio();
                else if (myLibSubTab == 0 && !neteaseLoggedIn) host.onRequestLoginChannel(Models.LoginChannel.NETEASE);
                else if (myLibSubTab == 1 && !qqLoggedIn) host.onRequestLoginChannel(Models.LoginChannel.QQ_MUSIC_QQ);
                else if (myLibSubTab == 2 && !qishuiLoggedIn) host.onRequestLoginChannel(Models.LoginChannel.QISHUI);
                return true;
            }
        } else if (myLibSubTab == 0 || myLibSubTab == 1 || myLibSubTab == 2) {
            List<Models.Playlist> pls = myLibSubTab == 0 ? userPlaylists : (myLibSubTab == 1 ? qqUserPlaylists : qishuiUserPlaylists);
            int cols = 5;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (myLibItemIdx % cols == 0) moveFocusToSidebar();
                else myLibItemIdx--;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (myLibItemIdx + 1 < pls.size()) myLibItemIdx++;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                if (myLibItemIdx >= cols) myLibItemIdx -= cols;
                else myLibFocusArea = 0;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (myLibItemIdx + cols < pls.size()) myLibItemIdx += cols;
                else focusZone = FocusZone.MINI_BAR;
                return true;
            }
            if (isConfirm(keyCode) && !pls.isEmpty()) {
                host.onOpenPlaylist(pls.get(clampInt(myLibItemIdx, 0, pls.size() - 1)));
                return true;
            }
        } else {
            List<Models.Track> locals = client.getLocalTracks();
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                moveFocusToSidebar();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                if (myLibItemIdx > 0) {
                    myLibItemIdx--;
                    if (myLibItemIdx < myLibScroll) myLibScroll = myLibItemIdx;
                } else myLibFocusArea = 0;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (myLibItemIdx < locals.size() - 1) {
                    myLibItemIdx++;
                    if (myLibItemIdx >= myLibScroll + 10) myLibScroll = myLibItemIdx - 9;
                } else focusZone = FocusZone.MINI_BAR;
                return true;
            }
            if (isConfirm(keyCode) && !locals.isEmpty()) {
                host.onPlayTrack(locals, clampInt(myLibItemIdx, 0, locals.size() - 1));
                return true;
            }
        }
        return false;
    }

    private boolean handleSettingsKey(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            moveFocusToSidebar();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && settingsIdx == 4) {
            setAmbientLockActive(true);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            if (settingsIdx > 0) settingsIdx--;
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (settingsIdx < 10) settingsIdx++;
            else focusZone = FocusZone.MINI_BAR;
            return true;
        }
        if (isConfirm(keyCode)) {
            switch (settingsIdx) {
                case 0: host.onCheckForUpdates(true); break;
                case 1: host.onCycleStartupPage(); break;
                case 2: host.onToggleBootAutoStart(); break;
                case 3: openParticleSettingsModal(); break;
                case 4: openLockSettingsModal(); break;
                case 5: host.onCycleSourceMode(); break;
                case 6: host.onCycleQuality(); break;
                case 7: host.onToggleAmll(); break;
                case 8: host.onRequestCustomSourceInput(); break;
                case 9: host.onPickLocalAudio(); break;
                case 10: host.onRequestLoginChannel(activeLoginChannel); break;
            }
            return true;
        }
        return false;
    }

    private Models.QishuiFeedMode resolveActiveQishuiModeForPlaylist(Models.Playlist pl) {
        if (pl != null && pl.id != null && pl.id.startsWith("qishui_mode:")) {
            return Models.QishuiFeedMode.fromId(pl.id.substring("qishui_mode:".length()));
        }
        return client.getQishuiFeedMode();
    }

    private boolean handleDetailKey(int keyCode) {
        boolean isDynamic = MultiPlatformClient.isDynamicFeedPlaylist(detailPlaylist);
        boolean isQishuiMode = MultiPlatformClient.isQishuiModePlaylist(detailPlaylist);
        int maxBtn = isQishuiMode ? 6 : (isDynamic ? 2 : 1);
        if (detailBtnIdx > maxBtn) detailBtnIdx = maxBtn;
        if (detailFocusArea == 0) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (detailBtnIdx > 0) detailBtnIdx--;
                else moveFocusToSidebar();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (detailBtnIdx < maxBtn) detailBtnIdx++;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && !detailTracks.isEmpty()) {
                detailFocusArea = 1;
                return true;
            }
            if (isConfirm(keyCode)) {
                if (detailBtnIdx == 0 && !detailTracks.isEmpty()) host.onPlayTrack(detailTracks, 0);
                else if (detailBtnIdx == 1) {
                    detailPlaylist = null;
                    pageEnterMs = SystemClock.uptimeMillis();
                } else if (detailBtnIdx == 2 && isDynamic && detailPlaylist != null) {
                    host.onRefreshPlaylistDetail(detailPlaylist);
                } else if (detailBtnIdx >= 3 && detailBtnIdx <= 6 && isQishuiMode) {
                    Models.QishuiFeedMode[] qModes = Models.QishuiFeedMode.values();
                    Models.QishuiFeedMode chosen = qModes[detailBtnIdx - 3];
                    host.onOpenQishuiModeFeed(chosen);
                }
                return true;
            }
        } else {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                moveFocusToSidebar();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                if (detailTrackIdx > 0) {
                    detailTrackIdx--;
                    if (detailTrackIdx < detailScroll) detailScroll = detailTrackIdx;
                } else detailFocusArea = 0;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (detailTrackIdx < detailTracks.size() - 1) {
                    detailTrackIdx++;
                    if (detailTrackIdx >= detailScroll + 9) detailScroll = detailTrackIdx - 8;
                } else focusZone = FocusZone.MINI_BAR;
                return true;
            }
            if (isConfirm(keyCode) && !detailTracks.isEmpty()) {
                host.onPlayTrack(detailTracks, clampInt(detailTrackIdx, 0, detailTracks.size() - 1));
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        lastUserInputMs = SystemClock.uptimeMillis();
        float lx = event.getX() / Math.max(0.01f, viewScaleX);
        float ly = event.getY() / Math.max(0.01f, viewScaleY);
        int action = event.getAction();

        if (ambientLockActive) {
            if (action == MotionEvent.ACTION_UP) {
                setAmbientLockActive(false);
                invalidate();
            }
            return true;
        }

        // Direct smooth touch/mouse dragging on Full-Screen Now Playing & Mini-Bar Soundwave Seekbars!
        if (modal == ModalType.NONE) {
            if (nowPlayingFullscreen) {
                if (action == MotionEvent.ACTION_DOWN && ly >= 686 && ly <= 758 && lx >= 96 && lx <= 716) {
                    touchScrubbingNp = true;
                    touchSnappedChorus = false;
                    touchScrubFrac = applyTouchChorusMagnet(clamp((lx - 112f) / (700f - 112f), 0f, 1f), audio.duration());
                    lastScrubActionMs = SystemClock.uptimeMillis();
                    invalidate();
                    return true;
                }
                if (touchScrubbingNp && action == MotionEvent.ACTION_MOVE) {
                    touchScrubFrac = applyTouchChorusMagnet(clamp((lx - 112f) / (700f - 112f), 0f, 1f), audio.duration());
                    lastScrubActionMs = SystemClock.uptimeMillis();
                    invalidate();
                    return true;
                }
                if (touchScrubbingNp && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
                    touchScrubbingNp = false;
                    boolean wasSnapped = touchSnappedChorus;
                    touchSnappedChorus = false;
                    long dur = audio.duration();
                    if (dur > 0) {
                        long targetMs = Math.round(dur * touchScrubFrac);
                        host.onSeekTo(targetMs);
                        if (wasSnapped) showToast("✦ 已磁吸至高潮点 " + Models.formatTime(targetMs));
                    }
                    invalidate();
                    return true;
                }
            } else {
                float shiftX = browseContentShiftX();
                float adjX = lx - shiftX;
                if (action == MotionEvent.ACTION_DOWN && ly >= 962 && ly <= 1044 && adjX >= 848 && adjX <= 1296) {
                    touchScrubbingMini = true;
                    touchSnappedChorus = false;
                    touchScrubFrac = applyTouchChorusMagnet(clamp((adjX - 858f) / (1284f - 858f), 0f, 1f), audio.duration());
                    lastScrubActionMs = SystemClock.uptimeMillis();
                    invalidate();
                    return true;
                }
                if (touchScrubbingMini && action == MotionEvent.ACTION_MOVE) {
                    touchScrubFrac = applyTouchChorusMagnet(clamp((adjX - 858f) / (1284f - 858f), 0f, 1f), audio.duration());
                    lastScrubActionMs = SystemClock.uptimeMillis();
                    invalidate();
                    return true;
                }
                if (touchScrubbingMini && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
                    touchScrubbingMini = false;
                    boolean wasSnapped = touchSnappedChorus;
                    touchSnappedChorus = false;
                    long dur = audio.duration();
                    if (dur > 0) {
                        long targetMs = Math.round(dur * touchScrubFrac);
                        host.onSeekTo(targetMs);
                        if (wasSnapped) showToast("✦ 已磁吸至高潮点 " + Models.formatTime(targetMs));
                    }
                    invalidate();
                    return true;
                }
            }
        }

        if (action != MotionEvent.ACTION_UP) return true;
        if (modal == ModalType.LOGIN_QR) {
            if (ly >= 198 && ly <= 268) {
                Models.LoginChannel[] all = Models.LoginChannel.values();
                float tabW = 172f;
                float tabGap = 10f;
                float startX = 960f - (all.length * tabW + (all.length - 1) * tabGap) / 2f;
                int idx = (int) ((lx - startX) / (tabW + tabGap));
                if (lx >= startX && idx >= 0 && idx < all.length) {
                    host.onRequestLoginChannel(all[idx]);
                }
            } else {
                host.onCancelLoginPolling();
                closeModalSmooth();
            }
            invalidate();
            return true;
        }
        if (modal == ModalType.LOCK_SETTINGS) {
            if (lx < 480 || lx > 1440 || ly < 150 || ly > 930) {
                closeModalSmooth();
            } else if (ly >= 276 && ly <= 646) {
                int idx = clampInt((int) ((ly - 276f) / 94f), 0, 3);
                lockSettingsIdx = idx;
                if (idx == 0) client.setAutoLockEnabled(!client.isAutoLockEnabled());
                else if (idx == 1) {
                    client.stepAutoLockDurationSec(1);
                    if (!client.isAutoLockEnabled()) client.setAutoLockEnabled(true);
                } else if (idx == 2) client.setLockBurnInOrbitEnabled(!client.isLockBurnInOrbitEnabled());
                else {
                    closeModalSmooth();
                    setAmbientLockActive(true);
                }
            }
            invalidate();
            return true;
        }
        if (modal == ModalType.PARTICLE_SETTINGS) {
            if (lx < 480 || lx > 1440 || ly < 140 || ly > 940) {
                closeModalSmooth();
            } else if (ly >= 264 && ly <= 630) {
                int idx = clampInt((int) ((ly - 264f) / 94f), 0, 3);
                particleSettingsIdx = idx;
                if (idx == 0) client.setBottomParticlesEnabled(!client.isBottomParticlesEnabled());
                else if (idx == 1) client.setParticleDensityLevel((client.getParticleDensityLevel() + 1) % 3);
                else if (idx == 2) client.setParticleMistLevel((client.getParticleMistLevel() + 1) % 4);
                else client.setParticleSpeedLevel((client.getParticleSpeedLevel() + 1) % 3);
            }
            invalidate();
            return true;
        }
        if (modal == ModalType.API_MANAGER) {
            if (lx < 480 || lx > 1440 || ly < 160 || ly > 920) {
                closeModalSmooth();
            } else if (ly >= 290 && ly <= 754) {
                int slot = clampInt((int) ((ly - 290f) / 116f), 0, 3);
                apiManagerIdx = slot;
                host.onEditCustomSourceSlot(slot);
            }
            invalidate();
            return true;
        }
        if (modal == ModalType.UPDATE_DIALOG) {
            if (ly >= 730 && ly <= 812 && lx >= 546 && lx <= 948) {
                updateDialogBtnIdx = 0;
                if (updateDownloading) host.onCancelUpdateDownload();
                else host.onStartUpdateDownload();
            } else if (ly >= 730 && ly <= 812 && lx >= 970 && lx <= 1372) {
                updateDialogBtnIdx = 1;
                closeModalSmooth();
            } else if (lx < 500 || lx > 1420 || ly < 200 || ly > 860) {
                closeModalSmooth();
            }
            invalidate();
            return true;
        }
        if (modal != ModalType.NONE) {
            closeModalSmooth();
            invalidate();
            return true;
        }
        if (nowPlayingFullscreen) {
            if (ly >= 76 && ly <= 130 && lx >= 812 && lx <= 1184) {
                int idx = (int) ((lx - 812f) / 124f);
                if (idx >= 0 && idx < 3) {
                    npRightPanel = idx;
                    resetRightPanelFocus();
                }
            } else if (ly >= 780 && ly <= 880 && lx < 700) {
                if (lx < 200) host.onTogglePlayMode();
                else if (lx < 305) host.onPrevTrack();
                else if (lx < 425) host.onTogglePlayPause();
                else if (lx < 540) host.onNextTrack();
                else host.onToggleLikeCurrent();
            } else if (ly >= 910 && ly <= 984 && lx >= 112 && lx <= 298) {
                npRightPanel = (npRightPanel + 1) % 3;
                resetRightPanelFocus();
            } else if (ly >= 910 && ly <= 984 && lx >= 313 && lx <= 499) {
                host.onRequestSourcePicker();
            } else if (ly >= 910 && ly <= 984 && lx >= 514 && lx <= 700) {
                setAmbientLockActive(true);
            }
            invalidate();
            return true;
        }
        if (lx <= 304f) {
            if (ly >= 120f && ly <= 204f) {
                host.onRequestLoginChannel(activeLoginChannel);
            } else {
                for (int i = NAV_HOME; i < SIDEBAR_COUNT; i++) {
                    float top = sidebarItemTop(i);
                    float h = sidebarItemHeight(i);
                    if (ly >= top && ly <= top + h) {
                        sidebarFocus = i;
                        switchToTab(i);
                        break;
                    }
                }
            }
            invalidate();
            return true;
        }
        float adjX = lx - browseContentShiftX();
        if (ly >= 956 && ly <= 1052 && adjX >= 336) {
            if (adjX <= 840) setFullscreenNowPlaying(true);
            else if (adjX >= 1315 && adjX < 1380) host.onPrevTrack();
            else if (adjX >= 1380 && adjX < 1450) host.onTogglePlayPause();
            else if (adjX >= 1450 && adjX < 1520) host.onNextTrack();
            else if (adjX >= 1520 && adjX < 1590) host.onToggleLikeCurrent();
            else if (adjX >= 1590 && adjX < 1682) host.onRequestSourcePicker();
            else if (adjX >= 1682) openQueueDrawer();
            invalidate();
            return true;
        }
        return true;
    }

    // ---- Drawing & Math Helpers ----

    /**
     * Exact Cover Flow playlist order:
     *  1. QQ音乐 · 私人雷达
     *  2. 网易云 · 私人雷达
     *  3. 汽水音乐 · 私人雷达
     *  4. QQ音乐 · 我喜欢
     *  5. 网易云 · 我喜欢的音乐
     *  6. 汽水音乐 · 我喜欢的音乐
     *  7+. Remaining playlists interleaved strictly in QQ音乐 -> 网易云 -> 汽水音乐 order!
     */
    private List<Models.Playlist> getCoverFlowItems() {
        List<Models.Playlist> combined = new ArrayList<>();
        java.util.HashSet<String> usedKeys = new java.util.HashSet<>();

        // Slots 1..3: Three-Platform Personal Radars (QQ -> 网易云 -> 汽水)
        combined.add(new Models.Playlist(
            "qq_radar", Models.Platform.QQ,
            "QQ音乐 · 私人雷达", "QQ 官方实时推荐 · 每次进入自动刷新",
            "", 30, 0, "radar", null
        ));
        usedKeys.add("qq:qq_radar");

        combined.add(new Models.Playlist(
            "3136952023", Models.Platform.NETEASE,
            "网易云 · 私人雷达", "网易云官方雷达 · 实时同步刷新",
            "https://p1.music.126.net/J5Gf2W1XSuwOS0gegA9ryA==/109951168645398914.jpg?param=360y360",
            35, 0, "radar", null
        ));
        usedKeys.add("netease:3136952023");

        Models.QishuiFeedMode curQsMode = client.getQishuiFeedMode();
        combined.add(new Models.Playlist(
            "qishui_radar", Models.Platform.QISHUI,
            "汽水音乐 · 私人雷达", "当前：" + curQsMode.label + " · 官方实时推荐流",
            "", 24, 0, "radar", null
        ));
        usedKeys.add("qishui:qishui_radar");

        // Slots 4..6: Three-Platform Liked Playlists (QQ -> 网易云 -> 汽水)
        Models.Playlist qqLiked = findFavoriteInList(qqUserPlaylists);
        if (qqLiked != null) {
            combined.add(qqLiked);
            usedKeys.add(qqLiked.platform.id + ":" + qqLiked.id);
        } else {
            combined.add(new Models.Playlist(
                "login_qq_liked", Models.Platform.QQ,
                "QQ音乐 · 我喜欢", qqLoggedIn ? "正在同步 QQ 红心歌单..." : "按确认键扫码登录 QQ 音乐同步",
                "", 0, 0, "login_prompt", null
            ));
        }

        Models.Playlist ncmLiked = findFavoriteInList(userPlaylists);
        if (ncmLiked != null) {
            combined.add(ncmLiked);
            usedKeys.add(ncmLiked.platform.id + ":" + ncmLiked.id);
        } else {
            combined.add(new Models.Playlist(
                "login_netease_liked", Models.Platform.NETEASE,
                "网易云 · 我喜欢的音乐", neteaseLoggedIn ? "正在同步网易云红心歌单..." : "按确认键扫码登录网易云同步",
                "", 0, 0, "login_prompt", null
            ));
        }

        Models.Playlist qsLiked = findFavoriteInList(qishuiUserPlaylists);
        if (qsLiked != null) {
            combined.add(qsLiked);
            usedKeys.add(qsLiked.platform.id + ":" + qsLiked.id);
        } else {
            combined.add(new Models.Playlist(
                "login_qishui_liked", Models.Platform.QISHUI,
                "汽水音乐 · 我喜欢的音乐", qishuiLoggedIn ? "正在同步汽水红心歌单..." : "按确认键扫码登录汽水音乐同步",
                "", 0, 0, "login_prompt", null
            ));
        }

        // Slots 7+: Remaining playlists strictly interleaved in QQ -> 网易云 -> 汽水 order!
        List<Models.Playlist> qqPool = collectUniquePlaylists(usedKeys, qqUserPlaylists, qqHomePlaylists);
        List<Models.Playlist> ncmPool = collectUniquePlaylists(usedKeys, userPlaylists, homePlaylists);
        List<Models.Playlist> qsPool = collectUniquePlaylists(usedKeys, qishuiUserPlaylists, qishuiHomePlaylists);

        int max = Math.max(qqPool.size(), Math.max(ncmPool.size(), qsPool.size()));
        for (int i = 0; i < max && combined.size() < 42; i++) {
            if (i < qqPool.size()) combined.add(qqPool.get(i));
            if (i < ncmPool.size() && combined.size() < 42) combined.add(ncmPool.get(i));
            if (i < qsPool.size() && combined.size() < 42) combined.add(qsPool.get(i));
        }
        return combined;
    }

    private static Models.Playlist findFavoriteInList(List<Models.Playlist> list) {
        if (list == null || list.isEmpty()) return null;
        for (Models.Playlist pl : list) {
            if ((pl.name != null && pl.name.contains("喜欢"))
                || (pl.subtitle != null && pl.subtitle.contains("红心"))) {
                return pl;
            }
        }
        return list.get(0);
    }

    private static List<Models.Playlist> collectUniquePlaylists(
        java.util.HashSet<String> usedKeys, List<Models.Playlist> primary, List<Models.Playlist> secondary
    ) {
        List<Models.Playlist> out = new ArrayList<>();
        if (primary != null) {
            for (Models.Playlist pl : primary) {
                if (usedKeys.add(pl.platform.id + ":" + pl.id)) out.add(pl);
            }
        }
        if (secondary != null) {
            for (Models.Playlist pl : secondary) {
                if (usedKeys.add(pl.platform.id + ":" + pl.id)) out.add(pl);
            }
        }
        return out;
    }

    private void moveFocusToSidebar() {
        focusZone = FocusZone.SIDEBAR;
        sidebarFocus = activeTab;
        if (sidebarFocusPill.alpha.value < 0.08f) {
            sidebarFocusPill.pos.snap(sidebarItemTop(sidebarFocus));
            sidebarFocusPill.size.snap(sidebarItemHeight(sidebarFocus));
        }
    }

    private boolean isCurrentTrack(Models.Track t) {
        Models.Track cur = activeDisplayTrack();
        return cur != null && t != null && cur.id.equals(t.id);
    }

    private static boolean isConfirm(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER
            || keyCode == KeyEvent.KEYCODE_ENTER
            || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER;
    }

    private void triggerPress(String key) {
        if (key == null || key.isEmpty()) return;
        pressedItemKey = key;
        pressStartMs = SystemClock.uptimeMillis();
    }

    private float itemPressScale(String key, long now) {
        if (key == null || !key.equals(pressedItemKey)) return 1f;
        return MotionKit.pressScale(now, pressStartMs);
    }

    private String currentFocusedKey() {
        if (modal == ModalType.LOGIN_QR) return "lg_tab:" + activeLoginChannel.ordinal();
        if (modal == ModalType.SOURCE_PICKER) return "src:" + sourcePickerIdx;
        if (modal == ModalType.QUEUE_DRAWER) return "qd:" + queueDrawerIdx;
        if (nowPlayingFullscreen) {
            if (focusZone == FocusZone.NOW_PLAYING_CONTROLS) return "npc:" + npControlFocus;
            if (npRightPanel == 2) return "npq:" + npRightFocusIdx;
            if (npRightPanel == 1) return "cm:" + npRightFocusIdx;
            return "np_tab";
        }
        if (focusZone == FocusZone.SIDEBAR) return "sb:" + sidebarFocus;
        if (focusZone == FocusZone.MINI_BAR) return "mb:" + miniBarFocus;
        if (detailPlaylist != null) {
            return detailFocusArea == 0 ? ("dt_btn:" + detailBtnIdx) : ("dt:" + detailTrackIdx);
        }
        switch (activeTab) {
            case NAV_HOME:
                if (homeSection == 0) return "hero:" + homeHeroIdx;
                if (homeSection == 1) return homeRefreshFocused ? "hpl_ref" : ("hpl_tab:" + homePlaylistTab);
                if (homeSection == 2) return "hpl:" + homePlaylistTab + ":" + homePlaylistIdx;
                return "hsong:" + homeSongIdx;
            case NAV_EXPLORE:
                return exploreFocusArea == 0 ? ("ex_cat:" + exploreCatIdx) : ("ex:" + exploreCatIdx + ":" + exploreGridIdx);
            case NAV_SEARCH:
                if (searchKeyboardOpen) return searchKbFocusPanel == 0 ? ("kb:" + kbRow + ":" + kbCol) : ("sg:" + suggestIdx);
                if (searchFocusArea == 0) return "sbar";
                if (searchFocusArea == 1) return "sflt:" + searchFilterIdx;
                return "sr:" + searchResultIdx;
            case NAV_LIKED:
                return likedFocusArea == 0 ? ("lk_tab:" + likedSubTab) : ("lk:" + likedSubTab + ":" + likedListIdx);
            case NAV_STATS:
                return statsFocusArea == 0 ? ("st_day:" + statsDayIdx) : "st_btn";
            case NAV_MY_LIBRARY:
                if (myLibFocusArea == 0) return "ml_tab:" + myLibSubTab;
                return myLibSubTab <= 2 ? ("ml:" + myLibSubTab + ":" + myLibItemIdx) : ("ml_loc:" + myLibItemIdx);
            case NAV_SETTINGS:
                return "set:" + settingsIdx;
            default:
                return "";
        }
    }

    private void drawFocusRing(Canvas canvas, RectF rect, float radius) {
        drawFocusRingAlpha(canvas, rect, radius, 1f);
    }

    private void drawFocusRingAlpha(Canvas canvas, RectF rect, float radius, float alpha) {
        float a = MotionKit.clamp01(alpha);
        if (a <= 0.01f) return;
        pStroke.setColor(MotionKit.scaleAlpha(Color.WHITE, a));
        pStroke.setStrokeWidth(3.2f);
        canvas.drawRoundRect(rect, radius, radius, pStroke);
    }

    private void drawPlayIcon(Canvas canvas, float cx, float cy, float size, int color) {
        pFill.setShader(null);
        pFill.setColor(color);
        Path p = new Path();
        p.moveTo(cx - size * 0.65f, cy - size * 0.85f);
        p.lineTo(cx + size * 0.85f, cy);
        p.lineTo(cx - size * 0.65f, cy + size * 0.85f);
        p.close();
        canvas.drawPath(p, pFill);
    }

    private void drawPauseIcon(Canvas canvas, float cx, float cy, float size, int color) {
        pFill.setShader(null);
        pFill.setColor(color);
        float barW = size * 0.36f;
        float gap = size * 0.26f;
        float halfH = size * 0.82f;
        canvas.drawRoundRect(cx - gap - barW, cy - halfH, cx - gap, cy + halfH, 3f, 3f, pFill);
        canvas.drawRoundRect(cx + gap, cy - halfH, cx + gap + barW, cy + halfH, 3f, 3f, pFill);
    }

    private void drawSkipIcon(Canvas canvas, float cx, float cy, float size, boolean prev, int color) {
        pFill.setShader(null);
        pFill.setColor(color);
        float dir = prev ? -1f : 1f;
        Path tri = new Path();
        tri.moveTo(cx - dir * size * 0.55f, cy - size * 0.72f);
        tri.lineTo(cx + dir * size * 0.45f, cy);
        tri.lineTo(cx - dir * size * 0.55f, cy + size * 0.72f);
        tri.close();
        canvas.drawPath(tri, pFill);
        float barX = cx + dir * size * 0.56f;
        canvas.drawRoundRect(barX - 2.2f, cy - size * 0.70f, barX + 2.2f, cy + size * 0.70f, 2f, 2f, pFill);
    }

    private void drawHeartIcon(Canvas canvas, float cx, float cy, float size, boolean filled, int color) {
        Path p = new Path();
        float s = size * 0.92f;
        p.moveTo(cx, cy + s * 0.85f);
        p.cubicTo(cx - s * 1.25f, cy + s * 0.10f, cx - s * 1.15f, cy - s * 0.95f, cx, cy - s * 0.25f);
        p.cubicTo(cx + s * 1.15f, cy - s * 0.95f, cx + s * 1.25f, cy + s * 0.10f, cx, cy + s * 0.85f);
        p.close();
        if (filled) {
            pFill.setShader(null);
            pFill.setColor(color);
            canvas.drawPath(p, pFill);
        } else {
            pStroke.setColor(color);
            pStroke.setStrokeWidth(2.6f);
            canvas.drawPath(p, pStroke);
        }
    }

    private void drawRoundedBitmap(Canvas canvas, Bitmap bmp, RectF dst, float radius) {
        int bw = bmp.getWidth();
        int bh = bmp.getHeight();
        float dstRatio = dst.width() / Math.max(1f, dst.height());
        float bmpRatio = (float) bw / Math.max(1, bh);
        if (bmpRatio > dstRatio) {
            int cropW = Math.round(bh * dstRatio);
            int left = (bw - cropW) / 2;
            tmpSrcRect.set(left, 0, left + cropW, bh);
        } else {
            int cropH = Math.round(bw / dstRatio);
            int top = (bh - cropH) / 2;
            tmpSrcRect.set(0, top, bw, top + cropH);
        }
        if (radius > 0.5f) {
            canvas.save();
            clipPath.reset();
            clipPath.addRoundRect(dst, radius, radius, Path.Direction.CW);
            canvas.clipPath(clipPath);
            canvas.drawBitmap(bmp, tmpSrcRect, dst, pBitmap);
            canvas.restore();
        } else {
            canvas.drawBitmap(bmp, tmpSrcRect, dst, pBitmap);
        }
    }

    private void setText(float size, int style, int color, Paint.Align align) {
        tp.setTextSize(size);
        tp.setTypeface(style == Typeface.BOLD ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        tp.setColor(color);
        tp.setTextAlign(align);
        tp.clearShadowLayer();
    }

    private String ellipsize(String text, float maxWidth) {
        if (text == null || text.isEmpty()) return "";
        return TextUtils.ellipsize(text, tp, maxWidth, TextUtils.TruncateAt.END).toString();
    }

    private void drawWrappedLines(Canvas canvas, String text, float x, float y, float maxW, float lineStep, int maxLines) {
        if (text == null || text.isEmpty()) return;
        int start = 0;
        int len = text.length();
        for (int line = 0; line < maxLines && start < len; line++) {
            int count = tp.breakText(text, start, len, true, maxW, null);
            if (count <= 0) break;
            boolean isLast = (line == maxLines - 1) && (start + count < len);
            String slice = text.substring(start, start + count);
            if (isLast && slice.length() > 1) slice = slice.substring(0, slice.length() - 1) + "…";
            canvas.drawText(slice, x, y + line * lineStep, tp);
            start += count;
        }
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(clampInt(alpha, 0, 255), Color.red(color), Color.green(color), Color.blue(color));
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static int clampInt(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
