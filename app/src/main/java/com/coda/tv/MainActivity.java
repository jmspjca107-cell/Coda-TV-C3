package com.coda.tv;

import android.app.AlertDialog;
import android.app.SearchManager;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaMetadata;
import android.media.MediaMetadataRetriever;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.speech.RecognizerIntent;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends AppCompatActivity implements CodaTvView.Host, AudioEngine.Listener, LanCompanionServer.Listener {
    private static final int PICK_LOCAL_AUDIO = 6101;
    private static final int REQUEST_VOICE_SEARCH = 6102;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService ioPool = Executors.newSingleThreadExecutor();
    private final ExecutorService updatePool = Executors.newSingleThreadExecutor();
    private final AppUpdater appUpdater = new AppUpdater();
    private final Random random = new Random();
    private final List<Models.Track> queue = new ArrayList<>();

    private MultiPlatformClient client;
    private AudioEngine audio;
    private CodaTvView tvView;
    private FrameLayout rootLayout;
    private QishuiPassportSession qishuiSession;
    private LanCompanionServer lanServer;
    private MediaSession mediaSession;
    private boolean launchedWithVoiceSearch = false;

    private int queueIndex = -1;
    private Models.PlayMode playMode = Models.PlayMode.SEQUENCE;
    private int playbackGeneration = 0;
    private int loginGeneration = 0;
    private int suggestionGeneration = 0;

    private boolean neteaseLoggedIn = false;
    private String neteaseUserId = "";
    private String neteaseNickname = "";
    private boolean qqLoggedIn = false;
    private String qqNickname = "";
    private boolean qishuiLoggedIn = false;
    private String qishuiNickname = "";
    private boolean kugouLoggedIn = false;
    private String kugouNickname = "";
    private boolean kuwoLoggedIn = false;
    private String kuwoNickname = "";
    private List<Models.Playlist> cachedQqPlaylists = new ArrayList<>();

    private long lastExitPressAt = 0;
    private boolean destroyed = false;
    private int homeRetryCount = 0;
    private int startupPlaybackRetryRemaining = 0;
    private int consecutiveSkipErrors = 0;

    private Models.Track activeListeningTrack = null;
    private long activeTrackAccumulatedSec = 0L;
    private boolean activeTrackScrobbled = false;

    private AppUpdater.UpdateInfo latestUpdateInfo = null;
    private File downloadedUpdateApk = null;
    private boolean updateDownloading = false;
    private boolean waitingInstallPermission = false;
    private AtomicBoolean updateCancelFlag = new AtomicBoolean(false);

    private final Runnable periodicStateSaver = new Runnable() {
        @Override
        public void run() {
            if (destroyed) return;
            persistPlaybackState(false);
            main.postDelayed(this, 10_000L);
        }
    };

    private final Runnable listeningStatsTicker = new Runnable() {
        @Override
        public void run() {
            if (destroyed) return;
            if (audio != null && audio.isPlaying()) {
                Models.Track cur = audio.currentTrack();
                if (cur != null) {
                    if (activeListeningTrack == null || !cur.id.equals(activeListeningTrack.id)) {
                        activeListeningTrack = cur;
                        activeTrackAccumulatedSec = 0L;
                        activeTrackScrobbled = false;
                    }
                    client.recordListeningDelta(cur, 5L, false);
                    activeTrackAccumulatedSec += 5L;
                    if (!activeTrackScrobbled && activeTrackAccumulatedSec >= 45L && neteaseLoggedIn) {
                        activeTrackScrobbled = true;
                        client.reportNeteaseScrobble(cur, activeTrackAccumulatedSec, null);
                    }
                }
            }
            main.postDelayed(this, 5_000L);
        }
    };

    private void flushScrobbleForActiveTrack() {
        if (activeListeningTrack != null && !activeTrackScrobbled && activeTrackAccumulatedSec >= 25L && neteaseLoggedIn) {
            activeTrackScrobbled = true;
            client.reportNeteaseScrobble(activeListeningTrack, activeTrackAccumulatedSec, null);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemUi();

        client = new MultiPlatformClient(this);
        audio = new AudioEngine(this, this);
        tvView = new CodaTvView(this, this, audio, client);
        tvView.setAppVersionText(AppUpdater.getCurrentVersionName(this));

        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(Color.rgb(10, 13, 20));
        rootLayout.addView(tvView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));
        setContentView(rootLayout);
        qishuiSession = new QishuiPassportSession(this, rootLayout, client, visible -> {
            if (destroyed) return;
            if (!visible) {
                hideSystemUi();
                tvView.requestFocus();
                tvView.invalidate();
            }
        });
        tvView.requestFocus();

        initMediaSession();
        launchedWithVoiceSearch = hasVoiceOrSearchIntent(getIntent());
        startLanCompanion();
        bootstrapInitialContent();
        if (launchedWithVoiceSearch) {
            handleIncomingVoiceOrSearchIntent(getIntent());
        }
        main.postDelayed(periodicStateSaver, 10_000L);
        main.postDelayed(listeningStatsTicker, 5_000L);
        main.postDelayed(() -> {
            if (!destroyed) onCheckForUpdates(false);
        }, 3_500L);
    }

    private void persistPlaybackState(boolean syncCommit) {
        if (client == null || audio == null || queue.isEmpty() || queueIndex < 0 || queueIndex >= queue.size()) return;
        client.savePlaybackSnapshot(queue, queueIndex, audio.position(), playMode, tvView != null && tvView.isFullscreenNowPlaying(), syncCommit);
    }

    private void restoreAndAutoPlayLastSession() {
        Models.PlaybackSnapshot snap = client.loadPlaybackSnapshot();
        if (snap == null || snap.queue.isEmpty()) return;
        queue.clear();
        queue.addAll(snap.queue);
        queueIndex = Math.max(0, Math.min(snap.queueIndex, queue.size() - 1));
        playMode = snap.playMode;
        Models.Track target = queue.get(queueIndex);
        long resumeMs = snap.positionMs;
        if (target.durationMs > 12_000L && resumeMs >= target.durationMs - 6_000L) {
            resumeMs = 0L;
        }
        tvView.setQueueState(queue, queueIndex, playMode);
        startupPlaybackRetryRemaining = 3;
        startPlayingQueueIndex(queueIndex, null, resumeMs);
        Models.StartupPage startupPage = client.getStartupPage();
        if (startupPage == Models.StartupPage.NOW_PLAYING
            || (startupPage == Models.StartupPage.REMEMBER && snap.wasFullscreen)) {
            tvView.setFullscreenNowPlaying(true);
        } else {
            tvView.setFullscreenNowPlaying(false);
        }
        tvView.showToast("继续播放上次音乐：" + target.name);
    }

    private void startLanCompanion() {
        lanServer = new LanCompanionServer(this, this);
        lanServer.start();
        String url = lanServer.getServerUrl();
        ioPool.execute(() -> {
            Bitmap qr = null;
            try {
                qr = MultiPlatformClient.createQrBitmap(url, 360);
            } catch (Exception ignored) {
            }
            Bitmap finalQr = qr;
            main.post(() -> {
                if (!destroyed) tvView.setLanCompanionInfo(url, finalQr);
            });
        });
    }

    private void syncAccountStatesToView() {
        tvView.setAccountStates(
            neteaseLoggedIn, neteaseNickname,
            qqLoggedIn, qqNickname,
            qishuiLoggedIn, qishuiNickname,
            kugouLoggedIn, kugouNickname,
            kuwoLoggedIn, kuwoNickname
        );
    }

    private void bootstrapInitialContent() {
        tvView.setStatusBanner("正在连接多平台音乐服务...");
        qqLoggedIn = client.isQqLoggedIn();
        qqNickname = client.getQqNickname();
        qishuiLoggedIn = client.isQishuiLoggedIn();
        qishuiNickname = client.getQishuiNickname();
        kugouLoggedIn = client.isKugouLoggedIn();
        kugouNickname = client.getKugouNickname();
        kuwoLoggedIn = client.isKuwoLoggedIn();
        kuwoNickname = client.getKuwoNickname();
        syncAccountStatesToView();

        // Instant cold-start hydration from local disk cache (<20ms, zero blank wait!)
        Models.HomeData cachedHome = client.loadCachedHomeData();
        if (cachedHome != null) {
            tvView.setHomeData(cachedHome);
            tvView.setStatusBanner("三平台精选已就绪 · 后台同步最新内容...");
            prefetchPlaylistCovers(cachedHome.recommendedPlaylists);
            prefetchPlaylistCovers(cachedHome.qqRecommendedPlaylists);
            prefetchPlaylistCovers(cachedHome.qishuiRecommendedPlaylists);
            prefetchTrackCovers(cachedHome.newSongs);
        }
        List<Models.Playlist> cachedNcm = client.loadCachedNeteasePlaylists();
        if (!cachedNcm.isEmpty()) {
            tvView.setUserPlaylists(cachedNcm);
            prefetchPlaylistCovers(cachedNcm);
        }
        if (qqLoggedIn) {
            List<Models.Playlist> cachedQq = client.loadCachedQqPlaylists();
            if (!cachedQq.isEmpty()) {
                cachedQqPlaylists = new ArrayList<>(cachedQq);
                tvView.setQqUserPlaylists(cachedQqPlaylists);
                prefetchPlaylistCovers(cachedQqPlaylists);
            }
            refreshQqUserPlaylists();
        }
        if (qishuiLoggedIn) {
            List<Models.Playlist> cachedQs = client.loadCachedQishuiPlaylists();
            if (!cachedQs.isEmpty()) {
                tvView.setQishuiUserPlaylists(cachedQs);
                prefetchPlaylistCovers(cachedQs);
            }
            client.fetchQishuiLoginStatus(new MultiPlatformClient.Callback<Models.LoginState>() {
                @Override
                public void onSuccess(Models.LoginState value) {
                    if (destroyed) return;
                    qishuiLoggedIn = value.loggedIn;
                    qishuiNickname = value.nickname;
                    syncAccountStatesToView();
                    if (qishuiLoggedIn) refreshQishuiUserPlaylists();
                }

                @Override
                public void onError(String message) {
                    if (!destroyed && qishuiLoggedIn) refreshQishuiUserPlaylists();
                }
            });
        }

        fetchFreshHomeDiscovery(false);

        client.fetchLoginStatus(new MultiPlatformClient.Callback<Models.LoginState>() {
            @Override
            public void onSuccess(Models.LoginState value) {
                if (destroyed) return;
                neteaseLoggedIn = value.loggedIn;
                neteaseUserId = value.userId;
                neteaseNickname = value.nickname;
                syncAccountStatesToView();
                if (neteaseLoggedIn && !neteaseUserId.isEmpty()) refreshNeteaseUserPlaylists();
            }

            @Override
            public void onError(String message) {
                if (!destroyed) {
                    neteaseLoggedIn = false;
                    neteaseNickname = "";
                    syncAccountStatesToView();
                }
            }
        });

        if (!launchedWithVoiceSearch) {
            restoreAndAutoPlayLastSession();
        }
    }

    private void prefetchPlaylistCovers(List<Models.Playlist> playlists) {
        if (playlists == null) return;
        int limit = Math.min(playlists.size(), 10);
        for (int i = 0; i < limit; i++) {
            String url = playlists.get(i).coverUrl;
            if (!url.isEmpty()) loadCoverAsync(url);
        }
    }

    private void prefetchTrackCovers(List<Models.Track> tracks) {
        if (tracks == null) return;
        int limit = Math.min(tracks.size(), 12);
        for (int i = 0; i < limit; i++) {
            String url = tracks.get(i).coverUrl;
            if (!url.isEmpty()) loadCoverAsync(url);
        }
    }

    private void loadCoverAsync(String url) {
        if (url == null || url.isEmpty() || client.getCachedBitmap(url) != null) return;
        client.loadBitmap(url, new MultiPlatformClient.Callback<Bitmap>() {
            @Override
            public void onSuccess(Bitmap value) {
                if (!destroyed) tvView.onCoverBitmapLoaded(url, value);
            }

            @Override
            public void onError(String message) {
            }
        });
    }

    // ---- CodaTvView.Host ----

    @Override
    public Bitmap lookupBitmap(String url) {
        if (url == null || url.isEmpty()) return null;
        Bitmap cached = client.getCachedBitmap(url);
        if (cached == null) loadCoverAsync(url);
        return cached;
    }

    @Override
    public boolean isTrackLiked(Models.Track track) {
        return client.isLiked(track);
    }

    @Override
    public void onSelectExploreCategory(String category) {
        tvView.setStatusBanner("正在加载「" + category + "」歌单...");
        client.fetchExplorePlaylists(category, new MultiPlatformClient.Callback<List<Models.Playlist>>() {
            @Override
            public void onSuccess(List<Models.Playlist> value) {
                if (destroyed) return;
                tvView.setExplorePlaylists(value);
                tvView.setStatusBanner("已加载「" + category + "」精选歌单");
                prefetchPlaylistCovers(value);
            }

            @Override
            public void onError(String message) {
                if (!destroyed) tvView.showToast("分类歌单加载失败：" + message);
            }
        });
    }

    @Override
    public void onOpenPlaylist(Models.Playlist playlist) {
        if (playlist == null) return;
        if ("login_qq_liked".equals(playlist.id)) {
            onOpenQqLikedPlaylist();
            return;
        }
        if ("login_netease_liked".equals(playlist.id)) {
            tvView.showToast("请先扫码登录网易云音乐同步「我喜欢的音乐」");
            onRequestLoginChannel(Models.LoginChannel.NETEASE);
            return;
        }
        if ("login_qishui_liked".equals(playlist.id)) {
            tvView.showToast("请先扫码登录汽水音乐同步「我喜欢的音乐」");
            onRequestLoginChannel(Models.LoginChannel.QISHUI);
            return;
        }
        tvView.openPlaylistDetail(playlist);
        if (!playlist.coverUrl.isEmpty()) loadCoverAsync(playlist.coverUrl);
        if (playlist.id != null && playlist.id.startsWith("qishui_mode:")) {
            client.setQishuiFeedMode(Models.QishuiFeedMode.fromId(playlist.id.substring("qishui_mode:".length())));
        }
        client.fetchPlaylistTracks(playlist, false, new MultiPlatformClient.Callback<List<Models.Track>>() {
            @Override
            public void onSuccess(List<Models.Track> value) {
                if (destroyed) return;
                tvView.setDetailTracks(playlist, value);
                prefetchTrackCovers(value);
            }

            @Override
            public void onError(String message) {
                if (!destroyed) tvView.showToast("歌单曲目加载失败：" + message);
            }
        });
    }

    @Override
    public void onOpenQqGuessYouLike() {
        Models.Playlist guess = new Models.Playlist(
            "qq_guess", Models.Platform.QQ,
            "QQ音乐 · 猜你喜欢",
            qqLoggedIn ? "QQ 官方为你实时推荐 · 可随时换一批" : "QQ 官方实时推荐电台 · 登录更懂你",
            "", 30, 0, "radar", null
        );
        onOpenPlaylist(guess);
    }

    @Override
    public void onOpenQishuiModeFeed(Models.QishuiFeedMode mode) {
        Models.QishuiFeedMode safe = mode == null ? Models.QishuiFeedMode.DEFAULT : mode;
        client.setQishuiFeedMode(safe);
        Models.Playlist pl = new Models.Playlist(
            safe.playlistId(), Models.Platform.QISHUI,
            "汽水音乐 · " + safe.label,
            safe.description + " · 顶部可切换 默认/新鲜/DJ/国风",
            "", 24, 0, "qishui_mode", null
        );
        tvView.showToast("已切换汽水官方「" + safe.label + "」实时拉取中...");
        onOpenPlaylist(pl);
    }

    @Override
    public void onRefreshPlaylistDetail(Models.Playlist playlist) {
        if (playlist == null) return;
        tvView.setDetailLoading(playlist);
        tvView.showToast("正在实时刷新最新推荐曲目...");
        client.fetchPlaylistTracks(playlist, true, new MultiPlatformClient.Callback<List<Models.Track>>() {
            @Override
            public void onSuccess(List<Models.Track> value) {
                if (destroyed) return;
                tvView.setDetailTracks(playlist, value);
                prefetchTrackCovers(value);
                tvView.showToast("已实时更新 " + value.size() + " 首新推荐");
            }

            @Override
            public void onError(String message) {
                if (!destroyed) {
                    tvView.setDetailTracks(playlist, new ArrayList<>());
                    tvView.showToast("实时刷新失败：" + message);
                }
            }
        });
    }

    @Override
    public void onOpenQqLikedPlaylist() {
        if (!qqLoggedIn) {
            tvView.showToast("请先扫码登录 QQ 音乐同步「我喜欢」歌单");
            onRequestLoginChannel(Models.LoginChannel.QQ_MUSIC_QQ);
            return;
        }
        Models.Playlist fav = findQqFavoritePlaylist(cachedQqPlaylists);
        if (fav != null) {
            onOpenPlaylist(fav);
            return;
        }
        tvView.showToast("正在加载 QQ 音乐「我喜欢」歌单...");
        client.fetchQqUserPlaylists(new MultiPlatformClient.Callback<List<Models.Playlist>>() {
            @Override
            public void onSuccess(List<Models.Playlist> value) {
                if (destroyed) return;
                cachedQqPlaylists = value == null ? new ArrayList<>() : new ArrayList<>(value);
                tvView.setQqUserPlaylists(cachedQqPlaylists);
                prefetchPlaylistCovers(cachedQqPlaylists);
                Models.Playlist target = findQqFavoritePlaylist(cachedQqPlaylists);
                if (target != null) {
                    onOpenPlaylist(target);
                } else {
                    tvView.showToast("未找到 QQ 音乐「我喜欢」歌单，请检查登录状态");
                }
            }

            @Override
            public void onError(String message) {
                if (!destroyed) tvView.showToast("加载 QQ 我喜欢失败：" + message);
            }
        });
    }

    private static Models.Playlist findQqFavoritePlaylist(List<Models.Playlist> list) {
        if (list == null || list.isEmpty()) return null;
        for (Models.Playlist pl : list) {
            if (pl.name != null && pl.name.contains("喜欢")) return pl;
        }
        return list.get(0);
    }

    @Override
    public void onOpenDailyRecommend() {
        tvView.showToast("正在加载每日推荐...");
        client.fetchDailyOrHotSongs(new MultiPlatformClient.Callback<List<Models.Track>>() {
            @Override
            public void onSuccess(List<Models.Track> value) {
                if (destroyed) return;
                if (value.isEmpty()) {
                    tvView.showToast("暂无每日推荐曲目");
                    return;
                }
                Models.Playlist virtual = new Models.Playlist(
                    "daily", Models.Platform.NETEASE,
                    neteaseLoggedIn ? "每日推荐" : "今日精选飙升",
                    neteaseLoggedIn ? "根据你的口味每日更新" : "实时热门好歌精选",
                    value.get(0).coverUrl, value.size(), 0, "daily", value
                );
                tvView.openPlaylistDetail(virtual);
                prefetchTrackCovers(value);
            }

            @Override
            public void onError(String message) {
                if (!destroyed) tvView.showToast("每日推荐加载失败：" + message);
            }
        });
    }

    @Override
    public void onStartPersonalFm() {
        tvView.showToast("正在开启私人漫游 FM...");
        client.fetchPersonalFmSongs(new MultiPlatformClient.Callback<List<Models.Track>>() {
            @Override
            public void onSuccess(List<Models.Track> value) {
                if (destroyed) return;
                if (value.isEmpty()) {
                    tvView.showToast("漫游曲库暂不可用");
                    return;
                }
                prefetchTrackCovers(value);
                onPlayTrack(value, 0);
                tvView.setFullscreenNowPlaying(true);
            }

            @Override
            public void onError(String message) {
                if (!destroyed) tvView.showToast("私人漫游启动失败：" + message);
            }
        });
    }

    @Override
    public void onOpenHotSoaring() {
        Models.Playlist soaring = new Models.Playlist(
            "19723756", Models.Platform.NETEASE, "热歌飙升榜", "全网热度实时飙升", "", 100, 0, "toplist", null
        );
        onOpenPlaylist(soaring);
    }

    @Override
    public void onRequestSystemKeyboardSearch(String currentInput) {
        showTextInputDialog("调用系统输入法 / 语音遥控搜索", "输入歌名或歌手名（若未弹出请直接用内置拼音键盘）", currentInput, text -> {
            if (!text.isEmpty()) {
                tvView.openSearchWithQuery(text);
                onExecuteSearch(text, null);
            }
        });
    }

    @Override
    public void onRequestVoiceSearch() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN");
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "请说出歌名或歌手，说完自动搜索并播放");
        try {
            startActivityForResult(intent, REQUEST_VOICE_SEARCH);
        } catch (Exception e) {
            tvView.showToast("系统未提供独立语音识别，已打开语音输入框（可按遥控器语音键说话）");
            onRequestSystemKeyboardSearch("");
        }
    }

    @Override
    public void onQuerySuggestions(String input) {
        suggestionGeneration++;
        int gen = suggestionGeneration;
        String q = input == null ? "" : input.trim();
        if (q.isEmpty()) return;
        main.postDelayed(() -> {
            if (destroyed || gen != suggestionGeneration) return;
            client.fetchSearchSuggestions(q, new MultiPlatformClient.Callback<List<Models.SearchSuggestion>>() {
                @Override
                public void onSuccess(List<Models.SearchSuggestion> value) {
                    if (!destroyed && gen == suggestionGeneration) {
                        tvView.setLiveSuggestions(q, value);
                    }
                }

                @Override
                public void onError(String message) {
                }
            });
        }, 200L);
    }

    @Override
    public void onExecuteSearch(String query, Models.Platform filter) {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) return;
        tvView.setSearchState(q, true, null);
        client.searchAggregate(q, filter, new MultiPlatformClient.Callback<List<Models.Track>>() {
            @Override
            public void onSuccess(List<Models.Track> value) {
                if (destroyed) return;
                tvView.setSearchState(q, false, value);
                prefetchTrackCovers(value);
                tvView.showToast("原唱优先排序 · 找到 " + value.size() + " 首结果");
            }

            @Override
            public void onError(String message) {
                if (!destroyed) {
                    tvView.setSearchState(q, false, new ArrayList<>());
                    tvView.showToast("搜索失败：" + message);
                }
            }
        });
    }

    @Override
    public void onPlayTrack(List<Models.Track> sourceQueue, int index) {
        if (sourceQueue == null || sourceQueue.isEmpty()) return;
        int safeIdx = Math.max(0, Math.min(index, sourceQueue.size() - 1));
        Models.Track picked = sourceQueue.get(safeIdx);
        Models.Track cur = audio.currentTrack();
        if (cur != null && cur.id.equals(picked.id)) {
            if (!tvView.isFullscreenNowPlaying()) {
                tvView.setFullscreenNowPlaying(true);
            }
            return;
        }
        queue.clear();
        queue.addAll(sourceQueue);
        queueIndex = safeIdx;
        tvView.setQueueState(queue, queueIndex, playMode);
        startPlayingQueueIndex(queueIndex, null, 0);
        if (!tvView.isFullscreenNowPlaying()) {
            tvView.setFullscreenNowPlaying(true);
        }
    }

    private void startPlayingQueueIndex(int idx, Models.Platform forcedPlatform, long resumePosMs) {
        if (idx < 0 || idx >= queue.size()) return;
        flushScrobbleForActiveTrack();
        queueIndex = idx;
        Models.Track track = queue.get(idx);
        playbackGeneration++;
        int gen = playbackGeneration;

        activeListeningTrack = track;
        activeTrackAccumulatedSec = 0L;
        activeTrackScrobbled = false;
        client.recordRecentPlay(track);
        client.recordListeningDelta(track, 0L, true);
        tvView.setQueueState(queue, queueIndex, playMode);
        tvView.setNowPlayingTrack(track);
        client.savePlaybackSnapshot(queue, queueIndex, resumePosMs, playMode, tvView.isFullscreenNowPlaying(), false);
        if (!track.coverUrl.isEmpty()) loadCoverAsync(track.coverUrl);

        tvView.showToast("正在匹配原唱音源：" + track.name);

        client.resolvePlayableStream(track, forcedPlatform, new MultiPlatformClient.Callback<Models.ResolvedStream>() {
            @Override
            public void onSuccess(Models.ResolvedStream stream) {
                if (destroyed || gen != playbackGeneration) return;
                startupPlaybackRetryRemaining = 0;
                audio.play(track, stream, resumePosMs);
                tvView.updatePaletteFromTrack(track);
                if (stream.isFallback) {
                    tvView.showToast("已智能匹配原唱：" + stream.sourceLabel + " · " + stream.qualityLabel);
                } else if (stream.isTrial) {
                    tvView.showToast("当前仅试听片段，建议登录账号或按菜单键换源");
                }
                tvView.invalidate();
            }

            @Override
            public void onError(String message) {
                if (destroyed || gen != playbackGeneration) return;
                if (startupPlaybackRetryRemaining > 0) {
                    startupPlaybackRetryRemaining--;
                    tvView.showToast("网络初始化中，正在重试播放：" + track.name);
                    main.postDelayed(() -> {
                        if (!destroyed && gen == playbackGeneration) {
                            startPlayingQueueIndex(idx, forcedPlatform, resumePosMs);
                        }
                    }, 3_500L);
                    return;
                }
                if (queue.size() > 1 && consecutiveSkipErrors < Math.min(5, queue.size() - 1)) {
                    consecutiveSkipErrors++;
                    tvView.showToast("无法播放「" + track.name + "」，自动切换下一首");
                    main.postDelayed(() -> {
                        if (!destroyed && gen == playbackGeneration) onNextTrack();
                    }, 600L);
                    return;
                }
                consecutiveSkipErrors = 0;
                tvView.showToast("播放失败：" + message);
            }
        });

        client.fetchLyrics(track, new MultiPlatformClient.Callback<Models.LyricBundle>() {
            @Override
            public void onSuccess(Models.LyricBundle value) {
                if (destroyed) return;
                tvView.setLyrics(track.id, value);
                if (value != null && !value.isEmpty()) {
                    Models.ChorusInfo fallbackChorus = LyricEngine.detectChorusFromLyrics(value.lines, track.durationMs);
                    if (fallbackChorus != null) {
                        tvView.setChorusInfo(track.id, fallbackChorus, false);
                    }
                }
            }

            @Override
            public void onError(String message) {
                if (!destroyed) {
                    tvView.setLyrics(track.id, new Models.LyricBundle(new ArrayList<>(), "暂无歌词"));
                }
            }
        });

        client.fetchChorusInfo(track, new MultiPlatformClient.Callback<Models.ChorusInfo>() {
            @Override
            public void onSuccess(Models.ChorusInfo value) {
                if (destroyed || value == null) return;
                tvView.setChorusInfo(track.id, value, true);
            }

            @Override
            public void onError(String message) {
            }
        });

        client.fetchHotComments(track, new MultiPlatformClient.Callback<List<Models.CommentItem>>() {
            @Override
            public void onSuccess(List<Models.CommentItem> value) {
                if (destroyed || gen != playbackGeneration) return;
                tvView.setComments(value);
            }

            @Override
            public void onError(String message) {
            }
        });
    }

    @Override
    public void onTogglePlayPause() {
        if (audio.currentTrack() == null) {
            if (!queue.isEmpty()) startPlayingQueueIndex(Math.max(0, queueIndex), null, 0);
            else onStartPersonalFm();
            return;
        }
        audio.toggle();
        tvView.invalidate();
    }

    @Override
    public void onPrevTrack() {
        if (queue.isEmpty()) return;
        startPlayingQueueIndex((queueIndex - 1 + queue.size()) % queue.size(), null, 0);
    }

    @Override
    public void onNextTrack() {
        if (queue.isEmpty()) return;
        int next;
        if (playMode == Models.PlayMode.SHUFFLE && queue.size() > 1) {
            next = random.nextInt(queue.size());
            if (next == queueIndex) next = (queueIndex + 1) % queue.size();
        } else {
            next = (queueIndex + 1) % queue.size();
        }
        startPlayingQueueIndex(next, null, 0);
    }

    @Override
    public void onSeekBy(long deltaMs) {
        audio.seekBy(deltaMs);
        tvView.invalidate();
    }

    @Override
    public void onSeekTo(long positionMs) {
        audio.seekTo(positionMs);
        tvView.invalidate();
    }

    @Override
    public void onToggleLikeCurrent() {
        Models.Track cur = audio.currentTrack();
        if (cur == null) return;
        boolean nowLiked = client.toggleLiked(cur);
        tvView.showToast(nowLiked ? "已加入我喜欢的音乐" : "已取消喜欢");
        tvView.invalidate();
        client.syncCloudLike(cur, nowLiked, new MultiPlatformClient.Callback<String>() {
            @Override
            public void onSuccess(String msg) {
                if (!destroyed && msg != null && !msg.isEmpty()) {
                    tvView.showToast(msg);
                }
            }

            @Override
            public void onError(String message) {
                if (!destroyed) {
                    tvView.showToast((nowLiked ? "已本地收藏" : "已本地取消") + "（云端同步失败：" + message + "）");
                }
            }
        });
    }

    @Override
    public void onTogglePlayMode() {
        playMode = playMode.next();
        tvView.setQueueState(queue, queueIndex, playMode);
        persistPlaybackState(false);
        tvView.showToast("播放模式：" + playMode.label);
    }

    @Override
    public void onRequestSourcePicker() {
        Models.Track cur = audio.currentTrack();
        if (cur == null) {
            tvView.showToast("当前没有正在播放的歌曲");
            return;
        }
        tvView.showSourcePickerLoading();
        client.probeAllSources(cur, new MultiPlatformClient.Callback<List<Models.ResolvedStream>>() {
            @Override
            public void onSuccess(List<Models.ResolvedStream> value) {
                if (!destroyed) tvView.setProbedSources(value);
            }

            @Override
            public void onError(String message) {
                if (!destroyed) tvView.setProbedSources(new ArrayList<>());
            }
        });
    }

    @Override
    public void onSelectStreamOverride(Models.ResolvedStream stream) {
        Models.Track cur = audio.currentTrack();
        if (cur == null || stream == null) return;
        audio.play(cur, stream, audio.position());
        tvView.showToast("已切换至 " + stream.sourceLabel + " · " + stream.qualityLabel);
        tvView.invalidate();
    }

    // ---- Multi-Platform QR Login Polling (NetEase + QQ Music + Qishui Music) ----

    @Override
    public void onRequestLoginChannel(Models.LoginChannel channel) {
        loginGeneration++;
        if (qishuiSession != null && channel != Models.LoginChannel.QISHUI) {
            qishuiSession.destroy();
        }
        tvView.showLoginModal(channel);
        boolean already;
        if (channel == Models.LoginChannel.NETEASE) already = neteaseLoggedIn;
        else if (channel == Models.LoginChannel.QISHUI) already = qishuiLoggedIn;
        else if (channel == Models.LoginChannel.KUGOU) already = kugouLoggedIn;
        else if (channel == Models.LoginChannel.KUWO) already = kuwoLoggedIn;
        else already = qqLoggedIn;
        if (already) return;
        if (channel == Models.LoginChannel.KUWO) return;

        int gen = loginGeneration;
        if (channel == Models.LoginChannel.QISHUI) {
            qishuiSession.startFreshQr(new QishuiPassportSession.QrCallback() {
                @Override
                public void onQrReady(Models.QrLogin qr, boolean bdmsSigned) {
                    if (destroyed || gen != loginGeneration) {
                        if (qishuiSession != null) qishuiSession.destroy();
                        return;
                    }
                    String hint = bdmsSigned
                        ? "请使用手机汽水音乐 App 扫码登录（安全签名已就绪）"
                        : "请使用手机汽水音乐 App 扫码登录";
                    tvView.setLoginQr(channel, qr.bitmap, hint);
                    pollQishuiQr(qr, gen, 1);
                }

                @Override
                public void onError(String message) {
                    if (!destroyed && gen == loginGeneration) {
                        tvView.setLoginQr(channel, null, "汽水二维码加载失败：" + message + "（按确认重试）");
                    }
                }
            });
            return;
        }

        client.createQrForChannel(channel, new MultiPlatformClient.Callback<Models.QrLogin>() {
            @Override
            public void onSuccess(Models.QrLogin value) {
                if (destroyed || gen != loginGeneration) return;
                tvView.setLoginQr(channel, value.bitmap, channel.hint);
                pollQrLogin(value, gen, 1);
            }

            @Override
            public void onError(String message) {
                if (!destroyed && gen == loginGeneration) {
                    tvView.setLoginQr(channel, null, "二维码加载失败：" + message + "（按确认重试）");
                }
            }
        });
    }

    private void pollQishuiQr(Models.QrLogin qr, int gen, int attempt) {
        main.postDelayed(() -> {
            if (destroyed || gen != loginGeneration || qishuiSession == null) return;
            qishuiSession.pollQr(qr, new QishuiPassportSession.PollCallback() {
                @Override
                public void onPollResult(int code, String statusMessage, String harvestedCookie) {
                    if (destroyed || gen != loginGeneration) return;
                    if (code == 803) {
                        tvView.updateLoginPollStatus(Models.LoginChannel.QISHUI, 802, "汽水扫码确认成功！正在同步账号与歌单...", attempt);
                        client.verifyAndSaveQishuiSession(harvestedCookie, new MultiPlatformClient.Callback<Models.LoginState>() {
                            @Override
                            public void onSuccess(Models.LoginState value) {
                                if (destroyed) return;
                                qishuiLoggedIn = value.loggedIn || client.isQishuiLoggedIn();
                                qishuiNickname = value.nickname.isEmpty() ? client.getQishuiNickname() : value.nickname;
                                syncAccountStatesToView();
                                tvView.onLoginSuccessAndCloseModal(Models.LoginChannel.QISHUI, qishuiNickname);
                                if (qishuiSession != null) qishuiSession.destroy();
                                refreshQishuiUserPlaylists();
                            }

                            @Override
                            public void onError(String message) {
                                if (destroyed) return;
                                if (client.isQishuiLoggedIn()) {
                                    qishuiLoggedIn = true;
                                    qishuiNickname = client.getQishuiNickname();
                                    syncAccountStatesToView();
                                    tvView.onLoginSuccessAndCloseModal(Models.LoginChannel.QISHUI, qishuiNickname);
                                    if (qishuiSession != null) qishuiSession.destroy();
                                    refreshQishuiUserPlaylists();
                                } else {
                                    tvView.setLoginQr(Models.LoginChannel.QISHUI, null, "汽水登录校验失败：" + message);
                                }
                            }
                        });
                    } else if (code == 800) {
                        tvView.setLoginQr(Models.LoginChannel.QISHUI, null, statusMessage);
                        if (qishuiSession != null) qishuiSession.destroy();
                    } else {
                        tvView.updateLoginPollStatus(Models.LoginChannel.QISHUI, code, statusMessage, attempt);
                        pollQishuiQr(qr, gen, attempt + 1);
                    }
                }

                @Override
                public void onError(String message) {
                    if (destroyed || gen != loginGeneration) return;
                    tvView.updateLoginPollStatus(Models.LoginChannel.QISHUI, 801, "网络重试中：" + message, attempt);
                    pollQishuiQr(qr, gen, attempt + 1);
                }
            });
        }, 2500L);
    }

    private void pollQrLogin(Models.QrLogin qr, int gen, int attempt) {
        long delayMs = (qr.channel == Models.LoginChannel.QQ_MUSIC_WX) ? 1000L : 2000L;
        main.postDelayed(() -> {
            if (destroyed || gen != loginGeneration) return;
            client.checkQrForChannel(qr, new MultiPlatformClient.Callback<Models.LoginState>() {
                @Override
                public void onSuccess(Models.LoginState value) {
                    if (destroyed || gen != loginGeneration) return;
                    if (value.loggedIn || value.code == 803) {
                        if (qr.channel == Models.LoginChannel.NETEASE) {
                            neteaseLoggedIn = true;
                            neteaseUserId = value.userId;
                            neteaseNickname = value.nickname.isEmpty() ? "网易云用户" : value.nickname;
                            syncAccountStatesToView();
                            tvView.onLoginSuccessAndCloseModal(qr.channel, neteaseNickname);
                            if (!neteaseUserId.isEmpty()) refreshNeteaseUserPlaylists();
                        } else if (qr.channel == Models.LoginChannel.KUGOU) {
                            kugouLoggedIn = true;
                            kugouNickname = value.nickname.isEmpty() ? client.getKugouNickname() : value.nickname;
                            syncAccountStatesToView();
                            tvView.onLoginSuccessAndCloseModal(qr.channel, kugouNickname);
                        } else {
                            qqLoggedIn = true;
                            qqNickname = value.nickname.isEmpty() ? client.getQqNickname() : value.nickname;
                            syncAccountStatesToView();
                            tvView.onLoginSuccessAndCloseModal(qr.channel, qqNickname);
                            refreshQqUserPlaylists();
                        }
                    } else if (value.code == 800) {
                        tvView.setLoginQr(qr.channel, null, value.message);
                    } else {
                        tvView.updateLoginPollStatus(qr.channel, value.code, value.message, attempt);
                        pollQrLogin(qr, gen, attempt + 1);
                    }
                }

                @Override
                public void onError(String message) {
                    if (destroyed || gen != loginGeneration) return;
                    tvView.updateLoginPollStatus(qr.channel, 801, "网络重试中：" + message, attempt);
                    pollQrLogin(qr, gen, attempt + 1);
                }
            });
        }, delayMs);
    }

    @Override
    public void onCancelLoginPolling() {
        loginGeneration++;
        if (qishuiSession != null) qishuiSession.destroy();
    }

    @Override
    public void onLogoutChannel(Models.LoginChannel channel) {
        loginGeneration++;
        if (channel == Models.LoginChannel.NETEASE) {
            client.logoutNetease();
            neteaseLoggedIn = false;
            neteaseUserId = "";
            neteaseNickname = "";
            tvView.setUserPlaylists(new ArrayList<>());
            tvView.showToast("已退出网易云账号");
        } else if (channel == Models.LoginChannel.QISHUI) {
            if (qishuiSession != null) qishuiSession.destroy();
            client.logoutQishui();
            qishuiLoggedIn = false;
            qishuiNickname = "";
            tvView.setQishuiUserPlaylists(new ArrayList<>());
            tvView.showToast("已退出汽水音乐账号");
        } else if (channel == Models.LoginChannel.KUGOU) {
            client.logoutKugou();
            kugouLoggedIn = false;
            kugouNickname = "";
            tvView.showToast("已退出酷狗音乐账号");
        } else if (channel == Models.LoginChannel.KUWO) {
            client.logoutKuwo();
            kuwoLoggedIn = false;
            kuwoNickname = "";
            tvView.showToast("已退出酷我音乐账号");
        } else {
            client.logoutQq();
            qqLoggedIn = false;
            qqNickname = "";
            cachedQqPlaylists = new ArrayList<>();
            tvView.setQqUserPlaylists(new ArrayList<>());
            tvView.showToast("已退出 QQ 音乐账号");
        }
        syncAccountStatesToView();
    }

    @Override
    public void onRefreshUserPlaylists() {
        if (neteaseLoggedIn && !neteaseUserId.isEmpty()) refreshNeteaseUserPlaylists();
        if (qqLoggedIn) refreshQqUserPlaylists();
        if (qishuiLoggedIn) refreshQishuiUserPlaylists();
    }

    private void refreshNeteaseUserPlaylists() {
        client.fetchUserPlaylists(neteaseUserId, new MultiPlatformClient.Callback<List<Models.Playlist>>() {
            @Override
            public void onSuccess(List<Models.Playlist> value) {
                if (destroyed) return;
                tvView.setUserPlaylists(value);
                prefetchPlaylistCovers(value);
            }

            @Override
            public void onError(String message) {
            }
        });
    }

    private void refreshQqUserPlaylists() {
        client.fetchQqUserPlaylists(new MultiPlatformClient.Callback<List<Models.Playlist>>() {
            @Override
            public void onSuccess(List<Models.Playlist> value) {
                if (destroyed) return;
                cachedQqPlaylists = value == null ? new ArrayList<>() : new ArrayList<>(value);
                tvView.setQqUserPlaylists(cachedQqPlaylists);
                prefetchPlaylistCovers(cachedQqPlaylists);
            }

            @Override
            public void onError(String message) {
            }
        });
    }

    private void refreshQishuiUserPlaylists() {
        client.fetchQishuiUserPlaylists(new MultiPlatformClient.Callback<List<Models.Playlist>>() {
            @Override
            public void onSuccess(List<Models.Playlist> value) {
                if (destroyed) return;
                tvView.setQishuiUserPlaylists(value);
                prefetchPlaylistCovers(value);
            }

            @Override
            public void onError(String message) {
            }
        });
    }

    @Override
    public void onPickLocalAudio() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("audio/*");
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            startActivityForResult(intent, PICK_LOCAL_AUDIO);
        } catch (Exception e) {
            tvView.showToast("系统文件选择器不可用，请使用手机扫码无线传歌！");
        }
    }

    @Override
    public void onCycleSourceMode() {
        Models.SourceMode next = client.getSourceMode().next();
        client.setSourceMode(next);
        tvView.showToast("音源优选模式：" + next.label);
        tvView.invalidate();
    }

    @Override
    public void onCycleStartupPage() {
        Models.StartupPage next = client.getStartupPage().next();
        client.setStartupPage(next);
        tvView.showToast("启动默认界面：" + next.label);
        tvView.invalidate();
    }

    @Override
    public void onToggleBootAutoStart() {
        boolean next = !client.isBootAutoStartEnabled();
        client.setBootAutoStartEnabled(next);
        tvView.showToast("开机自启动：" + (next ? "已开启（开机自动打开并续播）" : "已关闭"));
        tvView.invalidate();
    }

    @Override
    public void onCycleQuality() {
        Models.QualityTier next = client.getPreferredQuality().next();
        client.setPreferredQuality(next);
        tvView.showToast("期望音质已设为：" + next.label);
        tvView.invalidate();
    }

    @Override
    public void onToggleAmll() {
        boolean next = !client.isAmllEnabled();
        client.setAmllEnabled(next);
        tvView.showToast("AMLL 逐字歌词优选：" + (next ? "已开启" : "已关闭"));
        tvView.invalidate();
    }

    private void fetchFreshHomeDiscovery(boolean userInitiated) {
        if (userInitiated) {
            homeRetryCount = 0;
            tvView.setHomeDiscoverySettled(false);
            tvView.setStatusBanner("正在为你换一批三平台精选歌单...");
            tvView.showToast("正在刷新三平台推荐歌单...");
        }
        client.fetchHomeDiscovery(new MultiPlatformClient.Callback<Models.HomeData>() {
            @Override
            public void onSuccess(Models.HomeData value) {
                if (destroyed) return;
                tvView.setHomeData(value);
                tvView.setStatusBanner("三平台精选已更新 · QQ音乐 / 网易云 / 汽水音乐");
                if (userInitiated) {
                    tvView.showToast("已换一批新鲜三平台推荐歌单");
                }
                prefetchPlaylistCovers(value.recommendedPlaylists);
                prefetchPlaylistCovers(value.qqRecommendedPlaylists);
                prefetchPlaylistCovers(value.qishuiRecommendedPlaylists);
                prefetchPlaylistCovers(value.toplists);
                prefetchTrackCovers(value.newSongs);
                if (value.newSongs.isEmpty() && !userInitiated && homeRetryCount < 2) {
                    homeRetryCount++;
                    main.postDelayed(() -> {
                        if (!destroyed) fetchFreshHomeDiscovery(false);
                    }, 4_500L * homeRetryCount);
                } else {
                    tvView.setHomeDiscoverySettled(true);
                }
            }

            @Override
            public void onError(String message) {
                if (destroyed) return;
                if (!userInitiated && homeRetryCount < 2) {
                    homeRetryCount++;
                    main.postDelayed(() -> {
                        if (!destroyed) fetchFreshHomeDiscovery(false);
                    }, 4_500L * homeRetryCount);
                    return;
                }
                tvView.setHomeDiscoverySettled(true);
                tvView.setStatusBanner("离线模式 · 可播放本地音乐或手机传歌");
                if (userInitiated) tvView.showToast("刷新歌单失败，请检查网络连接");
            }
        });
    }

    @Override
    public void onRefreshHomeDiscovery() {
        fetchFreshHomeDiscovery(true);
    }

    @Override
    public void onRequestCustomSourceInput() {
        tvView.openApiManagerModal();
    }

    @Override
    public void onSelectCustomSourceSlot(int slotIdx) {
        client.setActiveCustomSourceSlot(slotIdx);
        String cur = client.getCustomSourceSlots()[Math.max(0, Math.min(3, slotIdx))];
        tvView.showToast(cur.isEmpty() ? ("已切换到播放源槽位 " + (slotIdx + 1) + "（未配置）") : ("已启用播放源槽位 " + (slotIdx + 1)));
        tvView.invalidate();
    }

    @Override
    public void onEditCustomSourceSlot(int slotIdx) {
        int safe = Math.max(0, Math.min(3, slotIdx));
        String existing = client.getCustomSourceSlots()[safe];
        String prefill = existing.startsWith("builtin://") ? "" : existing;
        showTextInputDialog(
            "配置播放源槽位 " + (safe + 1) + "（留空恢复内置歌源）",
            "可输入自建 API 模板如 https://api.example/song?name={name}&artist={artist}，留空恢复默认内置引擎",
            prefill,
            url -> {
                client.setCustomSourceSlotUrl(safe, url);
                String latest = client.getCustomSourceSlots()[safe];
                tvView.showToast(url.trim().isEmpty()
                    ? ("已恢复内置歌源：" + MultiPlatformClient.getCustomSourceSlotTitle(safe, latest))
                    : ("已保存并启用自定义槽位 " + (safe + 1)));
                tvView.invalidate();
            }
        );
    }

    @Override
    public void onTestCustomSourceSlot(int slotIdx) {
        int safe = Math.max(0, Math.min(3, slotIdx));
        String url = client.getCustomSourceSlots()[safe];
        if (url.isEmpty()) {
            tvView.setApiTestStatus("槽位 " + (safe + 1) + " 尚未配置 API 地址");
            return;
        }
        tvView.setApiTestStatus("正在测试槽位 " + (safe + 1) + " 连通性...");
        client.testCustomSourceUrl(url, new MultiPlatformClient.Callback<String>() {
            @Override
            public void onSuccess(String value) {
                if (!destroyed) tvView.setApiTestStatus("槽位 " + (safe + 1) + "：" + value);
            }

            @Override
            public void onError(String message) {
                if (!destroyed) tvView.setApiTestStatus("槽位 " + (safe + 1) + " 测试失败：" + message);
            }
        });
    }

    @Override
    public void onRequestKuwoCookieInput() {
        showTextInputDialog(
            "导入酷我音乐账号 Cookie",
            "粘贴酷我网页端 Cookie（含 userid=...; websid=...）",
            client.getKuwoCookie(),
            ck -> onRemoteKuwoCookie(ck)
        );
    }

    @Override
    public void onRequestExit() {
        long now = SystemClock.uptimeMillis();
        if (now - lastExitPressAt < 2200L) finish();
        else {
            lastExitPressAt = now;
            tvView.showToast("再按一次返回键退出 Coda TV");
        }
    }

    // ---- AudioEngine.Listener ----

    @Override
    public void onPlaybackChanged() {
        if (!destroyed) {
            if (audio != null && audio.isPlaying()) {
                consecutiveSkipErrors = 0;
            }
            syncMediaSessionState();
            tvView.invalidate();
        }
    }

    @Override
    public void onPlaybackEnded() {
        if (destroyed || queue.isEmpty()) return;
        flushScrobbleForActiveTrack();
        if (playMode == Models.PlayMode.SINGLE) {
            audio.seekTo(0);
            if (!audio.isPlaying()) audio.toggle();
            return;
        }
        onNextTrack();
    }

    @Override
    public void onPlaybackError(String message) {
        if (destroyed) return;
        Models.Track cur = audio.currentTrack();
        Models.ResolvedStream stream = audio.currentStream();
        if (cur != null && !cur.isLocal() && stream != null && stream.sourcePlatform != Models.Platform.BILIBILI
            && client.getSourceMode() == Models.SourceMode.AUTO) {
            tvView.showToast("当前线路异常，正在自动换源重试...");
            startPlayingQueueIndex(queueIndex, Models.Platform.BILIBILI, audio.position());
            return;
        }
        if (queue.size() > 1 && consecutiveSkipErrors < Math.min(5, queue.size() - 1)) {
            consecutiveSkipErrors++;
            int gen = playbackGeneration;
            tvView.showToast("播放异常，自动切换下一首...");
            main.postDelayed(() -> {
                if (!destroyed && gen == playbackGeneration) onNextTrack();
            }, 600L);
            return;
        }
        consecutiveSkipErrors = 0;
        tvView.showToast("播放出错：" + message);
    }

    // ---- LanCompanionServer.Listener ----

    @Override
    public void onRemoteSearch(String query) {
        if (destroyed) return;
        tvView.openSearchWithQuery(query);
        onExecuteSearch(query, null);
    }

    @Override
    public void onRemoteCommand(String action) {
        if (destroyed) return;
        if ("toggle".equals(action)) onTogglePlayPause();
        else if ("prev".equals(action)) onPrevTrack();
        else if ("next".equals(action)) onNextTrack();
        else if ("fullscreen".equals(action)) tvView.setFullscreenNowPlaying(!tvView.isFullscreenNowPlaying());
    }

    @Override
    public void onRemoteCustomSource(String url) {
        if (destroyed) return;
        client.setCustomSourceUrl(url);
        tvView.showToast(url.isEmpty() ? "手机已清空自定义音源" : "手机已配置自定义音源");
        tvView.invalidate();
    }

    @Override
    public void onRemoteNeteaseCookie(String rawCookie) {
        if (destroyed) return;
        client.setNeteaseCookieManual(rawCookie);
        tvView.showToast("正在验证手机发送的网易云凭证...");
        client.fetchLoginStatus(new MultiPlatformClient.Callback<Models.LoginState>() {
            @Override
            public void onSuccess(Models.LoginState value) {
                if (destroyed) return;
                neteaseLoggedIn = value.loggedIn;
                neteaseUserId = value.userId;
                neteaseNickname = value.nickname;
                syncAccountStatesToView();
                if (neteaseLoggedIn) {
                    tvView.onLoginSuccessAndCloseModal(Models.LoginChannel.NETEASE, neteaseNickname);
                    if (!neteaseUserId.isEmpty()) refreshNeteaseUserPlaylists();
                } else {
                    tvView.showToast("Cookie 无效或已过期");
                }
            }

            @Override
            public void onError(String message) {
                if (!destroyed) tvView.showToast("验证失败：" + message);
            }
        });
    }

    @Override
    public void onRemoteQishuiCookie(String rawCookie) {
        if (destroyed) return;
        client.setQishuiCookieManual(rawCookie);
        if (!client.isQishuiLoggedIn()) {
            qishuiLoggedIn = false;
            qishuiNickname = "";
            tvView.setQishuiUserPlaylists(new ArrayList<>());
            syncAccountStatesToView();
            tvView.showToast("未识别到有效的汽水 sessionid");
            return;
        }
        tvView.showToast("正在验证手机发送的汽水音乐凭证...");
        client.fetchQishuiLoginStatus(new MultiPlatformClient.Callback<Models.LoginState>() {
            @Override
            public void onSuccess(Models.LoginState value) {
                if (destroyed) return;
                qishuiLoggedIn = value.loggedIn;
                qishuiNickname = value.nickname;
                syncAccountStatesToView();
                if (qishuiLoggedIn) {
                    if (qishuiSession != null) qishuiSession.destroy();
                    tvView.onLoginSuccessAndCloseModal(Models.LoginChannel.QISHUI, qishuiNickname);
                    refreshQishuiUserPlaylists();
                } else {
                    tvView.showToast("汽水 Cookie 无效或已过期");
                }
            }

            @Override
            public void onError(String message) {
                if (!destroyed) tvView.showToast("汽水验证失败：" + message);
            }
        });
    }

    @Override
    public void onRemoteKuwoCookie(String rawCookie) {
        if (destroyed) return;
        String clean = rawCookie == null ? "" : rawCookie.trim();
        if (clean.isEmpty()) {
            client.logoutKuwo();
            kuwoLoggedIn = false;
            kuwoNickname = "";
            syncAccountStatesToView();
            tvView.showToast("已清空酷我音乐登录凭证");
            return;
        }
        client.setKuwoCookieManual(clean, "酷我音乐用户");
        kuwoLoggedIn = true;
        kuwoNickname = client.getKuwoNickname();
        syncAccountStatesToView();
        tvView.onLoginSuccessAndCloseModal(Models.LoginChannel.KUWO, kuwoNickname);
    }

    @Override
    public void onRemoteKugouToken(String rawToken) {
        if (destroyed) return;
        String clean = rawToken == null ? "" : rawToken.trim();
        if (clean.isEmpty()) {
            client.logoutKugou();
            kugouLoggedIn = false;
            kugouNickname = "";
            syncAccountStatesToView();
            tvView.showToast("已清空酷狗音乐登录凭证");
            return;
        }
        String uid = "";
        String token = clean;
        if (clean.contains(":")) {
            int idx = clean.indexOf(':');
            uid = clean.substring(0, idx).trim();
            token = clean.substring(idx + 1).trim();
        }
        client.saveKugouSession(uid, token, uid.isEmpty() ? "酷狗音乐用户" : ("酷狗 " + uid));
        kugouLoggedIn = true;
        kugouNickname = client.getKugouNickname();
        syncAccountStatesToView();
        tvView.onLoginSuccessAndCloseModal(Models.LoginChannel.KUGOU, kugouNickname);
    }

    @Override
    public void onRemoteUploadedTrack(Models.Track track) {
        if (destroyed || track == null) return;
        client.addLocalTrack(track);
        tvView.showToast("收到手机传歌：" + track.name);
        onPlayTrack(client.getLocalTracks(), 0);
    }

    @Override
    public String getNowPlayingSummary() {
        Models.Track t = audio.currentTrack();
        return t == null ? "未在播放" : (t.name + " - " + t.artist);
    }

    @Override
    public String getCustomSourceUrl() {
        return client == null ? "" : client.getCustomSourceUrl();
    }

    // ---- In-App OTA Update ----

    @Override
    public void onCheckForUpdates(boolean userInitiated) {
        if (updateDownloading) {
            if (userInitiated && latestUpdateInfo != null) {
                tvView.setUpdateAvailable(latestUpdateInfo, true);
            }
            return;
        }
        if (userInitiated) {
            tvView.setUpdateChecking(true);
            tvView.showToast("正在检查新版本...");
        }
        int curCode = AppUpdater.getCurrentVersionCode(this);
        updatePool.execute(() -> {
            AppUpdater.UpdateInfo info = appUpdater.checkLatestUpdate();
            main.post(() -> {
                if (destroyed) return;
                tvView.setUpdateChecking(false);
                if (info == null) {
                    if (userInitiated) {
                        tvView.showToast("检查更新失败，请确认投影仪网络畅通");
                    }
                    return;
                }
                if (info.versionCode > curCode) {
                    latestUpdateInfo = info;
                    String expectedName = "Coda-TV-C3-" + info.versionName.replaceAll("[^0-9A-Za-z._-]", "_") + ".apk";
                    boolean alreadyReady = downloadedUpdateApk != null
                        && downloadedUpdateApk.exists()
                        && expectedName.equals(downloadedUpdateApk.getName());
                    tvView.setUpdateProgress(false, alreadyReady ? downloadedUpdateApk.length() : 0L,
                        info.sizeBytes, 0L, alreadyReady ? "安装包已就绪" : "", alreadyReady);
                    tvView.setUpdateAvailable(info, userInitiated);
                    if (!userInitiated) {
                        tvView.showToast("发现最新版本 v" + info.versionName + "，前往「音源与设置」一键更新");
                    }
                } else {
                    latestUpdateInfo = null;
                    tvView.setUpdateAvailable(null, false);
                    if (userInitiated) {
                        tvView.showToast("当前已是最新版本 v" + AppUpdater.getCurrentVersionName(this));
                    }
                }
            });
        });
    }

    @Override
    public void onStartUpdateDownload() {
        if (latestUpdateInfo == null) {
            onCheckForUpdates(true);
            return;
        }
        String expectedName = "Coda-TV-C3-" + latestUpdateInfo.versionName.replaceAll("[^0-9A-Za-z._-]", "_") + ".apk";
        if (downloadedUpdateApk != null && downloadedUpdateApk.exists()
            && expectedName.equals(downloadedUpdateApk.getName())) {
            triggerApkInstall(downloadedUpdateApk);
            return;
        }
        if (updateDownloading) return;
        updateDownloading = true;
        updateCancelFlag = new AtomicBoolean(false);
        AppUpdater.UpdateInfo target = latestUpdateInfo;
        AtomicBoolean flag = updateCancelFlag;
        tvView.setUpdateProgress(true, 0L, target.sizeBytes, 0L, "正在连接加速下载节点...", false);
        updatePool.execute(() -> {
            try {
                File apk = appUpdater.downloadUpdate(this, target, (dl, total, speed, node) -> main.post(() -> {
                    if (!destroyed && updateDownloading) {
                        tvView.setUpdateProgress(true, dl, total, speed, node, false);
                    }
                }), flag);
                main.post(() -> {
                    updateDownloading = false;
                    if (destroyed) return;
                    downloadedUpdateApk = apk;
                    tvView.setUpdateProgress(false, apk.length(), apk.length(), 0L, "校验通过，正在启动安装...", true);
                    triggerApkInstall(apk);
                });
            } catch (InterruptedException ie) {
                main.post(() -> {
                    updateDownloading = false;
                    if (destroyed) return;
                    tvView.setUpdateProgress(false, 0L, target.sizeBytes, 0L, "已取消下载", false);
                    tvView.showToast("已取消更新下载");
                });
            } catch (Exception e) {
                main.post(() -> {
                    updateDownloading = false;
                    if (destroyed) return;
                    String msg = e.getMessage() == null ? "网络异常" : e.getMessage();
                    tvView.setUpdateProgress(false, 0L, target.sizeBytes, 0L, "下载失败：" + msg, false);
                    tvView.showToast("下载更新失败：" + msg);
                });
            }
        });
    }

    @Override
    public void onCancelUpdateDownload() {
        updateCancelFlag.set(true);
    }

    private void triggerApkInstall(File apk) {
        try {
            boolean launched = AppUpdater.installApk(this, apk);
            if (!launched) {
                waitingInstallPermission = true;
                tvView.showToast("请在系统设置开启「允许安装未知应用」，返回后自动继续安装");
            } else {
                waitingInstallPermission = false;
            }
        } catch (Exception e) {
            tvView.showToast("拉起系统安装器失败：" + (e.getMessage() == null ? "请重试" : e.getMessage()));
        }
    }

    // ---- Activity Results & Fixed System IME Dialog ----

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_VOICE_SEARCH && resultCode == RESULT_OK && data != null) {
            ArrayList<String> results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (results != null && !results.isEmpty()) {
                String spoken = results.get(0);
                if (spoken != null && !spoken.trim().isEmpty()) {
                    executeVoiceSearch(spoken.trim(), true);
                }
            }
            return;
        }
        if (requestCode == PICK_LOCAL_AUDIO && resultCode == RESULT_OK && data != null) {
            List<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                    Uri u = data.getClipData().getItemAt(i).getUri();
                    if (u != null) uris.add(u);
                }
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            if (!uris.isEmpty()) importLocalUris(uris);
        }
    }

    private void importLocalUris(List<Uri> uris) {
        ioPool.execute(() -> {
            int imported = 0;
            for (Uri uri : uris) {
                try {
                    getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) {
                }
                Models.Track track = readLocalTrackMetadata(uri);
                if (track != null) {
                    client.addLocalTrack(track);
                    imported++;
                }
            }
            int finalImported = imported;
            main.post(() -> {
                if (destroyed) return;
                if (finalImported > 0) {
                    tvView.showToast("成功导入 " + finalImported + " 首本地音乐");
                    onPlayTrack(client.getLocalTracks(), 0);
                } else {
                    tvView.showToast("未识别到可播放的音频文件");
                }
            });
        });
    }

    private Models.Track readLocalTrackMetadata(Uri uri) {
        String displayName = "本地音乐";
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.trim().isEmpty()) displayName = n.trim();
            }
        } catch (Exception ignored) {
        }
        String title = displayName.replaceFirst("\\.[^.]+$", "");
        String artist = "本地音乐";
        String album = "投影仪本地库";
        long dur = 0;
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(this, uri);
            String t = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            String a = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            String al = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            String d = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (t != null && !t.trim().isEmpty()) title = t.trim();
            if (a != null && !a.trim().isEmpty()) artist = a.trim();
            if (al != null && !al.trim().isEmpty()) album = al.trim();
            if (d != null) dur = Long.parseLong(d.trim());
        } catch (Exception ignored) {
        } finally {
            try {
                mmr.release();
            } catch (Exception ignored) {
            }
        }
        return Models.Track.local(String.valueOf(uri.toString().hashCode()), title, artist, album, dur, uri);
    }

    private interface TextSubmit {
        void onSubmit(String text);
    }

    private void showTextInputDialog(String title, String hint, String initial, TextSubmit onSubmit) {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setFocusable(true);
        input.setFocusableInTouchMode(true);
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(Color.rgb(142, 152, 170));
        input.setHint(hint);
        input.setText(initial == null ? "" : initial);
        input.setSelection(input.getText().length());
        input.setTextSize(19);
        input.setPadding(24, 14, 24, 14);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT);

        FrameLayout box = new FrameLayout(this);
        box.setPadding(36, 12, 36, 4);
        box.addView(input, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 78, Gravity.CENTER
        ));

        AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setView(box)
            .setNegativeButton("取消", null)
            .setPositiveButton("确定", (d, w) -> onSubmit.onSubmit(input.getText().toString().trim()))
            .create();

        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                onSubmit.onSubmit(input.getText().toString().trim());
                dialog.dismiss();
                return true;
            }
            return false;
        });
        dialog.setOnShowListener(i -> {
            Window win = dialog.getWindow();
            if (win != null) {
                win.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
                win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            }
            input.requestFocus();
            main.postDelayed(() -> {
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_FORCED);
            }, 180);
        });
        dialog.setOnDismissListener(i -> {
            hideSystemUi();
            tvView.requestFocus();
        });
        dialog.show();
    }

    private void hideSystemUi() {
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        );
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (qishuiSession != null && qishuiSession.isVerifyModalVisible()) {
            if (qishuiSession.handleVerifyKeyEvent(event)) {
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingVoiceOrSearchIntent(intent);
    }

    private void initMediaSession() {
        try {
            mediaSession = new MediaSession(this, "CodaTvMediaSession");
            mediaSession.setFlags(
                MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS
            );
            mediaSession.setCallback(new MediaSession.Callback() {
                @Override
                public void onPlay() {
                    if (destroyed) return;
                    if (audio.currentTrack() == null) {
                        if (!queue.isEmpty()) startPlayingQueueIndex(Math.max(0, queueIndex), null, 0);
                        else onStartPersonalFm();
                    } else if (!audio.isPlaying()) {
                        audio.toggle();
                    }
                    syncMediaSessionState();
                }

                @Override
                public void onPause() {
                    if (destroyed) return;
                    audio.pause();
                    syncMediaSessionState();
                }

                @Override
                public void onSkipToNext() {
                    if (!destroyed) onNextTrack();
                }

                @Override
                public void onSkipToPrevious() {
                    if (!destroyed) onPrevTrack();
                }

                @Override
                public void onSeekTo(long pos) {
                    if (!destroyed) {
                        audio.seekTo(pos);
                        syncMediaSessionState();
                    }
                }

                @Override
                public void onPlayFromSearch(String query, Bundle extras) {
                    if (destroyed) return;
                    String q = extractQueryFromBundle(query, extras);
                    if (!q.isEmpty()) {
                        executeVoiceSearch(q, true);
                    } else if (audio.currentTrack() == null) {
                        onStartPersonalFm();
                    } else if (!audio.isPlaying()) {
                        audio.toggle();
                    }
                }
            });
            mediaSession.setActive(true);
            syncMediaSessionState();
        } catch (Exception ignored) {
        }
    }

    private void syncMediaSessionState() {
        if (mediaSession == null || audio == null) return;
        try {
            long actions = PlaybackState.ACTION_PLAY
                | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_PLAY_PAUSE
                | PlaybackState.ACTION_SKIP_TO_NEXT
                | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                | PlaybackState.ACTION_SEEK_TO
                | PlaybackState.ACTION_PLAY_FROM_SEARCH;
            int state = audio.isPlaying()
                ? PlaybackState.STATE_PLAYING
                : (audio.isBuffering() ? PlaybackState.STATE_BUFFERING
                    : (audio.currentTrack() != null ? PlaybackState.STATE_PAUSED : PlaybackState.STATE_STOPPED));
            mediaSession.setPlaybackState(new PlaybackState.Builder()
                .setActions(actions)
                .setState(state, audio.position(), audio.isPlaying() ? 1.0f : 0f)
                .build());
            Models.Track cur = audio.currentTrack();
            if (cur != null) {
                mediaSession.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, cur.name)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, cur.artist)
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, cur.album)
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, audio.duration())
                    .build());
            }
        } catch (Exception ignored) {
        }
    }

    private static boolean hasVoiceOrSearchIntent(Intent intent) {
        if (intent == null || intent.getAction() == null) return false;
        String action = intent.getAction();
        return MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH.equals(action)
            || Intent.ACTION_SEARCH.equals(action)
            || "com.google.android.gms.actions.SEARCH_ACTION".equals(action);
    }

    private static String extractQueryFromBundle(String rawQuery, Bundle extras) {
        String q = rawQuery == null ? "" : rawQuery.trim();
        if (!q.isEmpty()) return q;
        if (extras == null) return "";
        String sq = extras.getString(SearchManager.QUERY);
        if (sq != null && !sq.trim().isEmpty()) return sq.trim();
        String title = extras.getString(MediaStore.EXTRA_MEDIA_TITLE);
        String artist = extras.getString(MediaStore.EXTRA_MEDIA_ARTIST);
        String album = extras.getString(MediaStore.EXTRA_MEDIA_ALBUM);
        StringBuilder sb = new StringBuilder();
        if (artist != null && !artist.trim().isEmpty()) sb.append(artist.trim());
        if (title != null && !title.trim().isEmpty()) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(title.trim());
        } else if (album != null && !album.trim().isEmpty()) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(album.trim());
        }
        if (sb.length() > 0) return sb.toString();
        String generic = extras.getString("query");
        return generic == null ? "" : generic.trim();
    }

    private void handleIncomingVoiceOrSearchIntent(Intent intent) {
        if (!hasVoiceOrSearchIntent(intent)) return;
        String action = intent.getAction();
        boolean autoPlay = MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH.equals(action);
        String q = extractQueryFromBundle(intent.getStringExtra(SearchManager.QUERY), intent.getExtras());
        if (q.isEmpty()) {
            if (autoPlay) {
                if (audio.currentTrack() == null) onStartPersonalFm();
                else if (!audio.isPlaying()) audio.toggle();
            }
            return;
        }
        executeVoiceSearch(q, autoPlay);
    }

    private void executeVoiceSearch(String query, boolean autoPlay) {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) return;
        tvView.openSearchWithQuery(q);
        tvView.setSearchState(q, true, null);
        tvView.showToast((autoPlay ? "语音点歌：「" : "语音搜索：「") + q + "」");
        client.searchAggregate(q, null, new MultiPlatformClient.Callback<List<Models.Track>>() {
            @Override
            public void onSuccess(List<Models.Track> value) {
                if (destroyed) return;
                tvView.setSearchState(q, false, value);
                prefetchTrackCovers(value);
                if (autoPlay && value != null && !value.isEmpty()) {
                    onPlayTrack(value, 0);
                } else {
                    tvView.showToast(value == null || value.isEmpty()
                        ? ("未找到「" + q + "」相关歌曲")
                        : ("找到 " + value.size() + " 首相关歌曲"));
                }
            }

            @Override
            public void onError(String message) {
                if (!destroyed) {
                    tvView.setSearchState(q, false, new ArrayList<>());
                    tvView.showToast("语音搜索失败：" + message);
                }
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUi();
        if (tvView != null) tvView.requestFocus();
        if (waitingInstallPermission && downloadedUpdateApk != null && downloadedUpdateApk.exists()) {
            waitingInstallPermission = false;
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O
                || getPackageManager().canRequestPackageInstalls()) {
                main.postDelayed(() -> {
                    if (!destroyed && downloadedUpdateApk != null && downloadedUpdateApk.exists()) {
                        triggerApkInstall(downloadedUpdateApk);
                    }
                }, 300L);
            }
        }
    }

    @Override
    protected void onPause() {
        persistPlaybackState(true);
        super.onPause();
    }

    @Override
    protected void onStop() {
        persistPlaybackState(true);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        persistPlaybackState(true);
        flushScrobbleForActiveTrack();
        destroyed = true;
        main.removeCallbacks(periodicStateSaver);
        main.removeCallbacks(listeningStatsTicker);
        loginGeneration++;
        if (qishuiSession != null) qishuiSession.destroy();
        if (lanServer != null) lanServer.stop();
        if (mediaSession != null) {
            mediaSession.setActive(false);
            mediaSession.release();
            mediaSession = null;
        }
        if (audio != null) audio.release();
        if (client != null) client.shutdown();
        updateCancelFlag.set(true);
        updatePool.shutdownNow();
        ioPool.shutdownNow();
        super.onDestroy();
    }
}
