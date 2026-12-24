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
import java.util.Collections;
import java.util.List;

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
        void onOpenDailyRecommend();
        void onStartPersonalFm();
        void onOpenHotSoaring();
        void onRequestSystemKeyboardSearch(String currentInput);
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
        void onPickLocalAudio();
        void onCycleSourceMode();
        void onCycleQuality();
        void onToggleAmll();
        void onRequestCustomSourceInput();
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
    static final int NAV_MY_LIBRARY = 6;  // 歌单与本地调回原先「我的」分组位置
    static final int NAV_SETTINGS = 7;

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
        {"9", "空格", "退格", "清空", "系统键盘", "搜索", "关闭"}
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
        QUEUE_DRAWER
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
    private final float[] tmpMotion3 = new float[3];

    // ---- v1.6 Fluid Motion Engine State ----
    private static final long SPLASH_HOLD_MS = 220L;
    private static final long SPLASH_RIPPLE_MS = 680L;
    private static final long SPLASH_TOTAL_MS = 920L;
    private long splashStartMs = -1L;
    private boolean splashDone = false;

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
    private final MotionKit.Spring1D npOpenSpring = new MotionKit.Spring1D(250f, 27f, 0.004f);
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

    // Home (section 0=Hero 5 cards, 1=Platform tabs, 2=Playlist cards, 3=Recommended songs)
    private int homeSection = 0;
    private int homeHeroIdx = 0;
    private int homePlaylistTab = 0; // 0=全部推荐, 1=网易云, 2=QQ音乐, 3=汽水音乐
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

    // Full-Screen Now Playing (npRightPanel: 0=歌词, 1=氛围, 2=热评, 3=队列)
    private boolean nowPlayingFullscreen = false;
    private int npControlFocus = 2;
    private int npRightPanel = 0;
    private int npRightFocusIdx = 0;
    private float lyricScrollY = 0f;
    private int atmosphereStyle = 0; // 0=黑胶画廊, 1=大画幅氛围封面
    private float vinylAngle = 0f;
    private float tonearmDeg = 6f;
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
    private List<Models.Playlist> explorePlaylists = new ArrayList<>();
    private List<Models.Track> searchResults = new ArrayList<>();
    private List<Models.Playlist> userPlaylists = new ArrayList<>();
    private List<Models.Playlist> qqUserPlaylists = new ArrayList<>();
    private List<Models.Playlist> qishuiUserPlaylists = new ArrayList<>();
    private List<Models.Track> currentQueue = new ArrayList<>();
    private int currentQueueIdx = -1;
    private Models.Track pendingDisplayTrack = null;
    private Models.LyricBundle currentLyrics = new Models.LyricBundle(Collections.emptyList(), "");
    private Models.SongVisuals currentVisuals = null;
    private List<Models.CommentItem> currentComments = new ArrayList<>();
    private Models.PlayMode playMode = Models.PlayMode.SEQUENCE;

    private boolean neteaseLoggedIn = false;
    private String neteaseNickname = "";
    private boolean qqLoggedIn = false;
    private String qqNickname = "";
    private boolean qishuiLoggedIn = false;
    private String qishuiNickname = "";
    private String statusBanner = "欢迎使用 Coda TV";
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
        coverFlowSpring.snap(0f);
        npOpenSpring.snap(0f);
        modalOpenSpring.snap(0f);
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
        homePlaylists = new ArrayList<>(data.recommendedPlaylists);
        qqHomePlaylists = new ArrayList<>(data.qqRecommendedPlaylists);
        qishuiHomePlaylists = new ArrayList<>(data.qishuiRecommendedPlaylists);
        toplists = new ArrayList<>(data.toplists);
        homeNewSongs = new ArrayList<>(data.newSongs);
        if (exploreCatIdx == 0) explorePlaylists = new ArrayList<>(toplists);
        if (wasEmpty) {
            long now = SystemClock.uptimeMillis();
            homePlScrollMotion.triggerCascade(now, homePlaylistScroll);
            if (splashDone) pageEnterMs = now;
        }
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
        detailPlaylist = playlist;
        detailTracks = new ArrayList<>(playlist.preloadedTracks);
        detailLoading = detailTracks.isEmpty();
        detailFocusArea = detailTracks.isEmpty() ? 0 : 1;
        detailBtnIdx = 0;
        detailTrackIdx = 0;
        detailScroll = 0;
        detailEnterMs = now;
        detailTableMotion.triggerCascade(now, 0);
        nowPlayingFullscreen = false;
        npOpenSpring.setTarget(0f);
        focusZone = FocusZone.CONTENT;
        invalidate();
    }

    void setDetailTracks(Models.Playlist playlist, List<Models.Track> tracks) {
        if (detailPlaylist == null || !detailPlaylist.id.equals(playlist.id)) return;
        detailTracks = tracks == null ? new ArrayList<>() : new ArrayList<>(tracks);
        detailLoading = false;
        if (!detailTracks.isEmpty()) {
            detailFocusArea = 1;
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
        currentLyrics = new Models.LyricBundle(Collections.emptyList(), "正在匹配逐字歌词...");
        currentVisuals = null;
        currentComments = new ArrayList<>();
        lyricScrollY = 0f;
        commentsScroll = 0;
        updatePaletteFromTrack(track);
        invalidate();
    }

    private Models.Track activeDisplayTrack() {
        Models.Track t = audio.currentTrack();
        return t != null ? t : pendingDisplayTrack;
    }

    void setCurrentVisuals(Models.SongVisuals visuals) {
        currentVisuals = visuals;
        invalidate();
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
        if (cur != null && (url.equals(cur.coverUrl) || (currentVisuals != null && url.equals(currentVisuals.hdCoverUrl)))) {
            targetPalette = ArtworkPalette.extract(bmp, url);
        }
        invalidate();
    }

    void setLyrics(Models.LyricBundle bundle) {
        currentLyrics = bundle == null ? new Models.LyricBundle(Collections.emptyList(), "") : bundle;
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
        boolean qsLogged, String qsNick
    ) {
        this.neteaseLoggedIn = ncmLogged;
        this.neteaseNickname = ncmNick == null ? "" : ncmNick;
        this.qqLoggedIn = qqLogged;
        this.qqNickname = qqNick == null ? "" : qqNick;
        this.qishuiLoggedIn = qsLogged;
        this.qishuiNickname = qsNick == null ? "" : qsNick;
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
        loginQrBitmap = null;
        loginPollCount = 0;
        loginScannedWaitingConfirm = false;
        if (isCurrentChannelLoggedIn()) {
            loginQrStatus = "当前已登录：" + currentChannelNickname() + "（按确认键退出该平台账号）";
        } else if (activeLoginChannel == Models.LoginChannel.QISHUI) {
            loginQrStatus = "正在初始化汽水安全签名 (bdms) 并生成二维码...";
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
        return qqLoggedIn;
    }

    private String currentChannelNickname() {
        if (activeLoginChannel == Models.LoginChannel.NETEASE) return neteaseNickname;
        if (activeLoginChannel == Models.LoginChannel.QISHUI) return qishuiNickname;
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

    void setFullscreenNowPlaying(boolean full) {
        if (full && activeDisplayTrack() == null) {
            showToast("请先选择一首歌曲开始播放");
            return;
        }
        nowPlayingFullscreen = full;
        npOpenSpring.setTarget(full ? 1f : 0f);
        if (full) {
            focusZone = FocusZone.NOW_PLAYING_CONTROLS;
            npControlFocus = 2;
            npRightSwitchMs = SystemClock.uptimeMillis();
        } else {
            focusZone = FocusZone.CONTENT;
        }
        invalidate();
    }

    boolean isFullscreenNowPlaying() {
        return nowPlayingFullscreen;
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
        fluidPhase += dt * (playing ? 0.52f : 0.14f);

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
            || playing || nowPlayingFullscreen
            || modal == ModalType.LOGIN_QR || renderedModal != ModalType.NONE
            || now < toastUntilMs || audio.isBuffering()) {
            postInvalidateOnAnimation();
        }
    }

    private boolean stepAllMotion(long now, float dt) {
        boolean active = false;

        // Sidebar elastic pills
        float activeY = sidebarItemTop(activeTab);
        float activeH = sidebarItemHeight(activeTab);
        sidebarActivePill.setTarget(activeY, activeH, (focusZone != FocusZone.SIDEBAR && detailPlaylist == null) ? 1f : 0.35f);
        if (sidebarActivePill.step(dt)) active = true;

        float focusY = sidebarItemTop(sidebarFocus);
        float focusH = sidebarItemHeight(sidebarFocus);
        sidebarFocusPill.setTarget(focusY, focusH, focusZone == FocusZone.SIDEBAR ? 1f : 0f);
        if (sidebarFocusPill.step(dt)) active = true;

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

        // Now Playing & Modal open/close transitions
        npOpenSpring.setTarget(nowPlayingFullscreen ? 1f : 0f);
        if (npOpenSpring.step(dt)) active = true;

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

        // Active cascade/press timers
        if (now - pressStartMs < 240L) active = true;
        if (now - pageEnterMs < 950L) active = true;
        if (now - detailEnterMs < 950L) active = true;
        if (now - npRightSwitchMs < 460L) active = true;
        if (now - modalEnterMs < 650L) active = true;

        return active;
    }

    private void drawMainScene(Canvas canvas, float dt, boolean playing, long now) {
        float npT = MotionKit.clamp01(npOpenSpring.value);
        if (npT <= 0.008f) {
            drawBrowseShell(canvas, playing);
        } else if (npT >= 0.992f) {
            drawNowPlayingFullscreen(canvas, dt, playing);
        } else {
            // Smooth cross-transition between Browse Shell and Full-Screen Now Playing
            canvas.save();
            float bgScale = 1f - 0.032f * npT;
            canvas.translate(W * 0.5f, H * 0.5f);
            canvas.scale(bgScale, bgScale);
            canvas.translate(-W * 0.5f, -H * 0.5f);
            drawBrowseShell(canvas, playing);
            canvas.restore();

            int layer = canvas.saveLayerAlpha(0, 0, W, H, Math.round(255f * MotionKit.easeOutCubic(npT)));
            float fgScale = 0.96f + 0.04f * MotionKit.easeOutCubic(npT);
            float fgDy = 26f * (1f - MotionKit.easeOutCubic(npT));
            canvas.translate(W * 0.5f, H * 0.5f + fgDy);
            canvas.scale(fgScale, fgScale);
            canvas.translate(-W * 0.5f, -H * 0.5f);
            drawNowPlayingFullscreen(canvas, dt, playing);
            canvas.restoreToCount(layer);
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
            }
        }

        if (now < toastUntilMs && !toastText.isEmpty()) {
            drawToast(canvas, now);
        }
    }

    /**
     * Ultra-lightweight, zero-clipPath water-ripple opening reveal:
     * Renders the live UI at full native GPU speed with NO full-screen clipPath or scale,
     * then overlays ONE single hardware-accelerated RadialGradient veil with a restrained,
     * delicate translucent water-ripple rim -> locked 60fps even on Android 9 projectors.
     */
    private void drawWaterRippleSplash(Canvas canvas, long now, float dt, boolean playing) {
        long elapsed = now - splashStartMs;
        if (elapsed >= SPLASH_TOTAL_MS) {
            splashDone = true;
            drawMainScene(canvas, dt, playing, now);
            return;
        }

        if (elapsed <= SPLASH_HOLD_MS) {
            pFill.setShader(null);
            pFill.setColor(Color.rgb(8, 10, 17));
            canvas.drawRect(0, 0, W, H, pFill);

            float introT = MotionKit.easeOutCubic(MotionKit.clamp01(elapsed / 160f));
            float emblemScale = 0.92f + 0.08f * introT;
            canvas.save();
            canvas.translate(960f, 520f);
            canvas.scale(emblemScale, emblemScale);
            if (codaIconBitmap != null) {
                tmpRect.set(-58f, -84f, 58f, 32f);
                pBitmap.setAlpha(Math.round(255f * introT));
                drawRoundedBitmap(canvas, codaIconBitmap, tmpRect, 26f);
                pBitmap.setAlpha(255);
            }
            setText(32f, Typeface.BOLD, Color.argb(Math.round(255f * introT), 255, 255, 255), Paint.Align.CENTER);
            canvas.drawText("Coda TV", 0f, 82f, tp);
            canvas.restore();
            return;
        }

        // 1. Draw Live Main UI directly with ZERO clipPath & ZERO full-screen transform!
        drawMainScene(canvas, dt, playing, now);

        float u = MotionKit.clamp01((elapsed - SPLASH_HOLD_MS) / (float) SPLASH_RIPPLE_MS);
        float eased = MotionKit.easeOutCubic(u);
        float radius = 1200f * eased;
        float outerR = Math.max(48f, radius + 46f);
        float waveFade = 1f - MotionKit.easeInOutCubic(MotionKit.clamp01((u - 0.52f) / 0.48f));
        float veilFade = 1f - MotionKit.easeInOutCubic(MotionKit.clamp01((u - 0.72f) / 0.28f));

        // 2. Single-pass hardware-accelerated RadialGradient inverse iris + delicate water-ripple sheen
        if (veilFade > 0.01f || waveFade > 0.01f) {
            float s0 = Math.max(0f, (radius - 26f) / outerR);
            float s1 = Math.max(s0 + 0.004f, Math.min(0.96f, (radius - 13f) / outerR));
            float s2 = Math.max(s1 + 0.004f, Math.min(0.975f, (radius - 3f) / outerR));
            float s3 = Math.max(s2 + 0.004f, Math.min(0.99f, (radius + 6f) / outerR));
            float s4 = Math.max(s3 + 0.004f, Math.min(1f, (radius + 36f) / outerR));

            pFill.setAlpha(255);
            pFill.setShader(new RadialGradient(
                960f, 540f, outerR,
                new int[]{
                    Color.TRANSPARENT,
                    Color.argb(Math.round(24f * waveFade), 165, 214, 255),
                    Color.argb(Math.round(52f * waveFade), 212, 236, 255),
                    Color.argb(Math.round(170f * veilFade), 8, 11, 20),
                    Color.argb(Math.round(255f * veilFade), 8, 10, 17)
                },
                new float[]{s0, s1, s2, s3, s4},
                Shader.TileMode.CLAMP
            ));
            canvas.drawRect(0, 0, W, H, pFill);
            pFill.setShader(null);

            if (radius > 14f && waveFade > 0.02f) {
                pStroke.setColor(Color.argb(Math.round(68f * waveFade), 205, 232, 255));
                pStroke.setStrokeWidth(1.8f);
                canvas.drawCircle(960f, 540f, radius - 3f, pStroke);
            }
        }

        // Brief logo fade-out at center in the first 120ms of ripple opening
        if (u < 0.20f && codaIconBitmap != null) {
            float logoA = 1f - MotionKit.easeOutCubic(u / 0.20f);
            float sc = 1f - 0.10f * u;
            canvas.save();
            canvas.translate(960f, 520f);
            canvas.scale(sc, sc);
            tmpRect.set(-58f, -84f, 58f, 32f);
            pBitmap.setAlpha(Math.round(255f * logoA));
            drawRoundedBitmap(canvas, codaIconBitmap, tmpRect, 26f);
            pBitmap.setAlpha(255);
            canvas.restore();
        }
    }

    // ---- Ambient Fluid Background ----

    private void drawFluidBackground(Canvas canvas, boolean fullIntensity) {
        pFill.setShader(null);
        pFill.setAlpha(255);
        if (!fullIntensity) {
            // Fast lightweight Browse Shell backdrop (1 gradient + 1 subtle orb -> 60fps on Android 9 TV!)
            pFill.setShader(new LinearGradient(
                0, 0, W, H,
                Color.rgb(10, 13, 21),
                Color.rgb(13, 18, 30),
                Shader.TileMode.CLAMP
            ));
            canvas.drawRect(0, 0, W, H, pFill);
            pFill.setShader(null);
            drawGlowOrb(canvas, 1420f, 240f, 620f, withAlpha(curPrimary, 46));
            return;
        }

        pFill.setColor(curDeep);
        canvas.drawRect(0, 0, W, H, pFill);

        float breath = audio.isPlaying() ? (1f + 0.06f * (float) Math.sin(fluidPhase * 3.1f)) : 1f;
        int alpha1 = 205;
        int alpha2 = 175;
        int alpha3 = 140;

        float x1 = W * (0.30f + 0.16f * (float) Math.sin(fluidPhase * 0.65f));
        float y1 = H * (0.32f + 0.14f * (float) Math.cos(fluidPhase * 0.48f));
        drawGlowOrb(canvas, x1, y1, 780f * breath, withAlpha(curPrimary, alpha1));

        float x2 = W * (0.76f + 0.14f * (float) Math.cos(fluidPhase * 0.55f + 1.4f));
        float y2 = H * (0.45f + 0.18f * (float) Math.sin(fluidPhase * 0.62f + 0.8f));
        drawGlowOrb(canvas, x2, y2, 720f * breath, withAlpha(curAccent, alpha2));

        float x3 = W * (0.52f + 0.20f * (float) Math.sin(fluidPhase * 0.42f + 2.6f));
        float y3 = H * (0.82f + 0.12f * (float) Math.cos(fluidPhase * 0.51f));
        drawGlowOrb(canvas, x3, y3, 820f, withAlpha(curSecondary, alpha3));

        pFill.setShader(new LinearGradient(
            0, 0, W, H,
            new int[]{Color.argb(65, 6, 8, 14), Color.argb(105, 5, 7, 12)},
            null, Shader.TileMode.CLAMP
        ));
        canvas.drawRect(0, 0, W, H, pFill);
        pFill.setShader(null);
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

    // ---- Browse Shell ----

    private void drawBrowseShell(Canvas canvas, boolean playing) {
        drawFluidBackground(canvas, false);
        drawSidebar(canvas);

        canvas.save();
        canvas.clipRect(326, 16, 1898, 948);
        if (detailPlaylist != null) {
            drawPlaylistDetail(canvas);
        } else {
            switch (activeTab) {
                case NAV_HOME: drawHomeTab(canvas); break;
                case NAV_EXPLORE: drawExploreTab(canvas); break;
                case NAV_SEARCH: drawSearchTab(canvas); break;
                case NAV_COVERFLOW: drawCoverFlowTab(canvas); break;
                case NAV_LIKED: drawLikedTab(canvas); break;
                case NAV_MY_LIBRARY: drawMyLibraryTab(canvas); break;
                case NAV_SETTINGS: drawSettingsTab(canvas); break;
                default: drawHomeTab(canvas);
            }
        }
        canvas.restore();

        drawFloatingMiniPlayer(canvas, playing);
    }

    private float sidebarItemTop(int idx) {
        switch (idx) {
            case NAV_ACCOUNT: return 122f;
            case NAV_HOME: return 256f;
            case NAV_COVERFLOW: return 324f;
            case NAV_EXPLORE: return 392f;
            case NAV_SEARCH: return 460f;
            case NAV_LIKED: return 574f;
            case NAV_MY_LIBRARY: return 642f;
            case NAV_SETTINGS: return 710f;
            default: return 256f;
        }
    }

    private float sidebarItemHeight(int idx) {
        return idx == NAV_ACCOUNT ? 80f : 56f;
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

    private void drawSidebar(Canvas canvas) {
        tmpRect.set(28, 28, 304, 1052);
        pFill.setShader(null);
        pFill.setColor(Color.argb(205, 19, 24, 36));
        canvas.drawRoundRect(tmpRect, 28, 28, pFill);
        pStroke.setColor(Color.argb(28, 255, 255, 255));
        pStroke.setStrokeWidth(1.5f);
        canvas.drawRoundRect(tmpRect, 28, 28, pStroke);

        if (codaIconBitmap != null) {
            tmpRect.set(52, 50, 102, 100);
            drawRoundedBitmap(canvas, codaIconBitmap, tmpRect, 12);
        }
        setText(32, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
        canvas.drawText("Coda", 116, 86, tp);

        tmpRect.set(206, 59, 256, 89);
        pFill.setColor(Color.rgb(34, 122, 255));
        canvas.drawRoundRect(tmpRect, 8, 8, pFill);
        setText(16, Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
        canvas.drawText("TV", 231, 80, tp);

        // Idle backdrop for Account card (underneath elastic sliding highlight)
        tmpRect.set(44, 122, 288, 202);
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

            // Elastic left vertical accent indicator bar
            float barPad = Math.max(10f, (bottom - top) * 0.22f);
            tmpRect.set(45f + insetX, top + barPad, 50f + insetX, bottom - barPad);
            pFill.setColor(MotionKit.scaleAlpha(Color.rgb(74, 158, 255), actA));
            canvas.drawRoundRect(tmpRect, 3f, 3f, pFill);
        }

        // 2) Focused Sidebar Elastic Selection Block (Slide + Directional Stretch + Squeeze + Rebound!)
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

            // Elevated soft glow shadow underneath elastic pill
            tmpRect.set(44f + squeezeX - 2f, top + 6f, 288f - squeezeX + 2f, bottom + 9f);
            pFill.setColor(MotionKit.scaleAlpha(Color.argb(92, 26, 102, 245), focA));
            canvas.drawRoundRect(tmpRect, radius, radius, pFill);

            tmpRect.set(44f + squeezeX, top, 288f - squeezeX, bottom);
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
        boolean anyLogged = neteaseLoggedIn || qqLoggedIn || qishuiLoggedIn;
        boolean accFocused = focusZone == FocusZone.SIDEBAR && sidebarFocus == NAV_ACCOUNT;
        float accFt = focusTracker.get("sb:0", accFocused);
        float accNudge = 3.5f * accFt;
        pFill.setColor(anyLogged ? Color.rgb(66, 214, 130) : Color.rgb(148, 160, 184));
        canvas.drawCircle(70 + accNudge, 162, 7, pFill);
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
        String accLine1;
        String accLine2;
        if (loggedPlatforms.isEmpty()) {
            accLine1 = "多平台扫码登录";
            accLine2 = "网易云 / QQ / 汽水音乐";
        } else if (loggedPlatforms.size() == 1) {
            accLine1 = ellipsize(loggedPlatforms.get(0) + "：" + loggedNicks.get(0), 188);
            accLine2 = "按确认可再登其他平台";
        } else {
            accLine1 = ellipsize(TextUtils.join(" · ", loggedPlatforms), 188);
            accLine2 = ellipsize(TextUtils.join(" / ", loggedNicks), 188);
        }
        canvas.drawText(accLine1, 88 + accNudge, 156, tp);
        setText(14, Typeface.NORMAL, Color.argb(195, 224, 234, 252), Paint.Align.LEFT);
        canvas.drawText(accLine2, 88 + accNudge, 182, tp);

        setText(15, Typeface.BOLD, Color.argb(135, 186, 200, 224), Paint.Align.LEFT);
        canvas.drawText("音乐", 54, 240, tp);

        drawSidebarItem(canvas, NAV_HOME, 256, "推荐", "●");
        drawSidebarItem(canvas, NAV_COVERFLOW, 324, "Cover Flow", "❐");
        drawSidebarItem(canvas, NAV_EXPLORE, 392, "探索与榜单", "◈");
        drawSidebarItem(canvas, NAV_SEARCH, 460, "聚合搜索", "⌕");

        setText(15, Typeface.BOLD, Color.argb(135, 186, 200, 224), Paint.Align.LEFT);
        canvas.drawText("我的", 54, 558, tp);

        drawSidebarItem(canvas, NAV_LIKED, 574, "喜欢与历史", "♡");
        drawSidebarItem(canvas, NAV_MY_LIBRARY, 642, "歌单与本地", "♪");
        drawSidebarItem(canvas, NAV_SETTINGS, 710, "音源与设置", "⚙");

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
        setText(13, Typeface.NORMAL, Color.argb(145, 178, 194, 218), Paint.Align.LEFT);
        canvas.drawText("v1.6 · 菜单键换源", 60, 998, tp);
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
        float cy = top + 28f;
        if (ps != 1f) {
            canvas.translate(cx, cy);
            canvas.scale(ps, ps);
            canvas.translate(-cx, -cy);
        }
        setText(22, Typeface.BOLD, iconColor, Paint.Align.CENTER);
        canvas.drawText(glyph, 74 + nudgeX, top + 36, tp);
        setText(21, (focused || selected) ? Typeface.BOLD : Typeface.NORMAL, textColor, Paint.Align.LEFT);
        canvas.drawText(title, 102 + nudgeX, top + 36, tp);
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
        String[] heroTitles = {"QQ 我喜欢", "每日推荐", "私人漫游 FM", "热门飙升榜", "原唱聚合搜索"};
        String[] heroSubs = {qqSub, "按你的口味智能推荐", "不设边界的随机好歌", "实时热门全曲直听", "拼音键盘 · 四平台原唱"};
        int[][] heroGrad = {
            {Color.rgb(30, 190, 122), Color.rgb(16, 102, 74)},
            {Color.rgb(218, 56, 78), Color.rgb(122, 28, 62)},
            {Color.rgb(44, 108, 232), Color.rgb(26, 46, 128)},
            {Color.rgb(228, 118, 36), Color.rgb(142, 46, 24)},
            {Color.rgb(18, 156, 152), Color.rgb(18, 72, 112)}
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
        boolean tabAreaFocused = focusZone == FocusZone.CONTENT && homeSection == 1;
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

        setText(15, Typeface.NORMAL, MotionKit.scaleAlpha(Color.argb(145, 195, 210, 232), sec1T), Paint.Align.RIGHT);
        canvas.drawText("← → 切换三平台 / 翻阅 · OK 进入歌单", 1876, 264 + 10f * (1f - sec1T), tp);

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
            canvas.drawText("正在加载推荐单曲...", 344, 730, tp);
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

        if (ft > 0.02f) {
            drawFocusRingAlpha(canvas, tmpRect, 22, ft * alpha);
        }

        int titleColor = MotionKit.lerpColor(Color.argb(232, 232, 240, 252), Color.WHITE, ft);
        setText(18, ft > 0.45f ? Typeface.BOLD : Typeface.NORMAL, MotionKit.scaleAlpha(titleColor, alpha), Paint.Align.LEFT);
        drawWrappedLines(canvas, pl.name, x + 4, y + size + 26, size - 8, 23, 2);
        canvas.restore();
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
        canvas.drawText("Coda TV v1.6 · 大眼橙 C3 专属原生音乐客户端（并发极速缓存 · 三平台私人雷达 · 轻量化动效）", 344, 108 + 12f * (1f - hdrT), tp);

        String customDisplay = client.getCustomSourceUrl().isEmpty() ? "未配置（点击输入或手机扫码配置）" : ellipsize(client.getCustomSourceUrl(), 440);
        String accSummary = "网易云:" + (neteaseLoggedIn ? "✓" : "未登")
            + " · QQ:" + (qqLoggedIn ? "✓" : "未登")
            + " · 汽水:" + (qishuiLoggedIn ? "✓" : "未登");
        String[][] rows = {
            {"音源优选模式", client.getSourceMode().label, "遇到 VIP/灰歌时严格按原唱匹配 B站高音质 / 酷我全曲"},
            {"期望播放音质", client.getPreferredQuality().label, "支持标准 128K / 320K / 无损 FLAC / Hi-Res"},
            {"AMLL 逐字歌词优选", client.isAmllEnabled() ? "已开启" : "已关闭", "自动优选 AMLL TTML / 网易云 YRC / QQ 同步歌词"},
            {"自定义音源 API", customDisplay, "支持 {name} {artist} {id} {source} 模板接口"},
            {"导入本地 / U 盘音乐", "点击选择文件", "支持直接播放 FLAC / MP3 / M4A / WAV 无损音频"},
            {"多平台账号登录", accSummary, "点击打开网易云 / QQ音乐（QQ & 微信） / 汽水音乐登录中心"}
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

                float appear = sectionStagger(pageEnterMs, 35 + i * 38, 280);
                if (appear <= 0.01f) continue;
                String sKey = "set:" + i;
                float ft = focusTracker.get(sKey, focused);
                float ps = itemPressScale(sKey, frameNowMs);
                float y = 148 + i * 128f + 22f * (1f - appear);
                float cx = 812f;
                float cy = y + 57f;

                canvas.save();
                canvas.translate(cx, cy - 3f * ft);
                float sc = (0.97f + 0.03f * appear) * (1f + 0.015f * ft) * ps;
                canvas.scale(sc, sc);
                canvas.translate(-cx, -cy);

                if (ft > 0.02f) {
                    tmpRect.set(344, y + 6f + 6f * ft, 1280, y + 114 + 7f + 6f * ft);
                    pFill.setColor(MotionKit.scaleAlpha(Color.argb(Math.round(85f * ft), 0, 0, 0), appear));
                    canvas.drawRoundRect(tmpRect, 20, 20, pFill);
                }

                tmpRect.set(344, y, 1280, y + 114);
                pFill.setColor(MotionKit.scaleAlpha(
                    MotionKit.lerpColor(Color.argb(135, 22, 28, 42), Color.argb(235, 34, 112, 242), ft), appear));
                canvas.drawRoundRect(tmpRect, 20, 20, pFill);
                if (ft > 0.02f) drawFocusRingAlpha(canvas, tmpRect, 20, ft * appear);

                setText(23, Typeface.BOLD, MotionKit.scaleAlpha(Color.WHITE, appear), Paint.Align.LEFT);
                canvas.drawText(rows[i][0], 376, y + 48, tp);
                int subC = MotionKit.lerpColor(Color.argb(165, 185, 202, 226), Color.argb(232, 238, 248, 255), ft);
                setText(16, Typeface.NORMAL, MotionKit.scaleAlpha(subC, appear), Paint.Align.LEFT);
                canvas.drawText(rows[i][2], 376, y + 84, tp);

                int valC = MotionKit.lerpColor(Color.rgb(112, 184, 255), Color.WHITE, ft);
                setText(18, Typeface.BOLD, MotionKit.scaleAlpha(valC, appear), Paint.Align.RIGHT);
                canvas.drawText(ellipsize(rows[i][1], 440), 1248, y + 54, tp);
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

        canvas.restore();

        if (detailLoading) {
            setText(22, Typeface.NORMAL, Color.argb(175, 210, 224, 246), Paint.Align.LEFT);
            canvas.drawText("正在加载歌单曲目...", 364, 300, tp);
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
                float rowAlpha = tmpMotion3[0] * edgeA;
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
        Bitmap cover = cur == null ? null : host.lookupBitmap(cur.coverUrl);
        if (cover != null) drawRoundedBitmap(canvas, cover, thumb, 16);
        else {
            pFill.setColor(Color.rgb(40, 50, 74));
            canvas.drawRoundRect(thumb, 16, 16, pFill);
            setText(26, Typeface.BOLD, Color.argb(150, 255, 255, 255), Paint.Align.CENTER);
            canvas.drawText("♪", thumb.centerX(), thumb.centerY() + 9, tp);
        }

        setText(20, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
        canvas.drawText(cur == null ? "未在播放" : ellipsize(cur.name, 390), 434, 998, tp);
        setText(15, Typeface.NORMAL, Color.argb(190, 200, 214, 238), Paint.Align.LEFT);
        String sub = cur == null ? "选择任意歌曲开始聆听"
            : ellipsize(cur.artist + (stream != null ? ("  ·  " + stream.badgeText()) : ""), 390);
        canvas.drawText(sub, 434, 1024, tp);

        long pos = audio.position();
        long dur = audio.duration();
        float frac = dur > 0 ? clamp((float) pos / dur, 0f, 1f) : 0f;
        float barX1 = 858;
        float barX2 = 1284;
        float barY = 1003;
        pFill.setColor(Color.argb(58, 255, 255, 255));
        canvas.drawRoundRect(barX1, barY - 3, barX2, barY + 3, 3, 3, pFill);
        pFill.setColor(Color.WHITE);
        canvas.drawRoundRect(barX1, barY - 3, barX1 + (barX2 - barX1) * frac, barY + 3, 3, 3, pFill);
        setText(14, Typeface.NORMAL, Color.argb(175, 200, 214, 238), Paint.Align.LEFT);
        canvas.drawText(Models.formatTime(pos), barX1, barY + 24, tp);
        setText(14, Typeface.NORMAL, Color.argb(175, 200, 214, 238), Paint.Align.RIGHT);
        canvas.drawText(Models.formatTime(dur), barX2, barY + 24, tp);

        float bx = 1318;
        for (int i = 0; i < 6; i++) {
            int idx = i + 1;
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

    private void drawQueueIcon(Canvas canvas, float cx, float cy, int color) {
        pFill.setShader(null);
        pFill.setColor(color);
        canvas.drawRoundRect(cx - 9f, cy - 7.5f, cx + 9f, cy - 5f, 1.5f, 1.5f, pFill);
        canvas.drawRoundRect(cx - 9f, cy - 1.2f, cx + 9f, cy + 1.3f, 1.5f, 1.5f, pFill);
        canvas.drawRoundRect(cx - 9f, cy + 5f, cx + 5f, cy + 7.5f, 1.5f, 1.5f, pFill);
    }

    // ---- Full-Screen Now Playing ----

    private void drawNowPlayingFullscreen(Canvas canvas, float dt, boolean playing) {
        drawFluidBackground(canvas, true);

        Models.Track cur = activeDisplayTrack();
        Models.ResolvedStream stream = audio.currentStream();

        setText(16, Typeface.BOLD, Color.argb(175, 255, 255, 255), Paint.Align.LEFT);
        canvas.drawText("Coda TV  ·  沉浸播放", 112, 54, tp);
        String rightHint = (currentLyrics.sourceLabel.isEmpty() ? "" : currentLyrics.sourceLabel + "  ·  ")
            + "↑ 浏览右侧列表  ·  菜单键 换源  ·  返回键 回到列表";
        setText(15, Typeface.NORMAL, Color.argb(155, 232, 240, 255), Paint.Align.RIGHT);
        canvas.drawText(rightHint, 1812, 54, tp);

        float artSize = playing ? 464f : 444f;
        float artLeft = 112 + (464f - artSize) / 2f;
        float artTop = 104 + (464f - artSize) / 2f;

        tmpRect.set(artLeft + 6, artTop + 18, artLeft + artSize + 6, artTop + artSize + 18);
        pFill.setColor(Color.argb(115, 0, 0, 0));
        canvas.drawRoundRect(tmpRect, 30, 30, pFill);

        tmpRect.set(artLeft, artTop, artLeft + artSize, artTop + artSize);
        Bitmap cover = cur == null ? null : host.lookupBitmap(cur.coverUrl);
        if (cover != null) drawRoundedBitmap(canvas, cover, tmpRect, 28);
        else {
            pFill.setColor(Color.argb(140, 26, 34, 52));
            canvas.drawRoundRect(tmpRect, 28, 28, pFill);
            setText(96, Typeface.BOLD, Color.argb(120, 255, 255, 255), Paint.Align.CENTER);
            canvas.drawText("♪", tmpRect.centerX(), tmpRect.centerY() + 34, tp);
        }

        setText(34, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
        canvas.drawText(cur == null ? "未在播放" : ellipsize(cur.name, 590), 112, 628, tp);
        setText(21, Typeface.NORMAL, Color.argb(200, 230, 238, 252), Paint.Align.LEFT);
        canvas.drawText(cur == null ? "" : ellipsize(cur.subtitle(), 590), 112, 666, tp);

        long pos = audio.position();
        long dur = audio.duration();
        float frac = dur > 0 ? clamp((float) pos / dur, 0f, 1f) : 0f;
        float pLeft = 112f;
        float pRight = 700f;
        float pY = 716f;
        pFill.setColor(Color.argb(66, 255, 255, 255));
        canvas.drawRoundRect(pLeft, pY - 4, pRight, pY + 4, 4, 4, pFill);
        pFill.setColor(Color.WHITE);
        float knobX = pLeft + (pRight - pLeft) * frac;
        canvas.drawRoundRect(pLeft, pY - 4, knobX, pY + 4, 4, 4, pFill);
        canvas.drawCircle(knobX, pY, 8, pFill);

        setText(16, Typeface.NORMAL, Color.argb(185, 235, 242, 255), Paint.Align.LEFT);
        canvas.drawText(Models.formatTime(pos), pLeft, pY + 32, tp);
        setText(16, Typeface.NORMAL, Color.argb(185, 235, 242, 255), Paint.Align.RIGHT);
        canvas.drawText(dur > 0 ? ("-" + Models.formatTime(Math.max(0, dur - pos))) : "0:00", pRight, pY + 32, tp);

        String qBadge = audio.isBuffering() ? "缓冲中..." : (stream != null ? stream.badgeText() : "准备音源...");
        setText(15, Typeface.BOLD, Color.argb(235, 245, 248, 255), Paint.Align.CENTER);
        float qW = tp.measureText(qBadge) + 34;
        RectF qRect = new RectF((pLeft + pRight) / 2f - qW / 2f, pY + 12, (pLeft + pRight) / 2f + qW / 2f, pY + 42);
        pFill.setColor(Color.argb(58, 255, 255, 255));
        canvas.drawRoundRect(qRect, 15, 15, pFill);
        canvas.drawText(qBadge, qRect.centerX(), qRect.centerY() + 5, tp);

        String modeIcon = playMode == Models.PlayMode.SINGLE ? "↻1" : (playMode == Models.PlayMode.SHUFFLE ? "⇄" : "↻");
        float[] tx = {144, 248, 366, 484, 588};
        float ty = 828;
        for (int i = 0; i < 5; i++) {
            boolean focused = focusZone == FocusZone.NOW_PLAYING_CONTROLS && npControlFocus == i;
            String nKey = "npc:" + i;
            float ft = focusTracker.get(nKey, focused);
            float ps = itemPressScale(nKey, frameNowMs);
            float r = (i == 2) ? 44f : 32f;

            canvas.save();
            canvas.translate(tx[i], ty - 3.5f * ft);
            float sc = (1f + 0.08f * ft) * ps;
            canvas.scale(sc, sc);
            canvas.translate(-tx[i], -ty);

            int idleFill = (i == 2) ? Color.argb(58, 255, 255, 255) : Color.TRANSPARENT;
            int fill = MotionKit.lerpColor(idleFill, Color.WHITE, ft);
            if (Color.alpha(fill) > 2) {
                pFill.setColor(fill);
                canvas.drawCircle(tx[i], ty, r + 3f * ft, pFill);
            }
            if (ft > 0.02f) {
                pStroke.setColor(MotionKit.scaleAlpha(Color.rgb(92, 174, 255), ft));
                pStroke.setStrokeWidth(3.8f);
                canvas.drawCircle(tx[i], ty, r + 5f * ft, pStroke);
            }

            int baseGlyph = (i == 4 && host.isTrackLiked(cur)) ? Color.rgb(255, 92, 114) : Color.WHITE;
            int glyphColor = MotionKit.lerpColor(baseGlyph, Color.rgb(16, 22, 36), ft);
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

        String[] panelNames = {"歌词", "氛围", "热评", "队列"};
        boolean pFocus = focusZone == FocusZone.NOW_PLAYING_CONTROLS && npControlFocus == 5;
        float pFt = focusTracker.get("npc:5", pFocus);
        float pPs = itemPressScale("npc:5", frameNowMs);
        canvas.save();
        canvas.translate(251f, 947f - 3f * pFt);
        canvas.scale((1f + 0.03f * pFt) * pPs, (1f + 0.03f * pFt) * pPs);
        canvas.translate(-251f, -947f);
        tmpRect.set(112, 918, 390, 976);
        pFill.setColor(MotionKit.lerpColor(Color.argb(46, 255, 255, 255), Color.WHITE, pFt));
        canvas.drawRoundRect(tmpRect, 29, 29, pFill);
        if (pFt > 0.02f) drawFocusRingAlpha(canvas, tmpRect, 29, pFt);
        setText(19, Typeface.BOLD, MotionKit.lerpColor(Color.WHITE, Color.rgb(16, 22, 36), pFt), Paint.Align.CENTER);
        canvas.drawText("右侧视图：" + panelNames[npRightPanel], tmpRect.centerX(), tmpRect.centerY() + 7, tp);
        canvas.restore();

        boolean sFocus = focusZone == FocusZone.NOW_PLAYING_CONTROLS && npControlFocus == 6;
        float sFt = focusTracker.get("npc:6", sFocus);
        float sPs = itemPressScale("npc:6", frameNowMs);
        canvas.save();
        canvas.translate(556f, 947f - 3f * sFt);
        canvas.scale((1f + 0.03f * sFt) * sPs, (1f + 0.03f * sFt) * sPs);
        canvas.translate(-556f, -947f);
        tmpRect.set(412, 918, 700, 976);
        pFill.setColor(MotionKit.lerpColor(Color.argb(46, 255, 255, 255), Color.WHITE, sFt));
        canvas.drawRoundRect(tmpRect, 29, 29, pFill);
        if (sFt > 0.02f) drawFocusRingAlpha(canvas, tmpRect, 29, sFt);
        setText(19, Typeface.BOLD, MotionKit.lerpColor(Color.WHITE, Color.rgb(16, 22, 36), sFt), Paint.Align.CENTER);
        canvas.drawText("音源优选 / 换源", tmpRect.centerX(), tmpRect.centerY() + 7, tp);
        canvas.restore();

        // Elastic Sliding Right-column 4-tab view pills (歌词 | 氛围 | 热评 | 队列)
        float tabW = 112f;
        float tabX = 812f;
        npRightTabPill.setTarget(812f + npRightPanel * (tabW + 12f), tabW, 1f);
        for (int i = 0; i < panelNames.length; i++) {
            float txPill = tabX + i * (tabW + 12f);
            tmpRect.set(txPill, 88, txPill + tabW, 130);
            pFill.setColor(Color.argb(38, 255, 255, 255));
            canvas.drawRoundRect(tmpRect, 21, 21, pFill);
        }
        drawElasticHorizontalPill(canvas, npRightTabPill, 88, 130, 21, Color.argb(238, 255, 255, 255), false, "np_tab");
        for (int i = 0; i < panelNames.length; i++) {
            float txPill = tabX + i * (tabW + 12f);
            boolean active = (npRightPanel == i);
            setText(17, Typeface.BOLD, active ? Color.rgb(16, 22, 36) : Color.argb(210, 232, 240, 255), Paint.Align.CENTER);
            canvas.drawText(panelNames[i], txPill + tabW * 0.5f, 115f, tp);
        }

        float rpT = sectionStagger(npRightSwitchMs, 0, 260);
        canvas.save();
        canvas.clipRect(780, 144, 1848, 1026);
        if (rpT < 0.99f) {
            canvas.translate(22f * (1f - rpT), 0f);
        }
        if (npRightPanel == 0) drawKaraokeLyricsColumn(canvas, dt, pos);
        else if (npRightPanel == 1) drawAtmosphereColumn(canvas, dt, playing, pos);
        else if (npRightPanel == 2) drawCommentsColumn(canvas);
        else drawQueueColumn(canvas);
        canvas.restore();
    }

    private void drawKaraokeLyricsColumn(Canvas canvas, float dt, long posMs) {
        List<Models.LyricLine> lines = currentLyrics.lines;
        if (lines.isEmpty()) {
            setText(30, Typeface.BOLD, Color.argb(175, 255, 255, 255), Paint.Align.LEFT);
            canvas.drawText(currentLyrics.sourceLabel.isEmpty() ? "纯音乐 / 暂无歌词" : currentLyrics.sourceLabel, 820, 520, tp);
            return;
        }

        int activeIdx = LyricEngine.findActiveIndex(lines, posMs);
        int focusIdx = (focusZone == FocusZone.NOW_PLAYING_RIGHT)
            ? clampInt(npRightFocusIdx, 0, lines.size() - 1)
            : Math.max(0, activeIdx);

        float[] heights = new float[lines.size()];
        float[] yOffsets = new float[lines.size()];
        float runningY = 0f;
        for (int i = 0; i < lines.size(); i++) {
            Models.LyricLine line = lines.get(i);
            float lh = (i == activeIdx ? 92f : 74f) + (line.translation.isEmpty() ? 0f : 38f);
            yOffsets[i] = runningY;
            heights[i] = lh;
            runningY += lh;
        }

        float targetScroll = yOffsets[focusIdx] - 320f;
        lyricScrollY += (targetScroll - lyricScrollY) * Math.min(1f, dt * 8.5f);

        float baseX = 824f;
        float maxW = 980f;

        for (int i = 0; i < lines.size(); i++) {
            float y = 196f + yOffsets[i] - lyricScrollY;
            if (y + heights[i] < 130f || y > 1050f) continue;

            Models.LyricLine line = lines.get(i);
            boolean isActive = (i == activeIdx);
            boolean isRemoteFocused = (focusZone == FocusZone.NOW_PLAYING_RIGHT && i == focusIdx);
            int dist = Math.abs(i - focusIdx);

            if (isRemoteFocused) {
                tmpRect.set(baseX - 24, y - 42, baseX + maxW + 10, y + (line.translation.isEmpty() ? 22 : 56));
                pFill.setColor(Color.argb(46, 255, 255, 255));
                canvas.drawRoundRect(tmpRect, 18, 18, pFill);
            }

            if (isActive) {
                drawActiveKaraokeLine(canvas, line, posMs, baseX, y, maxW);
            } else {
                int alpha = dist == 1 ? 112 : (dist == 2 ? 74 : (dist == 3 ? 46 : 26));
                setText(35, Typeface.BOLD, Color.argb(alpha, 255, 255, 255), Paint.Align.LEFT);
                canvas.drawText(ellipsize(line.text, maxW), baseX, y, tp);
                if (!line.translation.isEmpty()) {
                    setText(22, Typeface.NORMAL, Color.argb(Math.max(18, alpha - 14), 232, 240, 255), Paint.Align.LEFT);
                    canvas.drawText(ellipsize(line.translation, maxW), baseX, y + 36, tp);
                }
            }
        }
    }

    private void drawActiveKaraokeLine(Canvas canvas, Models.LyricLine line, long posMs, float x, float y, float maxW) {
        final float origX = x;
        final float origY = y;
        setText(45, Typeface.BOLD, Color.argb(95, 255, 255, 255), Paint.Align.LEFT);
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

        tp.setColor(Color.argb(96, 255, 255, 255));
        tp.clearShadowLayer();
        canvas.drawText(fullText, x, y, tp);

        canvas.save();
        canvas.clipRect(x - 12, y - 64, highlightX + 2, y + 26);
        tp.setColor(Color.WHITE);
        tp.setShadowLayer(16f, 0f, 0f, withAlpha(curAccent, 210));
        canvas.drawText(fullText, x, y, tp);
        tp.clearShadowLayer();
        canvas.restore();
        canvas.restore();

        if (!line.translation.isEmpty()) {
            setText(25, Typeface.NORMAL, Color.argb(215, 240, 246, 255), Paint.Align.LEFT);
            canvas.drawText(ellipsize(line.translation, maxW), origX, origY + 44, tp);
        }
    }

    private void drawAtmosphereColumn(Canvas canvas, float dt, boolean playing, long posMs) {
        if (playing) {
            vinylAngle = (vinylAngle + dt * 36f) % 360f;
        }
        float targetArm = playing ? 22f : 4f;
        tonearmDeg += (targetArm - tonearmDeg) * Math.min(1f, dt * 6f);

        Models.Track cur = activeDisplayTrack();
        Models.SongVisuals vis = currentVisuals;
        String hdCoverUrl = (vis != null && !vis.hdCoverUrl.isEmpty()) ? vis.hdCoverUrl : (cur == null ? "" : cur.coverUrl);
        Bitmap cover = host.lookupBitmap(hdCoverUrl);
        if (cover == null && cur != null && !cur.coverUrl.isEmpty()) cover = host.lookupBitmap(cur.coverUrl);
        Bitmap artistPhoto = (vis != null && !vis.artistPhotoUrl.isEmpty()) ? host.lookupBitmap(vis.artistPhotoUrl) : null;

        // Ambient Visual Showcase Card (x=812..1816, y=154..806)
        RectF stage = new RectF(812, 154, 1816, 806);
        boolean rightFocused = (focusZone == FocusZone.NOW_PLAYING_RIGHT);

        canvas.save();
        clipPath.reset();
        clipPath.addRoundRect(stage, 32, 32, Path.Direction.CW);
        canvas.clipPath(clipPath);

        // Deep tinted dark glass backdrop inside card
        pFill.setShader(new LinearGradient(
            stage.left, stage.top, stage.right, stage.bottom,
            withAlpha(curPrimary, 145),
            withAlpha(curDeep, 235),
            Shader.TileMode.CLAMP
        ));
        canvas.drawRect(stage, pFill);
        pFill.setShader(null);

        if (atmosphereStyle == 1) {
            // ---- Style 1: 大画幅歌曲氛围画廊 (Full-Bleed Cinematic Artwork + Slow Ken-Burns + Artist Portrait) ----
            Bitmap heroImg = (artistPhoto != null) ? artistPhoto : cover;
            if (heroImg != null) {
                float zoom = 1.04f + 0.045f * (float) Math.sin(fluidPhase * 0.55f);
                float panX = 18f * (float) Math.sin(fluidPhase * 0.42f);
                float panY = 12f * (float) Math.cos(fluidPhase * 0.36f);
                canvas.save();
                canvas.translate(stage.centerX() + panX, stage.centerY() + panY);
                canvas.scale(zoom, zoom);
                canvas.translate(-stage.centerX(), -stage.centerY());
                pBitmap.setAlpha(225);
                drawRoundedBitmap(canvas, heroImg, stage, 0);
                pBitmap.setAlpha(255);
                canvas.restore();
            }
            pFill.setShader(new LinearGradient(
                stage.left, stage.top, stage.left, stage.bottom,
                new int[]{Color.argb(55, 6, 8, 16), Color.argb(25, 6, 8, 16), Color.argb(195, 6, 8, 16)},
                new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP
            ));
            canvas.drawRect(stage, pFill);
            pFill.setShader(null);

            drawGlowOrb(canvas, stage.left + 210 + 70 * (float) Math.sin(fluidPhase * 0.7f), stage.top + 170, 220, withAlpha(curAccent, 95));
            drawGlowOrb(canvas, stage.right - 180 + 60 * (float) Math.cos(fluidPhase * 0.6f), stage.top + 250, 200, withAlpha(curPrimary, 85));

            if (cover != null && heroImg == artistPhoto) {
                RectF miniArt = new RectF(stage.left + 38, stage.bottom - 208, stage.left + 168, stage.bottom - 78);
                pFill.setColor(Color.argb(120, 0, 0, 0));
                canvas.drawRoundRect(new RectF(miniArt.left + 4, miniArt.top + 8, miniArt.right + 4, miniArt.bottom + 8), 20, 20, pFill);
                drawRoundedBitmap(canvas, cover, miniArt, 20);
                pStroke.setColor(Color.argb(150, 255, 255, 255));
                pStroke.setStrokeWidth(2f);
                canvas.drawRoundRect(miniArt, 20, 20, pStroke);
            }
        } else {
            // ---- Style 0: 黑胶唱机氛围画廊 (Blurred Cover Backdrop + Album Sleeve + Spinning Hi-Fi Vinyl + Tonearm) ----
            if (cover != null) {
                pBitmap.setAlpha(58);
                drawRoundedBitmap(canvas, cover, stage, 0);
                pBitmap.setAlpha(255);
            }
            pFill.setShader(new LinearGradient(
                stage.left, stage.top, stage.right, stage.bottom,
                Color.argb(135, 10, 14, 24),
                Color.argb(175, 8, 10, 18),
                Shader.TileMode.CLAMP
            ));
            canvas.drawRect(stage, pFill);
            pFill.setShader(null);

            drawGlowOrb(canvas, stage.left + 280 + 50 * (float) Math.sin(fluidPhase * 0.8f), stage.centerY() - 50, 310, withAlpha(curAccent, 125));
            drawGlowOrb(canvas, stage.right - 220 + 45 * (float) Math.cos(fluidPhase * 0.65f), stage.centerY() + 40, 290, withAlpha(curPrimary, 115));

            // 1. Spinning Hi-Fi Black Vinyl Disc emerging on the right side
            float vCx = 1456f;
            float vCy = 446f;
            float vR = 190f;

            pFill.setColor(Color.argb(130, 0, 0, 0));
            canvas.drawCircle(vCx + 10, vCy + 16, vR + 2, pFill);

            pFill.setShader(new RadialGradient(
                vCx, vCy, vR,
                new int[]{Color.rgb(34, 38, 48), Color.rgb(16, 18, 24), Color.rgb(24, 27, 35), Color.rgb(12, 14, 19)},
                new float[]{0.34f, 0.55f, 0.78f, 1f},
                Shader.TileMode.CLAMP
            ));
            canvas.drawCircle(vCx, vCy, vR, pFill);
            pFill.setShader(null);

            canvas.save();
            canvas.rotate(vinylAngle * 0.35f, vCx, vCy);
            pFill.setShader(new LinearGradient(
                vCx - vR, vCy - vR, vCx + vR, vCy + vR,
                new int[]{Color.TRANSPARENT, Color.argb(42, 255, 255, 255), Color.TRANSPARENT, Color.argb(30, 255, 255, 255), Color.TRANSPARENT},
                new float[]{0f, 0.28f, 0.5f, 0.74f, 1f},
                Shader.TileMode.CLAMP
            ));
            canvas.drawCircle(vCx, vCy, vR - 3, pFill);
            pFill.setShader(null);
            canvas.restore();

            pStroke.setStrokeWidth(1.2f);
            for (int g = 0; g < 13; g++) {
                float gr = 82f + g * 8.2f;
                pStroke.setColor(Color.argb(g % 2 == 0 ? 34 : 18, 255, 255, 255));
                canvas.drawCircle(vCx, vCy, gr, pStroke);
            }
            pStroke.setColor(Color.argb(72, 255, 255, 255));
            pStroke.setStrokeWidth(2f);
            canvas.drawCircle(vCx, vCy, vR, pStroke);

            float lblR = 72f;
            canvas.save();
            canvas.rotate(vinylAngle, vCx, vCy);
            RectF lblRect = new RectF(vCx - lblR, vCy - lblR, vCx + lblR, vCy + lblR);
            if (cover != null) {
                drawRoundedBitmap(canvas, cover, lblRect, lblR);
            } else {
                pFill.setColor(curAccent);
                canvas.drawCircle(vCx, vCy, lblR, pFill);
            }
            pStroke.setColor(Color.argb(180, 255, 255, 255));
            pStroke.setStrokeWidth(2.5f);
            canvas.drawCircle(vCx, vCy, lblR, pStroke);
            canvas.restore();

            pFill.setColor(Color.rgb(20, 24, 34));
            canvas.drawCircle(vCx, vCy, 11f, pFill);
            pStroke.setColor(Color.argb(160, 220, 232, 255));
            pStroke.setStrokeWidth(2f);
            canvas.drawCircle(vCx, vCy, 11f, pStroke);

            // 2. High-Res Album Cover Sleeve resting on the left of the vinyl
            RectF sleeve = new RectF(896, 254, 1280, 638);
            pFill.setColor(Color.argb(140, 0, 0, 0));
            canvas.drawRoundRect(new RectF(sleeve.left + 8, sleeve.top + 18, sleeve.right + 12, sleeve.bottom + 20), 26, 26, pFill);
            if (cover != null) {
                drawRoundedBitmap(canvas, cover, sleeve, 26);
            } else {
                pFill.setColor(Color.argb(150, 28, 36, 54));
                canvas.drawRoundRect(sleeve, 26, 26, pFill);
                setText(84, Typeface.BOLD, Color.argb(120, 255, 255, 255), Paint.Align.CENTER);
                canvas.drawText("♪", sleeve.centerX(), sleeve.centerY() + 28, tp);
            }
            pStroke.setColor(Color.argb(95, 255, 255, 255));
            pStroke.setStrokeWidth(2f);
            canvas.drawRoundRect(sleeve, 26, 26, pStroke);

            // 3. Sleek Metallic Tonearm pivoting smoothly onto the vinyl edge
            float pivotX = 1680f;
            float pivotY = 236f;
            canvas.save();
            canvas.rotate(tonearmDeg, pivotX, pivotY);
            pStroke.setStrokeCap(Paint.Cap.ROUND);
            pStroke.setStrokeWidth(7f);
            pStroke.setColor(Color.argb(90, 0, 0, 0));
            canvas.drawLine(pivotX + 3, pivotY + 6, pivotX - 24, pivotY + 188, pStroke);
            pStroke.setColor(Color.argb(235, 222, 232, 248));
            canvas.drawLine(pivotX, pivotY, pivotX - 26, pivotY + 182, pStroke);
            pFill.setColor(Color.rgb(240, 246, 255));
            canvas.drawRoundRect(pivotX - 38, pivotY + 174, pivotX - 16, pivotY + 210, 6, 6, pFill);
            pStroke.setStrokeCap(Paint.Cap.BUTT);
            canvas.restore();
            pFill.setColor(Color.argb(215, 34, 42, 60));
            canvas.drawCircle(pivotX, pivotY, 22f, pFill);
            pStroke.setColor(Color.argb(180, 210, 224, 248));
            pStroke.setStrokeWidth(3f);
            canvas.drawCircle(pivotX, pivotY, 22f, pStroke);
            pFill.setColor(Color.WHITE);
            canvas.drawCircle(pivotX, pivotY, 7f, pFill);
        }

        // Top-left Artist Portrait + Song Visual Tag Pill
        String artistName = (vis != null && !vis.artistName.isEmpty()) ? vis.artistName : (cur == null ? "" : cur.artist);
        String albumTag = (vis != null && !vis.albumName.isEmpty()) ? ("《" + vis.albumName + "》")
            : (cur != null && !cur.album.isEmpty() ? ("《" + cur.album + "》") : "");
        String yearTag = (vis != null && vis.releaseDate.length() >= 4) ? vis.releaseDate.substring(0, 4) : "";
        String subBadge = albumTag + (yearTag.isEmpty() ? "" : (albumTag.isEmpty() ? yearTag : (" · " + yearTag)));

        float pillH = 66f;
        float pillX = stage.left + 26f;
        float pillY = stage.top + 22f;
        float pillW = Math.min(520f, Math.max(240f, 110f + Math.max(artistName.length(), subBadge.length()) * 18f));
        RectF badgeRect = new RectF(pillX, pillY, pillX + pillW, pillY + pillH);
        pFill.setColor(Color.argb(145, 14, 18, 30));
        canvas.drawRoundRect(badgeRect, 33, 33, pFill);
        pStroke.setColor(Color.argb(65, 255, 255, 255));
        pStroke.setStrokeWidth(1.5f);
        canvas.drawRoundRect(badgeRect, 33, 33, pStroke);

        RectF avRect = new RectF(pillX + 7, pillY + 7, pillX + 59, pillY + 59);
        Bitmap avBmp = artistPhoto != null ? artistPhoto : cover;
        if (avBmp != null) {
            drawRoundedBitmap(canvas, avBmp, avRect, 26);
        } else {
            pFill.setColor(withAlpha(curAccent, 200));
            canvas.drawCircle(avRect.centerX(), avRect.centerY(), 26, pFill);
        }
        pStroke.setColor(Color.argb(200, 255, 255, 255));
        pStroke.setStrokeWidth(2f);
        canvas.drawCircle(avRect.centerX(), avRect.centerY(), 26, pStroke);

        setText(18, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
        canvas.drawText(ellipsize(artistName, pillW - 86), pillX + 72, pillY + 30, tp);
        setText(14, Typeface.NORMAL, Color.argb(200, 212, 226, 248), Paint.Align.LEFT);
        canvas.drawText(ellipsize(subBadge.isEmpty() ? "沉浸氛围视觉" : subBadge, pillW - 86), pillX + 72, pillY + 52, tp);

        // Animated 38-bar Music Rhythm Spectrum Visualizer along bottom of stage
        int bars = 38;
        float specLeft = stage.left + 54f;
        float specW = stage.width() - 108f;
        float barStep = specW / bars;
        float barW = Math.max(6f, barStep * 0.44f);
        float baseLineY = stage.bottom - 26f;
        for (int i = 0; i < bars; i++) {
            float norm = (i / (float) (bars - 1)) * 2f - 1f;
            float envelope = 1f - 0.55f * norm * norm;
            float wave = playing
                ? (0.28f + 0.72f * Math.abs((float) Math.sin(fluidPhase * 5.2f + i * 0.48f)
                    * (float) Math.cos(fluidPhase * 2.9f - i * 0.27f)))
                : 0.14f;
            float bh = Math.max(6f, 58f * envelope * wave);
            float bx = specLeft + i * barStep + (barStep - barW) / 2f;
            pFill.setColor(withAlpha(ArtworkPalette.lerpColor(curAccent, Color.WHITE, 0.38f + 0.45f * wave), playing ? 215 : 95));
            canvas.drawRoundRect(bx, baseLineY - bh, bx + barW, baseLineY, barW / 2f, barW / 2f, pFill);
        }

        canvas.restore();

        pStroke.setColor(rightFocused ? Color.WHITE : Color.argb(68, 255, 255, 255));
        pStroke.setStrokeWidth(rightFocused ? 3.2f : 1.6f);
        canvas.drawRoundRect(stage, 32, 32, pStroke);

        // Live 2-Line Floating Atmospheric Lyrics below the Showcase Card
        float centerStageX = stage.centerX();
        List<Models.LyricLine> lines = currentLyrics.lines;
        if (!lines.isEmpty()) {
            int activeIdx = Math.max(0, LyricEngine.findActiveIndex(lines, posMs));
            Models.LyricLine curLine = lines.get(activeIdx);
            setText(30, Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
            tp.setShadowLayer(14f, 0f, 0f, withAlpha(curAccent, 210));
            canvas.drawText(ellipsize(curLine.text, 960), centerStageX, 864, tp);
            tp.clearShadowLayer();

            String secondLine = !curLine.translation.isEmpty() ? curLine.translation
                : (activeIdx + 1 < lines.size() ? lines.get(activeIdx + 1).text : "");
            if (!secondLine.isEmpty()) {
                setText(19, Typeface.NORMAL, Color.argb(160, 224, 234, 252), Paint.Align.CENTER);
                canvas.drawText(ellipsize(secondLine, 940), centerStageX, 906, tp);
            }
        } else {
            setText(24, Typeface.BOLD, Color.argb(200, 235, 242, 255), Paint.Align.CENTER);
            canvas.drawText(cur == null ? "" : ellipsize(cur.name + "  ·  " + cur.artist, 940), centerStageX, 872, tp);
        }

        setText(15, Typeface.NORMAL, Color.argb(150, 200, 216, 244), Paint.Align.CENTER);
        String styleLabel = atmosphereStyle == 0 ? "黑胶唱机氛围" : "大画幅写真氛围";
        canvas.drawText("当前：" + styleLabel + "  ·  按 ↑ 进入后按 OK 切换视觉风格  ·  → 切换右侧视图", centerStageX, 964, tp);
    }

    private void drawCommentsColumn(Canvas canvas) {
        setText(24, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
        canvas.drawText("精彩热评 (" + currentComments.size() + ")", 816, 174, tp);
        if (currentComments.isEmpty()) {
            setText(21, Typeface.NORMAL, Color.argb(165, 224, 232, 248), Paint.Align.LEFT);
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
            float a = tmpMotion3[0] * edgeA;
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

    private void drawQueueColumn(Canvas canvas) {
        setText(24, Typeface.BOLD, Color.WHITE, Paint.Align.LEFT);
        canvas.drawText("播放队列 (" + currentQueue.size() + ")", 816, 174, tp);
        if (currentQueue.isEmpty()) {
            setText(21, Typeface.NORMAL, Color.argb(165, 224, 232, 248), Paint.Align.LEFT);
            canvas.drawText("播放队列为空", 816, 248, tp);
            return;
        }
        drawTrackTable(canvas, currentQueue, 812, 198, 1004, 810,
            focusZone == FocusZone.NOW_PLAYING_RIGHT, npRightFocusIdx, queueScroll, true,
            npQueueMotion, "npq");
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

        // 4 Elastic Switchable Platform Tabs (← / →)
        Models.LoginChannel[] channels = Models.LoginChannel.values();
        float tabW = 250f;
        float tabGap = 14f;
        float startX = 960f - (channels.length * tabW + (channels.length - 1) * tabGap) / 2f;
        int activeOrd = activeLoginChannel.ordinal();
        loginTabPill.setTarget(startX + activeOrd * (tabW + tabGap), tabW, 1f);
        for (int i = 0; i < channels.length; i++) {
            float tx = startX + i * (tabW + tabGap);
            tmpRect.set(tx, 206, tx + tabW, 258);
            pFill.setColor(Color.argb(46, 255, 255, 255));
            canvas.drawRoundRect(tmpRect, 26, 26, pFill);
        }
        int selColor = (activeLoginChannel == Models.LoginChannel.QISHUI) ? Color.rgb(0, 178, 134) : Color.rgb(38, 122, 255);
        drawElasticHorizontalPill(canvas, loginTabPill, 206, 258, 26, selColor, true, "lg_tab:" + activeOrd);
        for (int i = 0; i < channels.length; i++) {
            Models.LoginChannel ch = channels[i];
            float tx = startX + i * (tabW + tabGap);
            boolean isChLogged = (ch == Models.LoginChannel.NETEASE) ? neteaseLoggedIn
                : (ch == Models.LoginChannel.QISHUI ? qishuiLoggedIn : qqLoggedIn);
            String label = ch.label + (isChLogged ? " ✓" : "");
            setText(18, Typeface.BOLD, Color.WHITE, Paint.Align.CENTER);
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
        if (isConfirm(keyCode)) {
            triggerPress(currentFocusedKey());
        }
        if (handleKey(keyCode)) {
            invalidate();
            return true;
        }
        return super.onKeyDown(keyCode, event);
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
            int maxSize = npRightPanel == 0 ? currentLyrics.lines.size()
                : (npRightPanel == 1 ? 1
                : (npRightPanel == 2 ? currentComments.size() : currentQueue.size()));
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                focusZone = FocusZone.NOW_PLAYING_CONTROLS;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                npRightPanel = (npRightPanel + 1) % 4;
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
                if (npRightPanel == 1) {
                    atmosphereStyle = (atmosphereStyle + 1) % 2;
                    showToast(atmosphereStyle == 0 ? "氛围视觉：黑胶唱机画廊" : "氛围视觉：大画幅写真画廊");
                    return true;
                }
                if (maxSize > 0) {
                    int idx = clampInt(npRightFocusIdx, 0, maxSize - 1);
                    if (npRightPanel == 0) {
                        host.onSeekTo(currentLyrics.lines.get(idx).timeMs);
                        showToast("已跳转到该句歌词");
                    } else if (npRightPanel == 3) {
                        host.onPlayTrack(currentQueue, idx);
                    }
                }
                return true;
            }
            return true;
        }

        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            if (npControlFocus >= 5) npControlFocus = (npControlFocus == 5) ? 1 : 3;
            else {
                focusZone = FocusZone.NOW_PLAYING_RIGHT;
                resetRightPanelFocus();
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (npControlFocus <= 4) npControlFocus = npControlFocus <= 2 ? 5 : 6;
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (npControlFocus > 0 && npControlFocus <= 4) npControlFocus--;
            else if (npControlFocus == 6) npControlFocus = 5;
            else host.onSeekBy(-10_000L);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (npControlFocus < 4) npControlFocus++;
            else if (npControlFocus == 5) npControlFocus = 6;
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
                    npRightPanel = (npRightPanel + 1) % 4;
                    resetRightPanelFocus();
                    break;
                case 6: host.onRequestSourcePicker(); break;
            }
            return true;
        }
        return false;
    }

    private void resetRightPanelFocus() {
        long now = SystemClock.uptimeMillis();
        npRightSwitchMs = now;
        if (npRightPanel == 0) {
            npRightFocusIdx = Math.max(0, LyricEngine.findActiveIndex(currentLyrics.lines, audio.position()));
        } else if (npRightPanel == 1) {
            npRightFocusIdx = 0;
        } else if (npRightPanel == 2) {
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
        if (npRightPanel == 2) {
            if (npRightFocusIdx < commentsScroll) commentsScroll = npRightFocusIdx;
            if (npRightFocusIdx >= commentsScroll + 5) commentsScroll = npRightFocusIdx - 4;
        } else if (npRightPanel == 3) {
            if (npRightFocusIdx < queueScroll) queueScroll = npRightFocusIdx;
            if (npRightFocusIdx >= queueScroll + 10) queueScroll = npRightFocusIdx - 9;
        }
    }

    private boolean handleSidebarKey(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            int prev = sidebarFocus;
            sidebarFocus = Math.max(NAV_ACCOUNT, sidebarFocus - 1);
            if (sidebarFocus != prev) sidebarFocusPill.pos.impulse(-130f);
            if (sidebarFocus != NAV_ACCOUNT) switchToTab(sidebarFocus);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            int prev = sidebarFocus;
            sidebarFocus = Math.min(NAV_SETTINGS, sidebarFocus + 1);
            if (sidebarFocus != prev) sidebarFocusPill.pos.impulse(130f);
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
            if (miniBarFocus < 6) miniBarFocus++;
            return true;
        }
        if (isConfirm(keyCode)) {
            switch (miniBarFocus) {
                case 0: setFullscreenNowPlaying(true); break;
                case 1: host.onPrevTrack(); break;
                case 2: host.onTogglePlayPause(); break;
                case 3: host.onNextTrack(); break;
                case 4: host.onToggleLikeCurrent(); break;
                case 5: host.onRequestSourcePicker(); break;
                case 6: openQueueDrawer(); break;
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
            case NAV_MY_LIBRARY: return handleMyLibKey(keyCode);
            case NAV_SETTINGS: return handleSettingsKey(keyCode);
            default: return false;
        }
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
                else if (homeHeroIdx == 1) host.onOpenDailyRecommend();
                else if (homeHeroIdx == 2) host.onStartPersonalFm();
                else if (homeHeroIdx == 3) host.onOpenHotSoaring();
                else openSearchVirtualKeyboard();
                return true;
            }
        } else if (homeSection == 1) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (homePlaylistTab > 0) {
                    homePlaylistTab--;
                    homePlaylistIdx = 0;
                    homePlaylistScroll = 0;
                    homePlScrollMotion.triggerCascade(SystemClock.uptimeMillis(), 0);
                } else moveFocusToSidebar();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (homePlaylistTab < HOME_PL_TABS.length - 1) {
                    homePlaylistTab++;
                    homePlaylistIdx = 0;
                    homePlaylistScroll = 0;
                    homePlScrollMotion.triggerCascade(SystemClock.uptimeMillis(), 0);
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                homeSection = 0;
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (!activePls.isEmpty()) homeSection = 2;
                else if (!homeNewSongs.isEmpty()) homeSection = 3;
                else focusZone = FocusZone.MINI_BAR;
                return true;
            }
            if (isConfirm(keyCode) && !activePls.isEmpty()) {
                homeSection = 2;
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
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                searchFocusArea = 1;
                return true;
            }
            if (isConfirm(keyCode)) {
                searchKeyboardOpen = true;
                searchKbFocusPanel = 0;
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
                } else if ("系统键盘".equals(key)) {
                    host.onRequestSystemKeyboardSearch(searchDraft);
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
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            if (settingsIdx > 0) settingsIdx--;
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (settingsIdx < 5) settingsIdx++;
            else focusZone = FocusZone.MINI_BAR;
            return true;
        }
        if (isConfirm(keyCode)) {
            switch (settingsIdx) {
                case 0: host.onCycleSourceMode(); break;
                case 1: host.onCycleQuality(); break;
                case 2: host.onToggleAmll(); break;
                case 3: host.onRequestCustomSourceInput(); break;
                case 4: host.onPickLocalAudio(); break;
                case 5: host.onRequestLoginChannel(activeLoginChannel); break;
            }
            return true;
        }
        return false;
    }

    private boolean handleDetailKey(int keyCode) {
        if (detailFocusArea == 0) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (detailBtnIdx > 0) detailBtnIdx--;
                else moveFocusToSidebar();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (detailBtnIdx < 1) detailBtnIdx++;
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
        if (event.getAction() != MotionEvent.ACTION_UP) return true;
        float lx = event.getX() / Math.max(0.01f, viewScaleX);
        float ly = event.getY() / Math.max(0.01f, viewScaleY);
        if (modal == ModalType.LOGIN_QR) {
            if (ly >= 198 && ly <= 268) {
                Models.LoginChannel[] all = Models.LoginChannel.values();
                float tabW = 250f;
                float tabGap = 14f;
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
        if (modal != ModalType.NONE) {
            closeModalSmooth();
            invalidate();
            return true;
        }
        if (nowPlayingFullscreen) {
            if (ly >= 76 && ly <= 130 && lx >= 812 && lx <= 1320) {
                int idx = (int) ((lx - 812f) / 124f);
                if (idx >= 0 && idx < 4) {
                    npRightPanel = idx;
                    resetRightPanelFocus();
                }
            } else if (ly >= 780 && ly <= 880 && lx < 700) {
                if (lx < 200) host.onTogglePlayMode();
                else if (lx < 305) host.onPrevTrack();
                else if (lx < 425) host.onTogglePlayPause();
                else if (lx < 540) host.onNextTrack();
                else host.onToggleLikeCurrent();
            } else if (ly >= 910 && ly <= 984 && lx >= 112 && lx <= 390) {
                npRightPanel = (npRightPanel + 1) % 4;
                resetRightPanelFocus();
            } else if (ly >= 910 && ly <= 984 && lx >= 412 && lx <= 700) {
                host.onRequestSourcePicker();
            }
            invalidate();
            return true;
        }
        if (lx <= 304) {
            if (ly >= 122 && ly <= 202) host.onRequestLoginChannel(activeLoginChannel);
            else if (ly >= 256 && ly <= 312) switchToTab(NAV_HOME);
            else if (ly >= 324 && ly <= 380) switchToTab(NAV_COVERFLOW);
            else if (ly >= 392 && ly <= 448) switchToTab(NAV_EXPLORE);
            else if (ly >= 460 && ly <= 516) switchToTab(NAV_SEARCH);
            else if (ly >= 574 && ly <= 630) switchToTab(NAV_LIKED);
            else if (ly >= 642 && ly <= 698) switchToTab(NAV_MY_LIBRARY);
            else if (ly >= 710 && ly <= 766) switchToTab(NAV_SETTINGS);
            invalidate();
            return true;
        }
        if (ly >= 956 && ly <= 1052 && lx >= 336) {
            if (lx <= 840) setFullscreenNowPlaying(true);
            else if (lx >= 1315 && lx < 1380) host.onPrevTrack();
            else if (lx >= 1380 && lx < 1450) host.onTogglePlayPause();
            else if (lx >= 1450 && lx < 1520) host.onNextTrack();
            else if (lx >= 1520 && lx < 1590) host.onToggleLikeCurrent();
            else if (lx >= 1590 && lx < 1682) host.onRequestSourcePicker();
            else if (lx >= 1682) openQueueDrawer();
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
            "QQ音乐 · 私人雷达", "为你捕捉 QQ 音乐宝藏热歌",
            "", 35, 0, "radar", null
        ));
        usedKeys.add("qq:qq_radar");

        combined.add(new Models.Playlist(
            "3136952023", Models.Platform.NETEASE,
            "网易云 · 私人雷达", "根据你的听歌品味每日更新",
            "https://p1.music.126.net/J5Gf2W1XSuwOS0gegA9ryA==/109951168645398914.jpg?param=360y360",
            35, 0, "radar", null
        ));
        usedKeys.add("netease:3136952023");

        combined.add(new Models.Playlist(
            "qishui_radar", Models.Platform.QISHUI,
            "汽水音乐 · 私人雷达", "汽水每日精选 · 猜你喜欢",
            "", 30, 0, "radar", null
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
            if (npRightPanel == 3) return "npq:" + npRightFocusIdx;
            if (npRightPanel == 2) return "cm:" + npRightFocusIdx;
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
                if (homeSection == 1) return "hpl_tab:" + homePlaylistTab;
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
        canvas.save();
        clipPath.reset();
        clipPath.addRoundRect(dst, radius, radius, Path.Direction.CW);
        canvas.clipPath(clipPath);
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
        canvas.drawBitmap(bmp, tmpSrcRect, dst, pBitmap);
        canvas.restore();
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
