package com.coda.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import android.util.LruCache;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.ConnectionPool;
import okhttp3.Dispatcher;
import okhttp3.FormBody;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

final class MultiPlatformClient {
    interface Callback<T> {
        void onSuccess(T value);
        void onError(String message);
    }

    private static final String PREFS = "coda_tv_prefs";
    private static final String KEY_NETEASE_COOKIE = "netease_cookie";
    private static final String KEY_QQ_UIN = "qq_uin";
    private static final String KEY_QQ_MUSICKEY = "qq_musickey";
    private static final String KEY_QQ_NICKNAME = "qq_nickname";
    private static final String KEY_QISHUI_COOKIE = "qishui_cookie";
    private static final String KEY_QISHUI_UID = "qishui_uid";
    private static final String KEY_QISHUI_NICKNAME = "qishui_nickname";
    private static final String KEY_QISHUI_VIP = "qishui_vip";
    private static final String KEY_QISHUI_DID = "qishui_did";
    private static final String KEY_QISHUI_IID = "qishui_iid";
    private static final String KEY_QISHUI_PORTRAIT = "qishui_portrait";
    private static final String KEY_KUGOU_TOKEN = "kugou_token";
    private static final String KEY_KUGOU_UID = "kugou_uid";
    private static final String KEY_KUGOU_NICK = "kugou_nick";
    private static final String KEY_KUWO_COOKIE = "kuwo_cookie";
    private static final String KEY_KUWO_NICK = "kuwo_nick";
    private static final String KEY_CUSTOM_API_SLOTS = "custom_api_slots_v1";
    private static final String KEY_CUSTOM_API_ACTIVE = "custom_api_active_slot";
    private static final String KEY_PARTICLE_ENABLED = "particle_enabled";
    private static final String KEY_PARTICLE_DENSITY = "particle_density"; // 0=90, 1=150(default), 2=220
    private static final String KEY_PARTICLE_MIST = "particle_mist";       // 0=0%, 1=30%, 2=50%(default), 3=80%
    private static final String KEY_PARTICLE_SPEED = "particle_speed";     // 0=0.7x, 1=1.0x(default), 2=1.4x
    private static final String KEY_AUTO_LOCK_ENABLED = "auto_lock_enabled";
    private static final String KEY_AUTO_LOCK_SEC = "auto_lock_idle_sec"; // 30, 60, 120(default), 180, 300, 600
    private static final String KEY_LOCK_BURN_IN_ORBIT = "lock_burn_in_orbit";
    private static final String KEY_QISHUI_FEED_MODE = "qishui_feed_mode_v1";
    private static final String KEY_ACCOUNT_TASTE_ARTISTS = "account_taste_artists_v1";
    private static final String KEY_ACCOUNT_LIKED_TRACKS = "account_liked_tracks_v1";
    private static final String KUGOU_WEB_SALT = "NVPh5oo715z5DIWAeQlhMDsWXXQV4hwt";
    private static final String KEY_SOURCE_MODE = "source_mode";
    private static final String KEY_STARTUP_PAGE = "startup_page";
    private static final String KEY_BOOT_AUTO_START = "boot_auto_start";
    private static final String KEY_QUALITY = "quality_tier";
    private static final String KEY_AMLL_ENABLED = "amll_enabled";
    private static final String KEY_CUSTOM_SOURCE_URL = "custom_source_url";
    private static final String KEY_LIKED_TRACKS = "liked_tracks_json";
    private static final String KEY_RECENT_TRACKS = "recent_tracks_json";
    private static final String KEY_LOCAL_TRACKS = "local_tracks_json";
    private static final String KEY_LAST_PLAYBACK_STATE = "last_playback_state_json";
    private static final String KEY_CACHE_HOME = "cache_home_v16_json";
    private static final String KEY_CACHE_NCM_PL = "cache_ncm_pl_v16_json";
    private static final String KEY_CACHE_QQ_PL = "cache_qq_pl_v16_json";
    private static final String KEY_CACHE_QS_PL = "cache_qs_pl_v16_json";
    private static final String KEY_LISTENING_STATS = "listening_stats_v17_json";

    private static final String NETEASE = "https://music.163.com";
    private static final String NETEASE_API = NETEASE + "/api";
    private static final String NETEASE_INTERFACE = "https://interface.music.163.com/api";
    private static final String NETEASE_INTERFACE3 = "https://interface3.music.163.com/api";
    private static final String QQ_MUSICU = "https://u.y.qq.com/cgi-bin/musicu.fcg";
    private static final String UA_BROWSER = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    private static final String QISHUI_MOBILE_UA = "com.luna.music/8986 (Linux; U; Android 14; zh_CN; Pixel 8; Build/UQ1A.240205.002)";
    private static final String QISHUI_PC_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) SodaMusic/3.2.1 Chrome/136.0.7103.59 Electron/36.4.0 Safari/537.36";
    private static final MediaType JSON_MEDIA = MediaType.parse("application/json; charset=utf-8");

    private static final Set<String> COOKIE_ATTRS = new HashSet<>(Arrays.asList(
        "path", "domain", "expires", "max-age", "samesite", "secure", "httponly", "priority", "version", "comment"
    ));

    private static final String[] AMLL_BASES = new String[]{
        "https://cdn.jsdelivr.net/gh/amll-dev/amll-ttml-db@main/"
    };

    private static final Pattern PTUICB_PATTERN = Pattern.compile("ptuiCB\\((.*)\\)");
    private static final Pattern WX_UUID_PATTERN = Pattern.compile("/connect/qrcode/([a-zA-Z0-9_-]+)");
    private static final Pattern WX_ERRCODE_PATTERN = Pattern.compile("wx_errcode\\s*=\\s*(\\d+)");
    private static final Pattern WX_CODE_PATTERN = Pattern.compile("wx_code\\s*=\\s*'([^']*)'");
    private static final Pattern QQ_ALBUM_MID_PATTERN = Pattern.compile("T002R\\d+x\\d+M000([A-Za-z0-9]+)\\.");

    private final SharedPreferences prefs;
    private final File coverCacheDir;
    private final Handler main = new Handler(Looper.getMainLooper());
    // 3 strictly isolated thread pools:
    //  1) executor (API top-level)  2) subExecutor (parallel child futures -> ZERO self-deadlock!)
    //  3) imageExecutor (dedicated cover downloads & disk decode -> NEVER blocks APIs!)
    private final ExecutorService executor = Executors.newFixedThreadPool(8);
    private final ExecutorService subExecutor = Executors.newCachedThreadPool();
    private final ExecutorService imageExecutor = Executors.newFixedThreadPool(8);

    private final OkHttpClient http;
    private final OkHttpClient imageHttp;
    private final OkHttpClient noRedirectHttp = new OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build();
    private final OkHttpClient shortPollHttp = new OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build();

    private final LruCache<String, Bitmap> imageCache = new LruCache<String, Bitmap>(28 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private final ConcurrentHashMap<String, List<Callback<Bitmap>>> inFlightBitmaps = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> failedBitmapUntil = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CachedTracks> playlistTracksCache = new ConcurrentHashMap<>();

    private final Map<String, String> ncmIdMatchCache = Collections.synchronizedMap(new LinkedHashMap<>());
    private final ConcurrentHashMap<String, Models.LyricBundle> qishuiLyricsCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Models.ChorusInfo> qishuiChorusCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Models.ChorusInfo> chorusCache = new ConcurrentHashMap<>();

    private static final class CachedTracks {
        final List<Models.Track> tracks;
        final long savedAtMs;

        CachedTracks(List<Models.Track> tracks, long savedAtMs) {
            this.tracks = tracks;
            this.savedAtMs = savedAtMs;
        }
    }

    MultiPlatformClient(Context context) {
        Context app = context.getApplicationContext();
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        coverCacheDir = new File(app.getCacheDir(), "coda_covers_v16");
        if (!coverCacheDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            coverCacheDir.mkdirs();
        }

        Dispatcher apiDisp = new Dispatcher();
        apiDisp.setMaxRequests(48);
        apiDisp.setMaxRequestsPerHost(12);
        http = new OkHttpClient.Builder()
            .dispatcher(apiDisp)
            .connectionPool(new ConnectionPool(16, 2, TimeUnit.MINUTES))
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build();

        Dispatcher imgDisp = new Dispatcher();
        imgDisp.setMaxRequests(48);
        imgDisp.setMaxRequestsPerHost(16);
        imageHttp = new OkHttpClient.Builder()
            .dispatcher(imgDisp)
            .connectionPool(new ConnectionPool(24, 2, TimeUnit.MINUTES))
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build();

        pruneCoverCacheAsync();
    }

    // ---- Instant Local Cache Hydration for Home & User Playlists ----

    Models.HomeData loadCachedHomeData() {
        try {
            String raw = prefs.getString(KEY_CACHE_HOME, "");
            if (raw == null || raw.isEmpty()) return null;
            return Models.HomeData.fromJson(new JSONObject(raw));
        } catch (Exception ignored) {
            return null;
        }
    }

    private void saveCachedHomeData(Models.HomeData data) {
        if (data == null) return;
        try {
            prefs.edit().putString(KEY_CACHE_HOME, data.toJson().toString()).apply();
        } catch (Exception ignored) {
        }
    }

    List<Models.Playlist> loadCachedNeteasePlaylists() {
        return loadCachedPlaylistList(KEY_CACHE_NCM_PL);
    }

    List<Models.Playlist> loadCachedQqPlaylists() {
        return loadCachedPlaylistList(KEY_CACHE_QQ_PL);
    }

    List<Models.Playlist> loadCachedQishuiPlaylists() {
        return loadCachedPlaylistList(KEY_CACHE_QS_PL);
    }

    private List<Models.Playlist> loadCachedPlaylistList(String key) {
        try {
            String raw = prefs.getString(key, "");
            if (raw == null || raw.isEmpty()) return Collections.emptyList();
            return Models.HomeData.playlistsFromJson(new JSONArray(raw));
        } catch (Exception ignored) {
            return Collections.emptyList();
        }
    }

    private void saveCachedPlaylistList(String key, List<Models.Playlist> list) {
        if (list == null) return;
        try {
            prefs.edit().putString(key, Models.HomeData.playlistsToJson(list).toString()).apply();
        } catch (Exception ignored) {
        }
    }

    // ---- Preferences & Settings ----

    Models.SourceMode getSourceMode() {
        return Models.SourceMode.fromId(prefs.getString(KEY_SOURCE_MODE, Models.SourceMode.AUTO.id));
    }

    void setSourceMode(Models.SourceMode mode) {
        prefs.edit().putString(KEY_SOURCE_MODE, mode.id).apply();
    }

    Models.StartupPage getStartupPage() {
        return Models.StartupPage.fromId(prefs.getString(KEY_STARTUP_PAGE, Models.StartupPage.HOME.id));
    }

    void setStartupPage(Models.StartupPage page) {
        prefs.edit().putString(KEY_STARTUP_PAGE, page.id).apply();
    }

    static boolean isBootAutoStartEnabled(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_BOOT_AUTO_START, false);
    }

    boolean isBootAutoStartEnabled() {
        return prefs.getBoolean(KEY_BOOT_AUTO_START, false);
    }

    void setBootAutoStartEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_BOOT_AUTO_START, enabled).apply();
    }

    Models.QualityTier getPreferredQuality() {
        return Models.QualityTier.fromId(prefs.getString(KEY_QUALITY, Models.QualityTier.HIGH.id));
    }

    void setPreferredQuality(Models.QualityTier tier) {
        prefs.edit().putString(KEY_QUALITY, tier.id).apply();
    }

    boolean isAmllEnabled() {
        return prefs.getBoolean(KEY_AMLL_ENABLED, true);
    }

    void setAmllEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_AMLL_ENABLED, enabled).apply();
    }

    boolean isBottomParticlesEnabled() {
        return prefs.getBoolean(KEY_PARTICLE_ENABLED, true);
    }

    void setBottomParticlesEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_PARTICLE_ENABLED, enabled).apply();
    }

    int getParticleDensityLevel() {
        return Math.max(0, Math.min(2, prefs.getInt(KEY_PARTICLE_DENSITY, 1)));
    }

    void setParticleDensityLevel(int level) {
        prefs.edit().putInt(KEY_PARTICLE_DENSITY, Math.max(0, Math.min(2, level))).apply();
    }

    int getParticleMistLevel() {
        return Math.max(0, Math.min(3, prefs.getInt(KEY_PARTICLE_MIST, 2)));
    }

    void setParticleMistLevel(int level) {
        prefs.edit().putInt(KEY_PARTICLE_MIST, Math.max(0, Math.min(3, level))).apply();
    }

    int getParticleSpeedLevel() {
        return Math.max(0, Math.min(2, prefs.getInt(KEY_PARTICLE_SPEED, 1)));
    }

    void setParticleSpeedLevel(int level) {
        prefs.edit().putInt(KEY_PARTICLE_SPEED, Math.max(0, Math.min(2, level))).apply();
    }

    String getParticleSummaryText() {
        if (!isBottomParticlesEnabled()) return "已关闭";
        String[] dLabels = {"轻柔", "适中", "繁星"};
        String[] mLabels = {"无雾", "30%雾", "50%雾", "80%雾"};
        return dLabels[getParticleDensityLevel()] + " · " + mLabels[getParticleMistLevel()];
    }

    private static final int[] AUTO_LOCK_DURATIONS = {30, 60, 120, 180, 300, 600};

    boolean isAutoLockEnabled() {
        if (!prefs.contains(KEY_AUTO_LOCK_ENABLED)) {
            return prefs.getInt(KEY_AUTO_LOCK_SEC, 120) > 0;
        }
        return prefs.getBoolean(KEY_AUTO_LOCK_ENABLED, true);
    }

    void setAutoLockEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_LOCK_ENABLED, enabled).apply();
    }

    Models.QishuiFeedMode getQishuiFeedMode() {
        return Models.QishuiFeedMode.fromId(prefs.getString(KEY_QISHUI_FEED_MODE, Models.QishuiFeedMode.DEFAULT.id));
    }

    void setQishuiFeedMode(Models.QishuiFeedMode mode) {
        Models.QishuiFeedMode safe = mode == null ? Models.QishuiFeedMode.DEFAULT : mode;
        prefs.edit().putString(KEY_QISHUI_FEED_MODE, safe.id).apply();
    }

    void recordAccountTasteSeeds(List<Models.Track> tracks) {
        if (tracks == null || tracks.isEmpty()) return;
        Map<String, Integer> freq = new LinkedHashMap<>();
        int cap = Math.min(80, tracks.size());
        for (int i = 0; i < cap; i++) {
            Models.Track t = tracks.get(i);
            String a = primaryArtistOf(t == null ? "" : t.artist);
            if (isValidArtistSeed(a)) {
                Integer c = freq.get(a);
                freq.put(a, (c == null ? 0 : c) + 1);
            }
        }
        if (freq.isEmpty()) return;
        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(freq.entrySet());
        Collections.sort(sorted, (a, b) -> Integer.compare(b.getValue(), a.getValue()));
        JSONArray arr = new JSONArray();
        for (int i = 0; i < Math.min(18, sorted.size()); i++) {
            arr.put(sorted.get(i).getKey());
        }
        JSONArray trackArr = new JSONArray();
        for (int i = 0; i < Math.min(40, tracks.size()); i++) {
            Models.Track t = tracks.get(i);
            if (t != null) trackArr.put(t.toJson());
        }
        prefs.edit()
            .putString(KEY_ACCOUNT_TASTE_ARTISTS, arr.toString())
            .putString(KEY_ACCOUNT_LIKED_TRACKS, trackArr.toString())
            .apply();
    }

    private List<Models.Track> loadAccountLikedSampleTracks() {
        List<Models.Track> out = new ArrayList<>();
        String raw = prefs.getString(KEY_ACCOUNT_LIKED_TRACKS, "");
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj != null) out.add(Models.Track.fromJson(obj));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private List<String> loadAccountTasteSeeds() {
        List<String> out = new ArrayList<>();
        String raw = prefs.getString(KEY_ACCOUNT_TASTE_ARTISTS, "");
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "").trim();
                if (isValidArtistSeed(s)) out.add(s);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    int getAutoLockDurationSec() {
        int val = prefs.getInt(KEY_AUTO_LOCK_SEC, 120);
        for (int opt : AUTO_LOCK_DURATIONS) {
            if (val == opt) return val;
        }
        return 120;
    }

    int stepAutoLockDurationSec(int dir) {
        int cur = getAutoLockDurationSec();
        int idx = 2; // default 120s
        for (int i = 0; i < AUTO_LOCK_DURATIONS.length; i++) {
            if (AUTO_LOCK_DURATIONS[i] == cur) {
                idx = i;
                break;
            }
        }
        int nextIdx = (idx + dir + AUTO_LOCK_DURATIONS.length) % AUTO_LOCK_DURATIONS.length;
        int next = AUTO_LOCK_DURATIONS[nextIdx];
        prefs.edit().putInt(KEY_AUTO_LOCK_SEC, next).apply();
        return next;
    }

    int getAutoLockIdleSec() {
        return isAutoLockEnabled() ? getAutoLockDurationSec() : 0;
    }

    boolean isLockBurnInOrbitEnabled() {
        return prefs.getBoolean(KEY_LOCK_BURN_IN_ORBIT, true);
    }

    void setLockBurnInOrbitEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_LOCK_BURN_IN_ORBIT, enabled).apply();
    }

    String getAutoLockDurationLabel() {
        int sec = getAutoLockDurationSec();
        if (sec < 60) return sec + " 秒";
        int mins = sec / 60;
        return mins == 2 ? "2 分钟（默认）" : (mins + " 分钟");
    }

    String getAutoLockLabel() {
        if (!isAutoLockEnabled()) return "已关闭（仅手动进入）";
        int sec = getAutoLockDurationSec();
        if (sec < 60) return "已开启 · " + sec + " 秒无操作进入";
        return "已开启 · " + (sec / 60) + " 分钟无操作进入";
    }

    private static final String[] BUILTIN_API_SLOTS = new String[]{
        "builtin://bilibili",
        "builtin://kuwo",
        "builtin://netease",
        "builtin://qq"
    };

    String getCustomSourceUrl() {
        int active = getActiveCustomSourceSlot();
        String[] slots = getCustomSourceSlots();
        if (active >= 0 && active < slots.length && !slots[active].isEmpty()) {
            return slots[active];
        }
        return BUILTIN_API_SLOTS[0];
    }

    void setCustomSourceUrl(String url) {
        int active = getActiveCustomSourceSlot();
        setCustomSourceSlotUrl(active, url);
    }

    int getActiveCustomSourceSlot() {
        int idx = prefs.getInt(KEY_CUSTOM_API_ACTIVE, 0);
        return Math.max(0, Math.min(3, idx));
    }

    void setActiveCustomSourceSlot(int idx) {
        int safe = Math.max(0, Math.min(3, idx));
        String[] slots = getCustomSourceSlots();
        prefs.edit()
            .putInt(KEY_CUSTOM_API_ACTIVE, safe)
            .putString(KEY_CUSTOM_SOURCE_URL, slots[safe])
            .apply();
    }

    String[] getCustomSourceSlots() {
        String[] out = new String[]{
            BUILTIN_API_SLOTS[0],
            BUILTIN_API_SLOTS[1],
            BUILTIN_API_SLOTS[2],
            BUILTIN_API_SLOTS[3]
        };
        String raw = prefs.getString(KEY_CUSTOM_API_SLOTS, "");
        if (raw != null && raw.startsWith("[")) {
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < Math.min(4, arr.length()); i++) {
                    String s = arr.optString(i, "").trim();
                    if (!s.isEmpty()) out[i] = s;
                }
            } catch (Exception ignored) {
            }
        }
        String legacy = prefs.getString(KEY_CUSTOM_SOURCE_URL, "").trim();
        if (!legacy.isEmpty() && !legacy.startsWith("builtin://") && out[0].startsWith("builtin://")) {
            out[0] = legacy;
        }
        return out;
    }

    void setCustomSourceSlotUrl(int idx, String url) {
        int safe = Math.max(0, Math.min(3, idx));
        String clean = url == null ? "" : url.trim();
        // Clearing a slot restores its ready-to-use built-in audio resolver preset!
        if (clean.isEmpty()) clean = BUILTIN_API_SLOTS[safe];
        String[] slots = getCustomSourceSlots();
        slots[safe] = clean;
        JSONArray arr = new JSONArray();
        for (String s : slots) arr.put(s);
        prefs.edit()
            .putString(KEY_CUSTOM_API_SLOTS, arr.toString())
            .putInt(KEY_CUSTOM_API_ACTIVE, safe)
            .putString(KEY_CUSTOM_SOURCE_URL, clean)
            .apply();
    }

    static String getCustomSourceSlotTitle(int idx, String value) {
        if ("builtin://bilibili".equals(value)) return "内置歌源 1 · B站高音质原唱引擎";
        if ("builtin://kuwo".equals(value)) return "内置歌源 2 · 酷我全网曲库引擎";
        if ("builtin://netease".equals(value)) return "内置歌源 3 · 网易云高品音频引擎";
        if ("builtin://qq".equals(value)) return "内置歌源 4 · QQ 音乐高品音频引擎";
        return "自定义 API 槽位 " + (idx + 1);
    }

    static String getCustomSourceSlotDesc(String value) {
        if ("builtin://bilibili".equals(value)) return "内置直连 · 时长精准校验原唱 HQ M4A（按 OK 可替换为自建 HTTP API）";
        if ("builtin://kuwo".equals(value)) return "内置直连 · 严格原唱匹配完整 MP3 / FLAC 音频流（按 OK 可自定义）";
        if ("builtin://netease".equals(value)) return "内置直连 · 网易云官方 320K / 无损解析引擎（按 OK 可自定义）";
        if ("builtin://qq".equals(value)) return "内置直连 · QQ 音乐官方高品/无损解析引擎（按 OK 可自定义）";
        return value == null ? "" : value;
    }

    String getCustomSourceSummary() {
        int active = getActiveCustomSourceSlot();
        String[] slots = getCustomSourceSlots();
        String cur = slots[active];
        if ("builtin://bilibili".equals(cur)) return "内置 4 源就绪 · 当前：B站高音质原唱";
        if ("builtin://kuwo".equals(cur)) return "内置 4 源就绪 · 当前：酷我全网曲库";
        if ("builtin://netease".equals(cur)) return "内置 4 源就绪 · 当前：网易云高品";
        if ("builtin://qq".equals(cur)) return "内置 4 源就绪 · 当前：QQ 音乐高品";
        return "槽位 " + (active + 1) + " · " + cur;
    }

    void testCustomSourceUrl(String templateUrl, Callback<String> cb) {
        run(cb, () -> {
            String tpl = templateUrl == null ? "" : templateUrl.trim();
            if (tpl.isEmpty()) throw new IOException("当前槽位未配置 API 地址");
            long t0 = System.currentTimeMillis();
            if (tpl.startsWith("builtin://")) {
                Models.Track probeTrack = new Models.Track(
                    "netease:186016", Models.Platform.NETEASE, "186016",
                    "晴天", "周杰伦", "叶惠美", "", 269000L, 0, "", null
                );
                Models.ResolvedStream stream = resolveSingleSlot(tpl, probeTrack);
                if (stream == null && ("builtin://netease".equals(tpl) || "builtin://qq".equals(tpl))) {
                    // Fallback public free track probe when user hasn't signed into VIP yet
                    Models.Track freeProbe = new Models.Track(
                        "netease:1330348068", Models.Platform.NETEASE, "1330348068",
                        "起风了", "买辣椒也用券", "起风了", "", 325000L, 0, "", null
                    );
                    stream = resolveSingleSlot(tpl, freeProbe);
                }
                long ms = Math.max(1L, System.currentTimeMillis() - t0);
                if (stream != null && !stream.url.isEmpty()) {
                    return "连通成功 (" + ms + "ms) · " + stream.sourceLabel + " " + stream.qualityLabel + " 可用";
                }
                if ("builtin://qq".equals(tpl) && !isQqLoggedIn()) {
                    return "引擎就绪 (" + ms + "ms) · 扫码登录 QQ 音乐后解锁高品音质";
                }
                if ("builtin://netease".equals(tpl) && !neteaseCookie().contains("MUSIC_U=")) {
                    return "引擎就绪 (" + ms + "ms) · 扫码登录网易云后解锁会员高品音质";
                }
                return "引擎已响应 (" + ms + "ms) · 当前网络暂未返回试测音轨";
            }

            String url = tpl
                .replace("{name}", URLEncoder.encode("晴天", "UTF-8"))
                .replace("{artist}", URLEncoder.encode("周杰伦", "UTF-8"))
                .replace("{id}", "186016")
                .replace("{source}", "netease")
                .replace("{quality}", URLEncoder.encode(getPreferredQuality().id, "UTF-8"));
            String body = getText(url, null).trim();
            long ms = Math.max(1L, System.currentTimeMillis() - t0);
            String resolved = extractAudioUrlFromResponse(body);
            if (resolved.startsWith("http")) {
                return "连通成功 (" + ms + "ms) · 已返回有效音频链接";
            }
            return "接口已响应 (" + ms + "ms)，但未解析到 http 音频链接";
        });
    }

    private String extractAudioUrlFromResponse(String body) {
        if (body == null || body.isEmpty()) return "";
        if (body.startsWith("http://") || body.startsWith("https://")) return body;
        if (body.startsWith("{")) {
            try {
                JSONObject json = new JSONObject(body);
                String u = optCleanString(json, "url");
                if (u.startsWith("http")) return u;
                JSONObject dataObj = json.optJSONObject("data");
                if (dataObj != null) {
                    u = optCleanString(dataObj, "url");
                    if (u.startsWith("http")) return u;
                }
                JSONArray dataArr = json.optJSONArray("data");
                if (dataArr != null && dataArr.length() > 0 && dataArr.optJSONObject(0) != null) {
                    u = optCleanString(dataArr.optJSONObject(0), "url");
                    if (u.startsWith("http")) return u;
                }
            } catch (Exception ignored) {
            }
        }
        return "";
    }

    // ---- KuGou & KuWo Account Storage ----

    boolean isKugouLoggedIn() {
        return !prefs.getString(KEY_KUGOU_TOKEN, "").trim().isEmpty();
    }

    String getKugouNickname() {
        String n = prefs.getString(KEY_KUGOU_NICK, "").trim();
        return n.isEmpty() ? (isKugouLoggedIn() ? "酷狗用户" : "") : n;
    }

    void saveKugouSession(String uid, String token, String nickname) {
        prefs.edit()
            .putString(KEY_KUGOU_UID, uid == null ? "" : uid.trim())
            .putString(KEY_KUGOU_TOKEN, token == null ? "" : token.trim())
            .putString(KEY_KUGOU_NICK, nickname == null || nickname.trim().isEmpty() ? "酷狗用户" : nickname.trim())
            .commit();
    }

    void logoutKugou() {
        prefs.edit().remove(KEY_KUGOU_UID).remove(KEY_KUGOU_TOKEN).remove(KEY_KUGOU_NICK).commit();
    }

    boolean isKuwoLoggedIn() {
        return !prefs.getString(KEY_KUWO_COOKIE, "").trim().isEmpty();
    }

    String getKuwoCookie() {
        return prefs.getString(KEY_KUWO_COOKIE, "").trim();
    }

    String getKuwoNickname() {
        String n = prefs.getString(KEY_KUWO_NICK, "").trim();
        return n.isEmpty() ? (isKuwoLoggedIn() ? "酷我用户" : "") : n;
    }

    void setKuwoCookieManual(String rawCookie, String nickname) {
        if (rawCookie == null || rawCookie.trim().isEmpty()) {
            logoutKuwo();
            return;
        }
        prefs.edit()
            .putString(KEY_KUWO_COOKIE, rawCookie.trim())
            .putString(KEY_KUWO_NICK, nickname == null || nickname.trim().isEmpty() ? "酷我用户" : nickname.trim())
            .commit();
    }

    void logoutKuwo() {
        prefs.edit().remove(KEY_KUWO_COOKIE).remove(KEY_KUWO_NICK).commit();
    }

    boolean isQqLoggedIn() {
        return !getQqUin().isEmpty() && !getQqMusicKey().isEmpty();
    }

    String getQqUin() {
        return prefs.getString(KEY_QQ_UIN, "").trim();
    }

    String getQqMusicKey() {
        return prefs.getString(KEY_QQ_MUSICKEY, "").trim();
    }

    String getQqNickname() {
        String n = prefs.getString(KEY_QQ_NICKNAME, "").trim();
        return n.isEmpty() ? (isQqLoggedIn() ? ("QQ " + getQqUin()) : "") : n;
    }

    void saveQqCredentials(String uin, String musickey, String nickname) {
        prefs.edit()
            .putString(KEY_QQ_UIN, uin == null ? "" : uin.trim())
            .putString(KEY_QQ_MUSICKEY, musickey == null ? "" : musickey.trim())
            .putString(KEY_QQ_NICKNAME, nickname == null ? "" : nickname.trim())
            .commit();
    }

    void logoutQq() {
        prefs.edit().remove(KEY_QQ_UIN).remove(KEY_QQ_MUSICKEY).remove(KEY_QQ_NICKNAME).remove(KEY_CACHE_QQ_PL).commit();
    }

    // ---- Qishui Music (汽水音乐) Account & Device Identity ----

    boolean isQishuiLoggedIn() {
        return QishuiPassportSession.hasQishuiSessionToken(getQishuiCookie());
    }

    String getQishuiCookie() {
        return prefs.getString(KEY_QISHUI_COOKIE, "").trim();
    }

    String getQishuiNickname() {
        String n = prefs.getString(KEY_QISHUI_NICKNAME, "").trim();
        boolean vip = prefs.getBoolean(KEY_QISHUI_VIP, false);
        if (n.isEmpty()) return isQishuiLoggedIn() ? "汽水音乐用户" : "";
        return vip ? (n + " · VIP") : n;
    }

    String getOrCreateQishuiDeviceId() {
        String v = prefs.getString(KEY_QISHUI_DID, "").trim();
        if (v.length() == 16) return v;
        String generated = randomDigits(16);
        prefs.edit().putString(KEY_QISHUI_DID, generated).commit();
        return generated;
    }

    String getOrCreateQishuiInstallId() {
        String v = prefs.getString(KEY_QISHUI_IID, "").trim();
        if (v.length() == 15) return v;
        String generated = randomDigits(15);
        prefs.edit().putString(KEY_QISHUI_IID, generated).commit();
        return generated;
    }

    String getOrCreateQishuiPortraitId() {
        String v = prefs.getString(KEY_QISHUI_PORTRAIT, "").trim();
        if (!v.isEmpty()) return v;
        String generated = java.util.UUID.randomUUID().toString() + ".login";
        prefs.edit().putString(KEY_QISHUI_PORTRAIT, generated).commit();
        return generated;
    }

    void saveQishuiCookie(String rawCookie) {
        Map<String, String> merged = new LinkedHashMap<>();
        addCleanCookiePairs(merged, rawCookie);
        if (merged.isEmpty()) return;
        prefs.edit().putString(KEY_QISHUI_COOKIE, formatCookieMap(merged)).commit();
    }

    void setQishuiCookieManual(String rawCookie) {
        if (rawCookie == null || rawCookie.trim().isEmpty()) {
            logoutQishui();
            return;
        }
        String trimmed = rawCookie.trim();
        if (!trimmed.contains("=")) trimmed = "sessionid_ss=" + trimmed + "; sessionid=" + trimmed;
        prefs.edit().remove(KEY_QISHUI_COOKIE).commit();
        saveQishuiCookie(trimmed);
    }

    void logoutQishui() {
        prefs.edit().remove(KEY_QISHUI_COOKIE).remove(KEY_QISHUI_UID).remove(KEY_QISHUI_NICKNAME).remove(KEY_QISHUI_VIP).remove(KEY_CACHE_QS_PL).commit();
    }

    String getQishuiUserId() {
        return prefs.getString(KEY_QISHUI_UID, "").trim();
    }

    private String qishuiMobileQuery() {
        return "aid=386088&app_name=luna&device_id=" + getOrCreateQishuiDeviceId()
            + "&iid=" + getOrCreateQishuiInstallId()
            + "&version_code=8986&channel=google_play&device_platform=android&device_type=Pixel%208&os_version=14";
    }

    private String qishuiPcQuery() {
        return "aid=386088&app_name=luna_pc&region=cn&geo_region=cn&os_region=cn&sim_region="
            + "&device_id=" + getOrCreateQishuiDeviceId()
            + "&cdid=&iid=" + getOrCreateQishuiInstallId()
            + "&version_name=3.3.0&version_code=30030000&channel=official&build_mode=master"
            + "&network_carrier=&ac=wifi&tz_name=Asia%2FShanghai&resolution=&device_platform=windows";
    }

    private Map<String, String> qishuiMobileHeaders(boolean withCookie) {
        Map<String, String> h = mapOf(
            "User-Agent", QISHUI_MOBILE_UA,
            "Accept", "application/json"
        );
        if (withCookie && isQishuiLoggedIn()) h.put("Cookie", getQishuiCookie());
        return h;
    }

    private Map<String, String> qishuiPcHeaders(boolean withCookie) {
        Map<String, String> h = mapOf(
            "User-Agent", QISHUI_PC_UA,
            "Referer", "https://api.qishui.com/",
            "Accept", "application/json",
            "x-luna-background-type", "foreground",
            "x-luna-is-background-req", "0",
            "x-luna-is-local-user", "1"
        );
        if (withCookie && isQishuiLoggedIn()) h.put("Cookie", getQishuiCookie());
        return h;
    }

    void verifyAndSaveQishuiSession(String rawCookie, Callback<Models.LoginState> cb) {
        if (rawCookie != null && !rawCookie.trim().isEmpty()) {
            saveQishuiCookie(rawCookie);
        }
        fetchQishuiLoginStatus(cb);
    }

    void fetchQishuiLoginStatus(Callback<Models.LoginState> cb) {
        if (!isQishuiLoggedIn()) {
            cb.onSuccess(new Models.LoginState(0, false, "", "", "", "未登录"));
            return;
        }
        run(cb, this::fetchQishuiLoginStatusSync);
    }

    private Models.LoginState fetchQishuiLoginStatusSync() throws Exception {
        String url = "https://api.qishui.com/luna/pc/me?" + qishuiPcQuery();
        JSONObject res = getJson(url, qishuiPcHeaders(true));
        int statusCode = res.optInt("status_code", 0);
        if (statusCode == 1000016) {
            logoutQishui();
            return new Models.LoginState(1000016, false, "", "", "", "汽水登录已失效");
        }
        JSONObject info = res.optJSONObject("my_info");
        if (info == null && res.optJSONObject("data") != null) {
            info = res.optJSONObject("data").optJSONObject("my_info");
        }
        String nick = info == null ? "" : optCleanString(info, "nickname");
        boolean isVip = info != null && (info.optBoolean("is_vip", false) || !optCleanString(info, "vip_stage").isEmpty());
        String uid = info == null ? "" : optCleanString(info, "id");
        if (uid.isEmpty() && info != null) uid = optCleanString(info, "user_id");
        if (uid.isEmpty() && info != null) uid = optCleanString(info, "douyin_id");
        SharedPreferences.Editor ed = prefs.edit();
        if (!nick.isEmpty()) ed.putString(KEY_QISHUI_NICKNAME, nick).putBoolean(KEY_QISHUI_VIP, isVip);
        if (!uid.isEmpty()) ed.putString(KEY_QISHUI_UID, uid);
        ed.commit();
        return new Models.LoginState(
            803, true, uid, getQishuiNickname(),
            info == null ? "" : optCleanString(info, "avatar_url"),
            "汽水音乐登录成功"
        );
    }

    void fetchQishuiUserPlaylists(Callback<List<Models.Playlist>> cb) {
        if (!isQishuiLoggedIn()) {
            cb.onSuccess(Collections.emptyList());
            return;
        }
        run(cb, () -> {
            // Run mobile own playlists & collected playlists in parallel on subExecutor!
            Future<List<Models.Playlist>> fOwn = subExecutor.submit(() -> {
                List<Models.Playlist> own = new ArrayList<>();
                Set<String> seen = new HashSet<>();
                String cursor = "0";
                Set<String> seenCursors = new HashSet<>();
                for (int page = 0; page < 2; page++) {
                    try {
                        String url = "https://api.qishui.com/luna/me/playlist?" + qishuiMobileQuery()
                            + "&cursor=" + URLEncoder.encode(cursor, "UTF-8") + "&count=50";
                        JSONObject res = getJson(url, qishuiMobileHeaders(true));
                        parseQishuiPlaylistArray(res.optJSONArray("playlists"), own, seen, "汽水自建歌单");
                        parseQishuiPlaylistArray(res.optJSONArray("my_playlists"), own, seen, "汽水自建歌单");
                        boolean hasMore = res.optBoolean("has_more", false);
                        String next = optCleanString(res, "next_cursor");
                        if (!hasMore || next.isEmpty() || next.equals(cursor) || !seenCursors.add(next)) break;
                        cursor = next;
                    } catch (Exception ignored) {
                        break;
                    }
                }
                return own;
            });

            Future<List<Models.Playlist>> fCol = subExecutor.submit(() -> {
                List<Models.Playlist> col = new ArrayList<>();
                Set<String> seen = new HashSet<>();
                try {
                    String cUrl = "https://api.qishui.com/luna/me/collection/mixed?" + qishuiMobileQuery()
                        + "&cursor=0&count=50";
                    JSONObject cRes = getJson(cUrl, qishuiMobileHeaders(true));
                    parseQishuiCollectionPlaylists(cRes, col, seen);
                } catch (Exception ignored) {
                }
                return col;
            });

            List<Models.Playlist> out = new ArrayList<>();
            Set<String> seenIds = new HashSet<>();
            for (Models.Playlist pl : safeFuture(fOwn, Collections.<Models.Playlist>emptyList(), 6)) {
                if (seenIds.add(pl.id)) out.add(pl);
            }
            for (Models.Playlist pl : safeFuture(fCol, Collections.<Models.Playlist>emptyList(), 6)) {
                if (seenIds.add(pl.id)) out.add(pl);
            }

            // Only hit PC fallback if mobile endpoints returned empty!
            if (out.isEmpty()) {
                try {
                    String uid = getQishuiUserId();
                    if (uid.isEmpty()) {
                        Models.LoginState st = fetchQishuiLoginStatusSync();
                        uid = st.userId;
                    }
                    if (!uid.isEmpty()) {
                        String url = "https://api.qishui.com/luna/pc/user/playlist?" + qishuiPcQuery()
                            + "&user_id=" + URLEncoder.encode(uid, "UTF-8") + "&cursor=&count=50";
                        JSONObject res = getJson(url, qishuiPcHeaders(true));
                        parseQishuiPlaylistArray(res.optJSONArray("playlists"), out, seenIds, "汽水个人歌单");
                    }
                } catch (Exception ignored) {
                }
            }

            if (!out.isEmpty()) saveCachedPlaylistList(KEY_CACHE_QS_PL, out);
            android.util.Log.i("CodaQishui", "fetchQishuiUserPlaylists loaded count=" + out.size());
            return out;
        });
    }

    private void parseQishuiPlaylistArray(
        JSONArray arr, List<Models.Playlist> out, Set<String> seenIds, String defaultSub
    ) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null) continue;
            addQishuiPlaylistObject(item, out, seenIds, defaultSub);
        }
    }

    private void parseQishuiCollectionPlaylists(JSONObject res, List<Models.Playlist> out, Set<String> seenIds) {
        if (res == null) return;
        parseQishuiPlaylistArray(res.optJSONArray("playlists"), out, seenIds, "汽水收藏歌单");
        JSONArray items = res.optJSONArray("items");
        if (items == null) items = res.optJSONArray("collection_items");
        if (items == null) items = res.optJSONArray("collected_playlists");
        if (items == null) return;
        for (int i = 0; i < items.length(); i++) {
            JSONObject entry = items.optJSONObject(i);
            if (entry == null) continue;
            JSONObject pl = entry.optJSONObject("playlist");
            if (pl == null && entry.optJSONObject("entity") != null) {
                JSONObject ent = entry.optJSONObject("entity");
                pl = ent.optJSONObject("playlist");
                if (pl == null && ent.optJSONObject("playlist_wrapper") != null) {
                    pl = ent.optJSONObject("playlist_wrapper").optJSONObject("playlist");
                }
            }
            if (pl == null && !optCleanString(entry, "title").isEmpty()) pl = entry;
            if (pl != null) addQishuiPlaylistObject(pl, out, seenIds, "汽水收藏歌单");
        }
    }

    private void addQishuiPlaylistObject(
        JSONObject item, List<Models.Playlist> out, Set<String> seenIds, String defaultSub
    ) {
        String id = optCleanString(item, "id");
        if (id.isEmpty()) id = optCleanString(item, "playlist_id");
        if (id.isEmpty() || !seenIds.add(id)) return;
        int type = item.optInt("type", 0);
        String title = optCleanString(item, "title");
        if (title.isEmpty()) title = optCleanString(item, "name");
        if (title.isEmpty()) title = (type == 1) ? "汽水 · 我喜欢的音乐" : "汽水歌单";
        String cover = extractQishuiCover(item.optJSONObject("url_cover"));
        if (cover.isEmpty()) cover = extractQishuiCover(item.optJSONObject("cover"));
        if (cover.isEmpty()) cover = optCleanString(item, "cover_url");
        int count = item.optInt("count_tracks", item.optInt("track_count", 0));
        String sub = (type == 1) ? "汽水红心喜爱" : defaultSub;
        out.add(new Models.Playlist(id, Models.Platform.QISHUI, title, sub, cover, count, 0, "user", null));
    }

    private List<Models.Track> fetchQishuiPlaylistTracksSync(String playlistId) throws Exception {
        List<Models.Track> out = new ArrayList<>();
        Set<String> seenTrackIds = new HashSet<>();

        // 1. Mobile /luna/playlist/detail (fast 1-2 pages = up to 200 tracks!)
        String cursor = "";
        Set<String> seenCursors = new HashSet<>();
        for (int page = 0; page < 2; page++) {
            try {
                String url = "https://api.qishui.com/luna/playlist/detail?" + qishuiMobileQuery()
                    + "&playlist_id=" + URLEncoder.encode(playlistId, "UTF-8")
                    + "&cursor=" + URLEncoder.encode(cursor, "UTF-8") + "&count=100";
                JSONObject res = getJson(url, qishuiMobileHeaders(true));
                int added = parseQishuiMediaResources(res, out, seenTrackIds);
                boolean hasMore = res.optBoolean("has_more", false);
                String next = optCleanString(res, "next_cursor");
                if (!hasMore || next.isEmpty() || next.equals(cursor) || !seenCursors.add(next) || (added == 0 && page > 0)) {
                    break;
                }
                cursor = next;
            } catch (Exception ignored) {
                break;
            }
        }

        // 2. PC fallback if mobile returned empty
        if (out.isEmpty()) {
            try {
                String url = "https://api.qishui.com/luna/pc/playlist/detail?" + qishuiPcQuery()
                    + "&playlist_id=" + URLEncoder.encode(playlistId, "UTF-8") + "&cursor=&count=100";
                JSONObject res = getJson(url, qishuiPcHeaders(true));
                parseQishuiMediaResources(res, out, seenTrackIds);
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    private int parseQishuiMediaResources(JSONObject res, List<Models.Track> out, Set<String> seenTrackIds) {
        if (res == null) return 0;
        JSONArray media = res.optJSONArray("media_resources");
        if (media == null) media = res.optJSONArray("items");
        if (media == null && res.optJSONObject("playlist") != null) {
            media = res.optJSONObject("playlist").optJSONArray("media_resources");
        }
        if (media == null) return 0;
        int added = 0;
        for (int i = 0; i < media.length(); i++) {
            JSONObject entry = media.optJSONObject(i);
            if (entry == null) continue;
            JSONObject entity = entry.optJSONObject("entity");
            JSONObject track = null;
            if (entity != null) {
                JSONObject wrapper = entity.optJSONObject("track_wrapper");
                if (wrapper != null) track = wrapper.optJSONObject("track");
                if (track == null) track = entity.optJSONObject("track");
                if (track == null) track = entity;
            } else {
                track = entry.optJSONObject("track");
                if (track == null) track = entry;
            }
            if (track == null) continue;
            String tid = optCleanString(track, "id");
            if (tid.isEmpty() || !seenTrackIds.add(tid)) continue;
            String name = optCleanString(track, "name");
            JSONArray artists = track.optJSONArray("artists");
            StringBuilder aSb = new StringBuilder();
            if (artists != null) {
                for (int a = 0; a < artists.length(); a++) {
                    JSONObject ao = artists.optJSONObject(a);
                    if (ao == null) continue;
                    String an = optCleanString(ao, "name");
                    if (an.isEmpty()) continue;
                    if (aSb.length() > 0) aSb.append(" / ");
                    aSb.append(an);
                }
            }
            JSONObject album = track.optJSONObject("album");
            String albumName = album == null ? "" : optCleanString(album, "name");
            String cover = album == null ? "" : extractQishuiCover(album.optJSONObject("url_cover"));
            if (cover.isEmpty()) cover = extractQishuiCover(track.optJSONObject("url_cover"));
            long durMs = track.optLong("duration", 0);
            out.add(new Models.Track(
                "qishui:" + tid, Models.Platform.QISHUI, tid,
                name.isEmpty() ? "未知歌曲" : name,
                aSb.length() == 0 ? "未知歌手" : aSb.toString(),
                albumName, cover, durMs, 0, "", null
            ));
            added++;
        }
        return added;
    }

    private static String extractQishuiCover(JSONObject coverObj) {
        if (coverObj == null) return "";
        JSONArray urls = coverObj.optJSONArray("urls");
        String uri = optCleanString(coverObj, "uri");
        if (urls != null && urls.length() > 0) {
            String base = urls.optString(0, "").trim();
            if (base.startsWith("http")) {
                if (!uri.isEmpty() && !base.contains(uri)) return base + uri + "~c5_320x320.jpg";
                return base;
            }
        }
        return "";
    }

    void createQishuiQrDirectFallback(String msToken, Callback<Models.QrLogin> cb) {
        run(cb, () -> {
            String did = getOrCreateQishuiDeviceId();
            String iid = getOrCreateQishuiInstallId();
            String url = "https://api.qishui.com/passport/web/get_qrcode/?passport_jssdk_version=2.4.13&aid=386088"
                + "&language=zh&account_sdk_source=web&p_js_v=2.4.13&p_js_t=pro&p_zt=3.3.5&p_ver=1.0.29&p_bd=1.0.0.41"
                + "&is_new_login=1&is_from_iesaccountsaas=1&device_id=" + did + "&install_id=" + iid
                + "&did=" + did + "&iid=" + iid + "&device_platform=PC&version_code=3.5.2"
                + "&msToken=" + URLEncoder.encode(msToken, "UTF-8")
                + "&next=https%3A%2F%2Fapi.qishui.com&need_logo=false&need_short_url=false";
            JSONObject env = getJson(url, mapOf(
                "x-tt-passport-verify-portrait", getOrCreateQishuiPortraitId(),
                "Accept", "application/json, text/javascript"
            ));
            JSONObject data = env.optJSONObject("data");
            if (data == null || data.optInt("error_code", -1) != 0) {
                throw new IOException("汽水二维码获取失败");
            }
            String token = optCleanString(data, "token");
            String indexUrl = optCleanString(data, "qrcode_index_url");
            String scanUrl = QishuiPassportSession.buildOfficialScanUrl(indexUrl, token);
            return new Models.QrLogin(Models.LoginChannel.QISHUI, token, scanUrl, msToken, createQrBitmap(scanUrl, 420));
        });
    }

    void pollQishuiQrDirectFallback(Models.QrLogin qr, QishuiPassportSession.PollCallback cb) {
        executor.execute(() -> {
            try {
                String did = getOrCreateQishuiDeviceId();
                String iid = getOrCreateQishuiInstallId();
                String url = "https://api.qishui.com/passport/web/check_qrconnect/?passport_jssdk_version=2.4.13&aid=386088"
                    + "&language=zh&account_sdk_source=web&is_new_login=1&device_id=" + did + "&install_id=" + iid
                    + "&did=" + did + "&iid=" + iid + "&device_platform=PC&version_code=3.5.2"
                    + "&msToken=" + URLEncoder.encode(qr.sessionToken, "UTF-8");
                FormBody form = new FormBody.Builder(StandardCharsets.UTF_8)
                    .add("need_logo", "false")
                    .add("need_short_url", "false")
                    .add("is_frontier", "true")
                    .add("token", qr.key)
                    .add("is_new_login", "1")
                    .add("next", "https://api.qishui.com")
                    .build();
                Request req = new Request.Builder()
                    .url(url)
                    .post(form)
                    .header("User-Agent", UA_BROWSER)
                    .header("x-tt-passport-verify-portrait", getOrCreateQishuiPortraitId())
                    .build();
                try (Response resp = http.newCall(req).execute()) {
                    String raw = resp.body() == null ? "{}" : resp.body().string();
                    String sc = mergeSetCookies(resp.headers("Set-Cookie"));
                    JSONObject env = new JSONObject(raw);
                    JSONObject data = env.optJSONObject("data");
                    int err = data == null ? 0 : data.optInt("error_code", 0);
                    String status = data == null ? "" : optCleanString(data, "status").toLowerCase(Locale.US);
                    if (err == 2046 || err == 1049) {
                        main.post(() -> cb.onPollResult(800, "汽水安全校验(" + err + ")，请用手机局域网伴侣粘贴汽水 Cookie", ""));
                    } else if ("scanned".equals(status) || "2".equals(status)) {
                        main.post(() -> cb.onPollResult(802, "汽水音乐已扫码！请在手机点击「确认登录」", ""));
                    } else if ("confirmed".equals(status) || "3".equals(status) || "success".equals(status)) {
                        String bodyCk = data == null ? "" : optCleanString(data, "session_cookie");
                        String merged = sc.isEmpty() ? bodyCk : (sc + "; " + bodyCk);
                        main.post(() -> cb.onPollResult(803, "汽水音乐登录成功", merged));
                    } else {
                        main.post(() -> cb.onPollResult(801, "请使用手机汽水音乐 App 扫码登录", ""));
                    }
                }
            } catch (Exception e) {
                main.post(() -> cb.onPollResult(801, "等待汽水扫码...", ""));
            }
        });
    }

    private static String randomDigits(int len) {
        java.security.SecureRandom r = new java.security.SecureRandom();
        StringBuilder sb = new StringBuilder(len);
        sb.append(1 + r.nextInt(8));
        while (sb.length() < len) sb.append(r.nextInt(10));
        return sb.toString();
    }

    void setNeteaseCookieManual(String rawCookie) {
        if (rawCookie == null || rawCookie.trim().isEmpty()) {
            logoutNetease();
            return;
        }
        String trimmed = rawCookie.trim();
        if (!trimmed.contains("=")) {
            trimmed = "MUSIC_U=" + trimmed;
        }
        prefs.edit().remove(KEY_NETEASE_COOKIE).commit();
        saveNeteaseCookie(trimmed);
    }

    // ---- Last Playback Persistence (Auto-Resume on App Relaunch) ----

    void savePlaybackSnapshot(
        List<Models.Track> queue, int index, long positionMs, Models.PlayMode mode, boolean wasFullscreen, boolean syncCommit
    ) {
        if (queue == null || queue.isEmpty() || index < 0 || index >= queue.size()) return;
        try {
            int start = Math.max(0, index - 20);
            int end = Math.min(queue.size(), start + 60);
            int adjustedIndex = index - start;
            JSONArray arr = new JSONArray();
            for (int i = start; i < end; i++) {
                arr.put(queue.get(i).toJson());
            }
            JSONObject root = new JSONObject();
            root.put("queue", arr);
            root.put("index", adjustedIndex);
            root.put("positionMs", Math.max(0L, positionMs));
            root.put("playMode", mode == null ? Models.PlayMode.SEQUENCE.name() : mode.name());
            root.put("wasFullscreen", wasFullscreen);
            SharedPreferences.Editor ed = prefs.edit().putString(KEY_LAST_PLAYBACK_STATE, root.toString());
            if (syncCommit) ed.commit();
            else ed.apply();
        } catch (Exception ignored) {
        }
    }

    Models.PlaybackSnapshot loadPlaybackSnapshot() {
        String raw = prefs.getString(KEY_LAST_PLAYBACK_STATE, "");
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            JSONObject root = new JSONObject(raw);
            JSONArray arr = root.optJSONArray("queue");
            if (arr == null || arr.length() == 0) return null;
            List<Models.Track> tracks = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                Models.Track t = Models.Track.fromJson(arr.optJSONObject(i));
                if (t != null) tracks.add(t);
            }
            if (tracks.isEmpty()) return null;
            int idx = Math.max(0, Math.min(root.optInt("index", 0), tracks.size() - 1));
            long pos = Math.max(0L, root.optLong("positionMs", 0L));
            Models.PlayMode mode = Models.PlayMode.SEQUENCE;
            try {
                mode = Models.PlayMode.valueOf(root.optString("playMode", "SEQUENCE"));
            } catch (Exception ignored) {
            }
            boolean full = root.optBoolean("wasFullscreen", false);
            return new Models.PlaybackSnapshot(tracks, idx, pos, mode, full);
        } catch (Exception ignored) {
            return null;
        }
    }

    // ---- Listening Time Statistics & NetEase Real-Play Scrobble Sync ----

    synchronized void recordListeningDelta(Models.Track track, long deltaSec, boolean countNewPlay) {
        if (track == null || (deltaSec <= 0L && !countNewPlay)) return;
        try {
            JSONObject root = loadStatsRoot();
            long totalSec = root.optLong("totalSeconds", 0L) + Math.max(0L, deltaSec);
            int totalPlays = root.optInt("totalPlays", 0) + (countNewPlay ? 1 : 0);
            root.put("totalSeconds", totalSec);
            root.put("totalPlays", totalPlays);

            String todayKey = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            JSONObject days = root.optJSONObject("days");
            if (days == null) {
                days = new JSONObject();
                root.put("days", days);
            }
            JSONObject dayObj = days.optJSONObject(todayKey);
            if (dayObj == null) {
                dayObj = new JSONObject();
                days.put(todayKey, dayObj);
            }
            dayObj.put("sec", dayObj.optLong("sec", 0L) + Math.max(0L, deltaSec));
            if (countNewPlay) {
                dayObj.put("plays", dayObj.optInt("plays", 0) + 1);
                JSONArray songs = dayObj.optJSONArray("songs");
                if (songs == null) songs = new JSONArray();
                String entry = track.name + " - " + track.artist;
                List<String> list = new ArrayList<>();
                list.add(entry);
                for (int i = 0; i < songs.length() && list.size() < 8; i++) {
                    String s = songs.optString(i, "");
                    if (!s.isEmpty() && !s.equals(entry)) list.add(s);
                }
                JSONArray updated = new JSONArray();
                for (String s : list) updated.put(s);
                dayObj.put("songs", updated);
            }

            if (deltaSec > 0L) {
                JSONObject plats = root.optJSONObject("platforms");
                if (plats == null) {
                    plats = new JSONObject();
                    root.put("platforms", plats);
                }
                String pKey = track.platform.id;
                plats.put(pKey, plats.optLong(pKey, 0L) + deltaSec);
            }

            JSONObject tops = root.optJSONObject("topTracks");
            if (tops == null) {
                tops = new JSONObject();
                root.put("topTracks", tops);
            }
            String tid = track.id.isEmpty() ? (track.name + "|" + track.artist) : track.id;
            JSONObject tObj = tops.optJSONObject(tid);
            if (tObj == null) {
                tObj = new JSONObject();
                tObj.put("name", track.name);
                tObj.put("artist", track.artist);
                tObj.put("platform", track.platform.id);
                tops.put(tid, tObj);
            }
            tObj.put("plays", tObj.optInt("plays", 0) + (countNewPlay ? 1 : 0));
            tObj.put("sec", tObj.optLong("sec", 0L) + Math.max(0L, deltaSec));

            prefs.edit().putString(KEY_LISTENING_STATS, root.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    private synchronized void incrementNeteaseScrobbleCount() {
        try {
            JSONObject root = loadStatsRoot();
            root.put("neteaseScrobbled", root.optInt("neteaseScrobbled", 0) + 1);
            prefs.edit().putString(KEY_LISTENING_STATS, root.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    synchronized Models.ListeningStats getListeningStats() {
        JSONObject root = loadStatsRoot();
        long totalSec = root.optLong("totalSeconds", 0L);
        int totalPlays = root.optInt("totalPlays", 0);
        int scrobbled = root.optInt("neteaseScrobbled", 0);
        JSONObject days = root.optJSONObject("days");

        List<Models.DayStat> recentDays = new ArrayList<>(7);
        String[] weekNames = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};
        SimpleDateFormat keyFmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        SimpleDateFormat dayFmt = new SimpleDateFormat("dd", Locale.US);
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.add(java.util.Calendar.DAY_OF_YEAR, -6);

        long weekSec = 0L;
        long todaySec = 0L;
        for (int i = 0; i < 7; i++) {
            Date d = cal.getTime();
            String dk = keyFmt.format(d);
            String dNum = dayFmt.format(d);
            int dow = cal.get(java.util.Calendar.DAY_OF_WEEK) - 1;
            String wLabel = (dow >= 0 && dow < weekNames.length) ? weekNames[dow] : "";
            JSONObject dayObj = days == null ? null : days.optJSONObject(dk);
            long sec = dayObj == null ? 0L : dayObj.optLong("sec", 0L);
            int plays = dayObj == null ? 0 : dayObj.optInt("plays", 0);
            List<String> songs = new ArrayList<>();
            JSONArray sArr = dayObj == null ? null : dayObj.optJSONArray("songs");
            if (sArr != null) {
                for (int j = 0; j < sArr.length(); j++) {
                    String s = sArr.optString(j, "").trim();
                    if (!s.isEmpty()) songs.add(s);
                }
            }
            weekSec += sec;
            if (i == 6) todaySec = sec;
            recentDays.add(new Models.DayStat(dk, dNum, wLabel, sec, plays, songs));
            cal.add(java.util.Calendar.DAY_OF_YEAR, 1);
        }

        Map<String, Long> platMap = new LinkedHashMap<>();
        JSONObject plats = root.optJSONObject("platforms");
        if (plats != null) {
            java.util.Iterator<String> it = plats.keys();
            while (it.hasNext()) {
                String k = it.next();
                platMap.put(k, plats.optLong(k, 0L));
            }
        }

        List<Models.TopTrackStat> topList = new ArrayList<>();
        JSONObject tops = root.optJSONObject("topTracks");
        if (tops != null) {
            java.util.Iterator<String> it = tops.keys();
            while (it.hasNext()) {
                JSONObject o = tops.optJSONObject(it.next());
                if (o == null) continue;
                topList.add(new Models.TopTrackStat(
                    o.optString("name", ""),
                    o.optString("artist", ""),
                    Models.Platform.fromId(o.optString("platform", "netease")),
                    o.optInt("plays", 0),
                    o.optLong("sec", 0L)
                ));
            }
            Collections.sort(topList, (a, b) -> {
                int c = Long.compare(b.seconds, a.seconds);
                return c != 0 ? c : Integer.compare(b.plays, a.plays);
            });
            if (topList.size() > 8) topList = new ArrayList<>(topList.subList(0, 8));
        }

        return new Models.ListeningStats(totalSec, todaySec, weekSec, totalPlays, scrobbled, recentDays, platMap, topList);
    }

    private JSONObject loadStatsRoot() {
        try {
            String raw = prefs.getString(KEY_LISTENING_STATS, "");
            if (raw != null && !raw.isEmpty()) return new JSONObject(raw);
        } catch (Exception ignored) {
        }
        return new JSONObject();
    }

    /**
     * Reports authentic completed / >=25s playback to NetEase Cloud Music (/api/feedback/weblog)
     * so TV listening genuinely syncs to the user's NetEase account listen count & Lv progress.
     */
    void reportNeteaseScrobble(Models.Track track, long playedSec, Callback<Boolean> cb) {
        if (track == null || playedSec < 20L || neteaseCookie().isEmpty()) {
            if (cb != null) cb.onSuccess(false);
            return;
        }
        run(cb == null ? new Callback<Boolean>() {
            @Override public void onSuccess(Boolean value) {}
            @Override public void onError(String message) {}
        } : cb, () -> {
            String ncmId = (track.platform == Models.Platform.NETEASE) ? track.platformId : findMatchingNeteaseId(track);
            if (ncmId == null || ncmId.isEmpty()) return false;
            long idNum = parseLongSafe(ncmId);
            if (idNum <= 0L) return false;
            long clampedTime = Math.max(20L, Math.min(playedSec, track.durationMs > 0 ? (track.durationMs / 1000L) : 600L));

            JSONObject payload = new JSONObject();
            payload.put("download", 0);
            payload.put("end", "playend");
            payload.put("id", idNum);
            payload.put("sourceId", "");
            payload.put("time", clampedTime);
            payload.put("type", "song");
            payload.put("wifi", 0);

            JSONObject logEntry = new JSONObject();
            logEntry.put("action", "play");
            logEntry.put("json", payload);
            JSONArray logs = new JSONArray().put(logEntry);

            JSONObject res = postNetease(NETEASE_API + "/feedback/weblog", mapOf(
                "logs", logs.toString()
            ), true).json;
            boolean ok = res.optInt("code", -1) == 200;
            if (ok) {
                incrementNeteaseScrobbleCount();
                android.util.Log.i("CodaScrobble", "NetEase scrobble synced: " + track.name + " (" + clampedTime + "s)");
            }
            return ok;
        });
    }

    // ---- Local Persistence (Likes / History / Local Library) ----

    List<Models.Track> getLikedTracks() {
        return readTrackList(KEY_LIKED_TRACKS);
    }

    boolean isLiked(Models.Track track) {
        if (track == null) return false;
        for (Models.Track t : getLikedTracks()) {
            if (t.id.equals(track.id)) return true;
        }
        return false;
    }

    boolean toggleLiked(Models.Track track) {
        if (track == null) return false;
        List<Models.Track> list = getLikedTracks();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(track.id)) {
                list.remove(i);
                writeTrackList(KEY_LIKED_TRACKS, list, 200);
                return false;
            }
        }
        list.add(0, track);
        writeTrackList(KEY_LIKED_TRACKS, list, 200);
        return true;
    }

    /**
     * Syncs a like/unlike action back to the track's originating cloud platform
     * (NetEase Cloud Music, QQ Music dirId=201 "我喜欢", or best-effort Qishui Music).
     */
    void syncCloudLike(Models.Track track, boolean like, Callback<String> cb) {
        if (track == null || track.isLocal() || track.platformId == null || track.platformId.isEmpty()) {
            if (cb != null) cb.onSuccess("");
            return;
        }
        run(cb, () -> {
            if (track.platform == Models.Platform.NETEASE) {
                if (!neteaseCookie().contains("MUSIC_U=")) return "";
                JSONObject res = postNetease(NETEASE_API + "/radio/like", mapOf(
                    "alg", "itembased",
                    "trackId", track.platformId,
                    "like", like ? "true" : "false",
                    "time", "3",
                    "timestamp", String.valueOf(System.currentTimeMillis())
                ), true).json;
                int code = res.optInt("code", -1);
                if (code == 200) {
                    return like ? "已同步至网易云「我喜欢的音乐」" : "已从网易云「我喜欢的音乐」移除";
                }
                throw new Exception("网易云返回码 " + code);
            }
            if (track.platform == Models.Platform.QQ) {
                if (!isQqLoggedIn()) return "";
                long songId = resolveQqNumericSongIdSync(track.platformId);
                if (songId <= 0L) {
                    throw new Exception("无法解析 QQ 歌曲 ID");
                }
                JSONObject songItem = new JSONObject()
                    .put("songId", songId)
                    .put("songType", 0);
                JSONObject param = new JSONObject()
                    .put("dirId", 201)
                    .put("v_songInfo", new JSONArray().put(songItem));
                JSONObject comm = new JSONObject()
                    .put("ct", 24)
                    .put("cv", 0)
                    .put("uin", getQqUin())
                    .put("g_tk", computeQqGtk(getQqMusicKey()));
                JSONObject payload = new JSONObject()
                    .put("comm", comm)
                    .put("req", new JSONObject()
                        .put("module", "music.musicasset.PlaylistBaseWrite")
                        .put("method", like ? "AddSonglist" : "DelSonglist")
                        .put("param", param));
                Map<String, String> headers = mapOf("Referer", "https://y.qq.com/", "Cookie", qqCookieHeader());
                JSONObject res = postJson(QQ_MUSICU, payload.toString(), headers);
                JSONObject req = res.optJSONObject("req");
                int code = req != null ? req.optInt("code", -1) : res.optInt("code", -1);
                if (code == 0) {
                    return like ? "已同步至 QQ 音乐「我喜欢」" : "已从 QQ 音乐「我喜欢」移除";
                }
                throw new Exception("QQ 音乐返回码 " + code);
            }
            if (track.platform == Models.Platform.QISHUI) {
                if (!isQishuiLoggedIn()) return "";
                String url = "https://api.qishui.com/luna/me/collect?" + qishuiMobileQuery();
                JSONObject body = new JSONObject()
                    .put("entity_id", track.platformId)
                    .put("entity_type", "track")
                    .put("action", like ? "collect" : "cancel_collect");
                JSONObject res = postJson(url, body.toString(), qishuiMobileHeaders(true));
                int sc = res.optInt("status_code", -1);
                if (sc == 0) {
                    return like ? "已同步至汽水音乐收藏" : "已从汽水音乐取消收藏";
                }
                throw new Exception("汽水接口未放行（code=" + sc + "）");
            }
            return "";
        });
    }

    private long resolveQqNumericSongIdSync(String songMid) {
        long direct = parseLongSafe(songMid);
        if (direct > 0L) return direct;
        try {
            JSONObject payload = new JSONObject()
                .put("comm", new JSONObject().put("ct", 24).put("cv", 0).put("uin", isQqLoggedIn() ? getQqUin() : "0"))
                .put("req", new JSONObject()
                    .put("module", "music.pf_song_detail_svr")
                    .put("method", "get_song_detail_yqq")
                    .put("param", new JSONObject().put("song_mid", songMid)));
            Map<String, String> headers = mapOf("Referer", "https://y.qq.com/");
            if (isQqLoggedIn()) headers.put("Cookie", qqCookieHeader());
            JSONObject res = postJson(QQ_MUSICU, payload.toString(), headers);
            JSONObject req = res.optJSONObject("req");
            JSONObject data = req == null ? null : req.optJSONObject("data");
            JSONObject trackInfo = data == null ? null : data.optJSONObject("track_info");
            return trackInfo == null ? 0L : trackInfo.optLong("id", 0L);
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private static long computeQqGtk(String skey) {
        long hash = 5381L;
        if (skey != null) {
            for (int i = 0; i < skey.length(); i++) {
                hash += (hash << 5) + skey.charAt(i);
            }
        }
        return hash & 0x7fffffffL;
    }

    List<Models.Track> getRecentTracks() {
        return readTrackList(KEY_RECENT_TRACKS);
    }

    void recordRecentPlay(Models.Track track) {
        if (track == null) return;
        List<Models.Track> list = getRecentTracks();
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).id.equals(track.id)) list.remove(i);
        }
        list.add(0, track);
        writeTrackList(KEY_RECENT_TRACKS, list, 120);
    }

    List<Models.Track> getLocalTracks() {
        return readTrackList(KEY_LOCAL_TRACKS);
    }

    void addLocalTrack(Models.Track track) {
        if (track == null) return;
        List<Models.Track> list = getLocalTracks();
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).id.equals(track.id)) list.remove(i);
        }
        list.add(0, track);
        writeTrackList(KEY_LOCAL_TRACKS, list, 300);
    }

    private List<Models.Track> readTrackList(String key) {
        List<Models.Track> out = new ArrayList<>();
        String raw = prefs.getString(key, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                Models.Track t = Models.Track.fromJson(arr.optJSONObject(i));
                if (t != null) out.add(t);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private void writeTrackList(String key, List<Models.Track> list, int maxCount) {
        JSONArray arr = new JSONArray();
        int limit = Math.min(list.size(), maxCount);
        for (int i = 0; i < limit; i++) {
            arr.put(list.get(i).toJson());
        }
        prefs.edit().putString(key, arr.toString()).apply();
    }

    // ---- Real-Time Pinyin / SmartBox Search Suggestions (For TV Virtual Keyboard!) ----

    void fetchSearchSuggestions(String rawInput, Callback<List<Models.SearchSuggestion>> cb) {
        String key = rawInput == null ? "" : rawInput.trim();
        if (key.isEmpty()) {
            cb.onSuccess(Collections.emptyList());
            return;
        }
        run(cb, () -> {
            String url = "https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?format=json&inCharset=utf-8&outCharset=utf-8&key="
                + URLEncoder.encode(key, "UTF-8");
            JSONObject res = getJson(url, mapOf("Referer", "https://y.qq.com/"));
            JSONObject data = res.optJSONObject("data");
            List<Models.SearchSuggestion> out = new ArrayList<>();
            if (data == null) return out;

            JSONObject songObj = data.optJSONObject("song");
            JSONArray songs = songObj == null ? null : songObj.optJSONArray("itemlist");
            if (songs != null) {
                for (int i = 0; i < Math.min(6, songs.length()); i++) {
                    JSONObject it = songs.optJSONObject(i);
                    if (it == null) continue;
                    String name = optCleanString(it, "name");
                    String singer = optCleanString(it, "singer");
                    if (!name.isEmpty()) {
                        String q = singer.isEmpty() ? name : (name + " " + singer);
                        out.add(new Models.SearchSuggestion(name, singer, q, "歌曲"));
                    }
                }
            }
            JSONObject singerObj = data.optJSONObject("singer");
            JSONArray singers = singerObj == null ? null : singerObj.optJSONArray("itemlist");
            if (singers != null) {
                for (int i = 0; i < Math.min(3, singers.length()); i++) {
                    JSONObject it = singers.optJSONObject(i);
                    if (it == null) continue;
                    String name = optCleanString(it, "name");
                    if (!name.isEmpty()) {
                        out.add(new Models.SearchSuggestion(name, "查看歌手热门原唱", name, "歌手"));
                    }
                }
            }
            JSONObject albumObj = data.optJSONObject("album");
            JSONArray albums = albumObj == null ? null : albumObj.optJSONArray("itemlist");
            if (albums != null) {
                for (int i = 0; i < Math.min(2, albums.length()); i++) {
                    JSONObject it = albums.optJSONObject(i);
                    if (it == null) continue;
                    String name = optCleanString(it, "name");
                    String singer = optCleanString(it, "singer");
                    if (!name.isEmpty()) {
                        out.add(new Models.SearchSuggestion(name, singer, name + (singer.isEmpty() ? "" : (" " + singer)), "专辑"));
                    }
                }
            }
            return out;
        });
    }

    // ---- Home & Explore Discovery ----

    void fetchHomeDiscovery(Callback<Models.HomeData> cb) {
        run(cb, () -> {
            if (loadAccountTasteSeeds().isEmpty() || loadAccountLikedSampleTracks().isEmpty()) {
                hydrateAccountLikedTasteSync();
            }
            Future<List<Models.Playlist>> fRec = subExecutor.submit(this::fetchPersonalizedPlaylistsSync);
            Future<List<Models.Playlist>> fQqRec = subExecutor.submit(this::fetchQqRecommendedPlaylistsSync);
            Future<List<Models.Playlist>> fQsRec = subExecutor.submit(this::fetchQishuiRecommendedPlaylistsSync);
            Future<List<Models.Playlist>> fTop = subExecutor.submit(this::fetchToplistsSync);
            Future<List<Models.Track>> fNew = subExecutor.submit(this::fetchPersonalizedNewSongsSync);

            List<Models.Playlist> rec = safeFuture(fRec, Collections.emptyList(), 7);
            List<Models.Playlist> qqRec = safeFuture(fQqRec, Collections.emptyList(), 7);
            List<Models.Playlist> qsRec = safeFuture(fQsRec, Collections.emptyList(), 7);
            List<Models.Playlist> top = safeFuture(fTop, Collections.emptyList(), 7);
            List<Models.Track> news = safeFuture(fNew, Collections.emptyList(), 7);
            if (news.isEmpty()) {
                Models.HomeData cached = loadCachedHomeData();
                if (cached != null && !cached.newSongs.isEmpty()) {
                    news = cached.newSongs;
                }
            }
            Models.HomeData home = new Models.HomeData(rec, qqRec, qsRec, top, news);
            if (!rec.isEmpty() || !qqRec.isEmpty() || !qsRec.isEmpty() || !news.isEmpty()) {
                saveCachedHomeData(home);
            }
            return home;
        });
    }

    /**
     * Extracts top favorite artist seeds weighted by user's liked songs (3x), synced account liked
     * playlists (3x), and recent listening history (2x), so NetEase & QQ recommendations genuinely
     * reflect the user's personal taste!
     */
    private List<String> extractTasteSeedArtists(java.util.Random rand) {
        Map<String, Integer> scores = new LinkedHashMap<>();
        for (Models.Track t : getLikedTracks()) {
            String a = primaryArtistOf(t == null ? "" : t.artist);
            if (isValidArtistSeed(a)) {
                Integer cur = scores.get(a);
                scores.put(a, (cur == null ? 0 : cur) + 3);
            }
        }
        for (String a : loadAccountTasteSeeds()) {
            Integer cur = scores.get(a);
            scores.put(a, (cur == null ? 0 : cur) + 3);
        }
        List<Models.Track> recent = getRecentTracks();
        for (int i = 0; i < Math.min(30, recent.size()); i++) {
            Models.Track t = recent.get(i);
            String a = primaryArtistOf(t == null ? "" : t.artist);
            if (isValidArtistSeed(a)) {
                Integer cur = scores.get(a);
                scores.put(a, (cur == null ? 0 : cur) + 2);
            }
        }
        List<Map.Entry<String, Integer>> ranked = new ArrayList<>(scores.entrySet());
        Collections.sort(ranked, (a, b) -> Integer.compare(b.getValue(), a.getValue()));
        List<String> top = new ArrayList<>();
        for (int i = 0; i < Math.min(10, ranked.size()); i++) {
            top.add(ranked.get(i).getKey());
        }
        Collections.shuffle(top, rand);
        return top;
    }

    private static boolean isValidArtistSeed(String a) {
        if (a == null) return false;
        String s = a.trim();
        return s.length() >= 2 && !s.contains("未知") && !s.equalsIgnoreCase("various artists");
    }

    private List<Models.Playlist> fetchPersonalizedPlaylistsSync() throws Exception {
        java.util.Random rand = new java.util.Random(System.currentTimeMillis() ^ 0x5DEECE66DL);
        List<Models.Playlist> personalized = new ArrayList<>();
        List<Models.Playlist> pool = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        // 1. Logged-in official NetEase Daily Personalized Playlists (/v1/discovery/recommend/resource)
        if (neteaseCookie().contains("MUSIC_U=")) {
            try {
                JSONObject daily = postNetease(NETEASE_API + "/v1/discovery/recommend/resource", mapOf(
                    "timestamp", String.valueOf(System.currentTimeMillis())
                ), true).json;
                for (Models.Playlist p : parseNeteasePlaylists(daily.optJSONArray("recommend"), "recommended")) {
                    if (seen.add(p.id)) {
                        personalized.add(new Models.Playlist(
                            p.id, p.platform, p.name, "网易云每日个性推荐", p.coverUrl, p.trackCount, p.playCount, "recommended", null
                        ));
                    }
                }
            } catch (Exception ignored) {
            }
        }

        // 2. Taste-seeded NetEase playlists derived from user's liked songs & listening history!
        List<String> seeds = extractTasteSeedArtists(rand);
        for (int s = 0; s < Math.min(2, seeds.size()); s++) {
            String artist = seeds.get(s);
            try {
                JSONObject sr = postNetease(NETEASE_API + "/cloudsearch/pc", mapOf(
                    "s", artist,
                    "type", "1000",
                    "limit", "8",
                    "offset", String.valueOf(rand.nextInt(3) * 4)
                ), false).json;
                JSONObject resObj = sr.optJSONObject("result");
                JSONArray pls = resObj == null ? null : resObj.optJSONArray("playlists");
                List<Models.Playlist> parsed = parseNeteasePlaylists(pls, "recommended");
                Collections.shuffle(parsed, rand);
                int added = 0;
                for (Models.Playlist p : parsed) {
                    if (seen.add(p.id)) {
                        personalized.add(new Models.Playlist(
                            p.id, p.platform, p.name, "因你喜欢「" + artist + "」推荐", p.coverUrl, p.trackCount, p.playCount, "recommended", null
                        ));
                        if (++added >= 3) break;
                    }
                }
            } catch (Exception ignored) {
            }
        }

        // 3. Cookie-personalized NetEase pool (40 items) + rotated discovery complement
        try {
            JSONObject res = postNetease(NETEASE_API + "/personalized/playlist", mapOf(
                "limit", "40",
                "timestamp", String.valueOf(System.currentTimeMillis())
            ), true).json;
            for (Models.Playlist p : parseNeteasePlaylists(res.optJSONArray("result"), "recommended")) {
                if (seen.add(p.id)) pool.add(p);
            }
        } catch (Exception ignored) {
        }
        try {
            String[] cats = {"全部", "华语", "流行", "轻音乐", "民谣", "欧美", "夜晚", "电子"};
            String cat = cats[rand.nextInt(cats.length)];
            int offset = rand.nextInt(6) * 16;
            String url = NETEASE_API + "/playlist/list?cat=" + URLEncoder.encode(cat, "UTF-8")
                + "&order=hot&limit=16&offset=" + offset;
            JSONObject res2 = getJson(url, mapOf("Referer", NETEASE + "/"));
            for (Models.Playlist p : parseNeteasePlaylists(res2.optJSONArray("playlists"), "recommended")) {
                if (seen.add(p.id)) pool.add(p);
            }
        } catch (Exception ignored) {
        }

        Collections.shuffle(personalized, rand);
        Collections.shuffle(pool, rand);
        List<Models.Playlist> merged = new ArrayList<>(personalized);
        if (merged.size() < 10) {
            merged.addAll(pool);
        }
        return merged.size() > 16 ? new ArrayList<>(merged.subList(0, 16)) : merged;
    }

    private List<Models.Playlist> fetchQqRecommendedPlaylistsSync() {
        java.util.Random rand = new java.util.Random(System.currentTimeMillis() ^ 0x9E3779B97F4A7C15L);
        List<Models.Playlist> pinned = new ArrayList<>();
        List<Models.Playlist> officialCustom = new ArrayList<>();
        List<Models.Playlist> tasteOut = new ArrayList<>();
        List<Models.Playlist> discoverOut = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        // 0. Always pin QQ Music Official Live「猜你喜欢」right at the top of QQ recommendations!
        pinned.add(new Models.Playlist(
            "qq_guess", Models.Platform.QQ,
            "QQ音乐 · 猜你喜欢", "QQ 官方实时推荐 · 每次进入换新歌",
            "", 30, 0, "radar", null
        ));
        seen.add("qq_guess");

        // 1. Official QQ Personalized Recommendation Feed (music.playlist.PlaylistSquare / GetRecommendFeed)
        //    + Official QQ Hot Curated Playlists (playlist.HotRecommendServer / get_hot_recommend) in 1 call!
        fetchQqOfficialRecommendFeedInto(officialCustom, discoverOut, seen);

        // 2. Taste-seeded QQ Music playlists based on user's liked songs & recent listening history!
        List<String> seeds = extractTasteSeedArtists(rand);
        for (int s = 0; s < Math.min(2, seeds.size()); s++) {
            String artist = seeds.get(s);
            searchQqPlaylistsInto(artist, 8, "因你喜欢「" + artist + "」定制", tasteOut, seen, rand);
        }

        // 3. Complement with rotated curated QQ Music playlists so Home is always fresh & rich!
        if (officialCustom.size() + discoverOut.size() < 12) {
            int[] catIds = {10000000, 165, 167, 6, 71, 3056, 146, 148};
            int chosenCat = catIds[rand.nextInt(catIds.length)];
            int sortId = rand.nextBoolean() ? 5 : 2;
            int sin = rand.nextInt(6) * 15;
            fetchQqTagPageInto(chosenCat, sortId, sin, sin + 19, discoverOut, seen);
        }

        Collections.shuffle(officialCustom, rand);
        Collections.shuffle(tasteOut, rand);
        Collections.shuffle(discoverOut, rand);
        List<Models.Playlist> merged = new ArrayList<>(pinned);
        merged.addAll(tasteOut);
        merged.addAll(officialCustom);
        if (merged.size() < 10) {
            merged.addAll(discoverOut);
        }
        return merged.size() > 16 ? new ArrayList<>(merged.subList(0, 16)) : merged;
    }

    private void fetchQqOfficialRecommendFeedInto(
        List<Models.Playlist> personalOut, List<Models.Playlist> hotOut, Set<String> seen
    ) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("comm", new JSONObject()
                .put("ct", 24)
                .put("cv", 0)
                .put("uin", isQqLoggedIn() ? getQqUin() : "0"));
            payload.put("u_rec", new JSONObject()
                .put("module", "music.playlist.PlaylistSquare")
                .put("method", "GetRecommendFeed")
                .put("param", new JSONObject().put("From", 0).put("Size", 16)));
            payload.put("hot_rec", new JSONObject()
                .put("module", "playlist.HotRecommendServer")
                .put("method", "get_hot_recommend")
                .put("param", new JSONObject().put("async", 1).put("cmd", 2)));

            Map<String, String> headers = mapOf("Referer", "https://y.qq.com/");
            if (isQqLoggedIn()) headers.put("Cookie", qqCookieHeader());
            JSONObject res = postJson(QQ_MUSICU, payload.toString(), headers);

            // Parse u_rec -> Official Personalized Recommend Feed
            JSONObject uRec = res.optJSONObject("u_rec");
            JSONObject uData = uRec == null ? null : uRec.optJSONObject("data");
            JSONArray uList = uData == null ? null : uData.optJSONArray("List");
            if (uList != null) {
                for (int i = 0; i < uList.length(); i++) {
                    JSONObject item = uList.optJSONObject(i);
                    JSONObject plObj = item == null ? null : item.optJSONObject("Playlist");
                    JSONObject basic = plObj == null ? null : plObj.optJSONObject("basic");
                    if (basic == null) continue;
                    String tid = String.valueOf(basic.optLong("tid", 0L));
                    if (tid.equals("0") || !seen.add(tid)) continue;
                    String title = htmlDecode(optCleanString(basic, "title"));
                    JSONObject covObj = basic.optJSONObject("cover");
                    String cover = covObj == null ? "" : optCleanString(covObj, "default_url");
                    if (cover.isEmpty() && covObj != null) cover = optCleanString(covObj, "medium_url");
                    if (cover.isEmpty()) cover = optCleanString(basic, "cover");
                    long listen = basic.optLong("play_cnt", 0L);
                    int cnt = basic.optInt("song_cnt", 0);
                    personalOut.add(new Models.Playlist(
                        tid, Models.Platform.QQ,
                        title.isEmpty() ? "QQ 官方定制歌单" : title,
                        isQqLoggedIn() ? "QQ 官方为你定制" : "QQ 官方个性推荐",
                        cover, cnt, listen, "recommended", null
                    ));
                }
            }

            // Parse hot_rec -> Official Editorial Recommended Playlists
            JSONObject hRec = res.optJSONObject("hot_rec");
            JSONObject hData = hRec == null ? null : hRec.optJSONObject("data");
            JSONArray vHot = hData == null ? null : hData.optJSONArray("v_hot");
            if (vHot != null) {
                for (int i = 0; i < vHot.length(); i++) {
                    JSONObject item = vHot.optJSONObject(i);
                    if (item == null) continue;
                    String cid = String.valueOf(item.optLong("content_id", 0L));
                    if (cid.equals("0") || !seen.add(cid)) continue;
                    String title = htmlDecode(optCleanString(item, "title"));
                    String cover = optCleanString(item, "cover");
                    long listen = item.optLong("listen_num", 0L);
                    hotOut.add(new Models.Playlist(
                        cid, Models.Platform.QQ,
                        title.isEmpty() ? "QQ音乐精选歌单" : title,
                        "QQ 编辑精选定制", cover, 0, listen, "recommended", null
                    ));
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void searchQqPlaylistsInto(
        String query, int limit, String tagSub,
        List<Models.Playlist> out, Set<String> seen, java.util.Random rand
    ) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("comm", new JSONObject().put("ct", "19").put("cv", "1859").put("uin", isQqLoggedIn() ? getQqUin() : "0"));
            JSONObject param = new JSONObject()
                .put("grp", 1)
                .put("num_per_page", limit)
                .put("page_num", 1 + rand.nextInt(2))
                .put("query", query)
                .put("search_type", 3);
            payload.put("req", new JSONObject()
                .put("module", "music.search.SearchCgiService")
                .put("method", "DoSearchForQQMusicDesktop")
                .put("param", param));

            Map<String, String> headers = mapOf("Referer", "https://y.qq.com/");
            if (isQqLoggedIn()) headers.put("Cookie", qqCookieHeader());
            JSONObject res = postJson(QQ_MUSICU, payload.toString(), headers);
            JSONObject req = res.optJSONObject("req");
            JSONObject data = req == null ? null : req.optJSONObject("data");
            JSONObject body = data == null ? null : data.optJSONObject("body");
            JSONObject songlist = body == null ? null : body.optJSONObject("songlist");
            JSONArray list = songlist == null ? null : songlist.optJSONArray("list");
            if (list == null) return;
            List<Models.Playlist> batch = new ArrayList<>();
            for (int i = 0; i < list.length(); i++) {
                JSONObject item = list.optJSONObject(i);
                if (item == null) continue;
                String id = optCleanString(item, "dissid");
                if (id.isEmpty() || !seen.add(id)) continue;
                String name = htmlDecode(optCleanString(item, "dissname"));
                String cover = optCleanString(item, "imgurl");
                long listen = item.optLong("listennum", 0L);
                int cnt = item.optInt("song_count", 0);
                batch.add(new Models.Playlist(
                    id, Models.Platform.QQ,
                    name.isEmpty() ? (query + "精选歌单") : name,
                    tagSub, cover, cnt, listen, "recommended", null
                ));
            }
            Collections.shuffle(batch, rand);
            for (int i = 0; i < Math.min(4, batch.size()); i++) {
                out.add(batch.get(i));
            }
        } catch (Exception ignored) {
        }
    }

    private void fetchQqTagPageInto(int categoryId, int sortId, int sin, int ein, List<Models.Playlist> out, Set<String> seen) {
        try {
            String url = "https://c.y.qq.com/splcloud/fcgi-bin/fcg_get_diss_by_tag.fcg?picmid=1&rnd="
                + Math.random()
                + "&g_tk=5381&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8&notice=0"
                + "&platform=yqq.json&needNewCode=0&categoryId=" + categoryId
                + "&sortId=" + sortId + "&sin=" + sin + "&ein=" + ein;
            JSONObject res = getJson(url, mapOf("Referer", "https://y.qq.com/"));
            JSONObject data = res.optJSONObject("data");
            JSONArray list = data == null ? null : data.optJSONArray("list");
            if (list == null) return;
            for (int i = 0; i < list.length(); i++) {
                JSONObject item = list.optJSONObject(i);
                if (item == null) continue;
                String id = optCleanString(item, "dissid");
                if (id.isEmpty() || !seen.add(id)) continue;
                String name = htmlDecode(optCleanString(item, "dissname"));
                String cover = optCleanString(item, "imgurl");
                long listen = item.optLong("listennum", 0L);
                JSONObject creator = item.optJSONObject("creator");
                String sub = creator == null ? "QQ音乐推荐" : optCleanString(creator, "name");
                out.add(new Models.Playlist(
                    id, Models.Platform.QQ,
                    name.isEmpty() ? "QQ音乐精选歌单" : name,
                    sub.isEmpty() ? "QQ音乐推荐" : sub,
                    cover, 0, listen, "recommended", null
                ));
            }
        } catch (Exception ignored) {
        }
    }

    private List<Models.Playlist> fetchQishuiRecommendedPlaylistsSync() {
        List<Models.Playlist> modeCards = new ArrayList<>();
        List<Models.Playlist> personal = new ArrayList<>();
        List<Models.Playlist> discover = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();

        // 0. Always expose the 4 Official Qishui Live Feed Modes (默认模式 / 新鲜模式 / DJ模式 / 国风)!
        for (Models.QishuiFeedMode m : Models.QishuiFeedMode.values()) {
            String pid = m.playlistId();
            seenIds.add(pid);
            modeCards.add(new Models.Playlist(
                pid, Models.Platform.QISHUI,
                "汽水 · " + m.label, m.description,
                "", 24, 0, "qishui_mode", null
            ));
        }

        // 1. Logged-in personalized Qishui recommended playlists (unsigned Cookie-only endpoint!)
        if (isQishuiLoggedIn()) {
            try {
                String url = "https://api.qishui.com/luna/me/playlist/recommend?" + qishuiMobileQuery();
                JSONObject res = getJson(url, qishuiMobileHeaders(true));
                parseQishuiPlaylistArray(res.optJSONArray("playlists"), personal, seenIds, "汽水个性定制");
            } catch (Exception ignored) {
            }
        }

        // 2. Official unsigned Qishui discover/mix recommended playlists (larger pool + fresh shuffle!)
        try {
            String url = "https://api.qishui.com/luna/pc/discover/mix?" + qishuiPcQuery();
            JSONObject res = postJson(url, "{\"block_type\":\"discover_playlist\",\"count\":26}", qishuiPcHeaders(true));
            JSONArray blocks = res.optJSONArray("inner_block");
            if (blocks != null) {
                for (int i = 0; i < blocks.length(); i++) {
                    JSONObject b = blocks.optJSONObject(i);
                    if (b == null) continue;
                    JSONArray resources = b.optJSONArray("resources");
                    if (resources == null) continue;
                    for (int r = 0; r < resources.length(); r++) {
                        JSONObject resObj = resources.optJSONObject(r);
                        JSONObject ent = resObj == null ? null : resObj.optJSONObject("entity");
                        JSONObject pl = ent == null ? null : ent.optJSONObject("playlist");
                        if (pl != null) addQishuiPlaylistObject(pl, discover, seenIds, "汽水每日精选");
                    }
                }
            }
        } catch (Exception ignored) {
        }
        java.util.Random rand = new java.util.Random(System.currentTimeMillis() ^ 0x4CF5AD432745937FL);
        Collections.shuffle(personal, rand);
        Collections.shuffle(discover, rand);
        List<Models.Playlist> out = new ArrayList<>(modeCards);
        out.addAll(personal);
        out.addAll(discover);
        return out.size() > 16 ? new ArrayList<>(out.subList(0, 16)) : out;
    }

    private List<Models.Playlist> fetchToplistsSync() throws Exception {
        JSONObject res = getJson(NETEASE_API + "/toplist", mapOf("Referer", NETEASE + "/"));
        List<Models.Playlist> all = parseNeteasePlaylists(res.optJSONArray("list"), "toplist");
        return all.size() > 16 ? new ArrayList<>(all.subList(0, 16)) : all;
    }

    private void hydrateAccountLikedTasteSync() {
        List<Models.Track> collected = new ArrayList<>();
        try {
            if (neteaseCookie().contains("MUSIC_U=")) {
                List<Models.Playlist> ncmPls = loadCachedNeteasePlaylists();
                Models.Playlist liked = findLikedPlaylist(ncmPls);
                if (liked != null && liked.id != null && !liked.id.isEmpty()) {
                    JSONObject res = postNetease(NETEASE_API + "/v6/playlist/detail", mapOf(
                        "id", liked.id,
                        "n", "80",
                        "s", "0",
                        "timestamp", String.valueOf(System.currentTimeMillis())
                    ), true).json;
                    JSONObject pl = res.optJSONObject("playlist");
                    if (pl != null) collected.addAll(parseNeteaseSongs(pl.optJSONArray("tracks")));
                }
            }
        } catch (Exception ignored) {
        }
        if (collected.isEmpty() && isQqLoggedIn()) {
            try {
                Models.Playlist liked = findLikedPlaylist(loadCachedQqPlaylists());
                if (liked != null && liked.id != null && !liked.id.isEmpty()) {
                    collected.addAll(fetchQqPlaylistTracksSync(liked.id));
                }
            } catch (Exception ignored) {
            }
        }
        if (collected.isEmpty() && isQishuiLoggedIn()) {
            try {
                Models.Playlist liked = findLikedPlaylist(loadCachedQishuiPlaylists());
                if (liked != null && liked.id != null && !liked.id.isEmpty()) {
                    collected.addAll(fetchQishuiPlaylistTracksSync(liked.id));
                }
            } catch (Exception ignored) {
            }
        }
        if (!collected.isEmpty()) {
            recordAccountTasteSeeds(collected);
        }
    }

    private static Models.Playlist findLikedPlaylist(List<Models.Playlist> list) {
        if (list == null || list.isEmpty()) return null;
        for (Models.Playlist p : list) {
            if (p != null && p.name != null && (p.name.contains("喜欢") || p.subtitle.contains("红心"))) {
                return p;
            }
        }
        return list.get(0);
    }

    private List<Models.Track> fetchNeteaseSimilarSongsSync(String songId) {
        List<Models.Track> out = new ArrayList<>();
        if (songId == null || songId.isEmpty()) return out;
        try {
            JSONObject res = postNetease(NETEASE_API + "/v1/discovery/simiSong", mapOf(
                "songid", songId,
                "limit", "8",
                "offset", "0"
            ), true).json;
            out.addAll(parseNeteaseSongs(res.optJSONArray("songs")));
        } catch (Exception ignored) {
        }
        return out;
    }

    private List<Models.Track> fetchPersonalizedNewSongsSync() throws Exception {
        java.util.Random rand = new java.util.Random(System.currentTimeMillis() ^ 0x243F6A8885A308D3L);
        List<Models.Track> out = new ArrayList<>();
        Set<String> seenKeys = new HashSet<>();

        // 1. Similar tracks directly seeded from the user's liked songs (NetEase collaborative filtering)
        List<Models.Track> likedPool = new ArrayList<>(getLikedTracks());
        likedPool.addAll(loadAccountLikedSampleTracks());
        Set<String> likedIds = new HashSet<>();
        for (Models.Track lt : likedPool) {
            if (lt != null && lt.name != null) {
                likedIds.add((lt.name + "|" + lt.artist).toLowerCase(java.util.Locale.ROOT));
            }
        }
        if (!likedPool.isEmpty()) {
            Collections.shuffle(likedPool, rand);
            int simiTries = 0;
            for (Models.Track seed : likedPool) {
                if (seed != null && seed.platform == Models.Platform.NETEASE && seed.platformId != null && !seed.platformId.isEmpty()) {
                    for (Models.Track simi : fetchNeteaseSimilarSongsSync(seed.platformId)) {
                        String k = (simi.name + "|" + simi.artist).toLowerCase(java.util.Locale.ROOT);
                        if (!likedIds.contains(k) && seenKeys.add(k)) out.add(simi);
                    }
                    if (++simiTries >= 2 || out.size() >= 10) break;
                }
            }
        }

        // 2. Real logged-in account personal feeds (NetEase Daily / Radar, QQ Guess, Qishui Feed)
        if (neteaseCookie().contains("MUSIC_U=")) {
            try {
                for (Models.Track t : fetchDailyOrHotSongsSync()) {
                    String k = (t.name + "|" + t.artist).toLowerCase(java.util.Locale.ROOT);
                    if (seenKeys.add(k)) out.add(t);
                }
            } catch (Exception ignored) {
            }
        }
        if (isQqLoggedIn()) {
            for (Models.Track t : fetchQqGuessYouLikeSync()) {
                String k = (t.name + "|" + t.artist).toLowerCase(java.util.Locale.ROOT);
                if (seenKeys.add(k)) out.add(t);
            }
        }
        if (isQishuiLoggedIn()) {
            for (Models.Track t : fetchQishuiFeedTracksSync(Models.QishuiFeedMode.DEFAULT)) {
                String k = (t.name + "|" + t.artist).toLowerCase(java.util.Locale.ROOT);
                if (seenKeys.add(k)) out.add(t);
            }
        }

        // 3. Supplement with tracks by the user's liked/recent favorite artists
        if (out.size() < 9) {
            List<String> seeds = extractTasteSeedArtists(rand);
            for (int i = 0; i < Math.min(3, seeds.size()) && out.size() < 15; i++) {
                String artist = seeds.get(i);
                try {
                    List<Models.Track> found = searchNeteaseSync(artist, 6);
                    if (found.isEmpty()) found = searchQqSync(artist, 6);
                    for (Models.Track t : found) {
                        String k = (t.name + "|" + t.artist).toLowerCase(java.util.Locale.ROOT);
                        if (seenKeys.add(k)) out.add(t);
                    }
                } catch (Exception ignored) {
                }
            }
        }

        // 4. Only fall back to generic new songs / hot chart when user has no account feeds or history
        if (out.isEmpty()) {
            try {
                JSONObject res = postNetease(NETEASE_API + "/personalized/newsong", mapOf(
                    "limit", "24",
                    "areaId", "0",
                    "timestamp", String.valueOf(System.currentTimeMillis())
                ), true).json;
                JSONArray arr = res.optJSONArray("result");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject item = arr.optJSONObject(i);
                        if (item == null) continue;
                        JSONObject song = item.optJSONObject("song");
                        if (song != null) {
                            Models.Track parsed = Models.Track.fromNetease(song);
                            String pic = optCleanString(item, "picUrl");
                            if (!pic.isEmpty() && parsed.coverUrl.isEmpty()) {
                                parsed = new Models.Track(
                                    parsed.id, parsed.platform, parsed.platformId, parsed.name, parsed.artist,
                                    parsed.album, pic + "?param=500y500", parsed.durationMs, parsed.fee, parsed.extraId, null
                                );
                            }
                            out.add(parsed);
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
        if (out.isEmpty()) {
            out.addAll(fetchQqToplistSync(26, 15));
        }
        if (out.isEmpty()) {
            return out;
        }
        Collections.shuffle(out, rand);
        return out.size() > 15 ? new ArrayList<>(out.subList(0, 15)) : out;
    }

    void fetchExplorePlaylists(String category, Callback<List<Models.Playlist>> cb) {
        run(cb, () -> {
            String cat = (category == null || category.isEmpty()) ? "全部" : category;
            JSONObject res = postNetease(NETEASE_API + "/playlist/highquality/list", mapOf(
                "cat", cat,
                "limit", "18"
            ), false).json;
            List<Models.Playlist> list = parseNeteasePlaylists(res.optJSONArray("playlists"), "explore");
            if (list.isEmpty()) {
                JSONObject fallback = postNetease(NETEASE_API + "/playlist/list", mapOf(
                    "cat", cat,
                    "order", "hot",
                    "limit", "18",
                    "offset", "0"
                ), false).json;
                list = parseNeteasePlaylists(fallback.optJSONArray("playlists"), "explore");
            }
            return list;
        });
    }

    static boolean isDynamicFeedPlaylist(Models.Playlist playlist) {
        if (playlist == null || playlist.id == null) return false;
        String id = playlist.id;
        return "qq_radar".equals(id)
            || "qq_guess".equals(id)
            || "qishui_radar".equals(id)
            || "daily".equals(id)
            || id.startsWith("qishui_mode:")
            || ("3136952023".equals(id) && playlist.platform == Models.Platform.NETEASE);
    }

    static boolean isQishuiModePlaylist(Models.Playlist playlist) {
        if (playlist == null || playlist.id == null) return false;
        return "qishui_radar".equals(playlist.id) || playlist.id.startsWith("qishui_mode:");
    }

    void fetchPlaylistTracks(Models.Playlist playlist, Callback<List<Models.Track>> cb) {
        fetchPlaylistTracks(playlist, false, cb);
    }

    void fetchPlaylistTracks(Models.Playlist playlist, boolean forceRefresh, Callback<List<Models.Track>> cb) {
        if (playlist == null) {
            cb.onSuccess(Collections.emptyList());
            return;
        }
        boolean dynamic = isDynamicFeedPlaylist(playlist);
        if (!forceRefresh && !dynamic && !playlist.preloadedTracks.isEmpty()) {
            cb.onSuccess(new ArrayList<>(playlist.preloadedTracks));
            return;
        }
        String cacheKey = playlist.platform.id + ":" + playlist.id;
        if (!forceRefresh && !dynamic) {
            CachedTracks cached = playlistTracksCache.get(cacheKey);
            if (cached != null && (SystemClock.uptimeMillis() - cached.savedAtMs) < 300_000L && !cached.tracks.isEmpty()) {
                cb.onSuccess(new ArrayList<>(cached.tracks));
                return;
            }
        }
        run(cb, () -> {
            List<Models.Track> result;
            if ("qq_guess".equals(playlist.id)) {
                result = fetchQqGuessYouLikeSync();
            } else if ("qq_radar".equals(playlist.id)) {
                result = fetchQqPersonalRadarSync();
            } else if ("qishui_radar".equals(playlist.id)) {
                result = fetchQishuiFeedTracksSync(getQishuiFeedMode());
            } else if (playlist.id.startsWith("qishui_mode:")) {
                Models.QishuiFeedMode mode = Models.QishuiFeedMode.fromId(playlist.id.substring("qishui_mode:".length()));
                result = fetchQishuiFeedTracksSync(mode);
            } else if ("daily".equals(playlist.id)) {
                result = fetchDailyOrHotSongsSync();
            } else if ("3136952023".equals(playlist.id) && playlist.platform == Models.Platform.NETEASE) {
                result = fetchNeteasePersonalRadarSync(forceRefresh);
            } else if (playlist.platform == Models.Platform.QQ) {
                result = fetchQqPlaylistTracksSync(playlist.id);
            } else if (playlist.platform == Models.Platform.QISHUI) {
                result = fetchQishuiPlaylistTracksSync(playlist.id);
            } else {
                JSONObject res = postNetease(NETEASE_API + "/v6/playlist/detail", mapOf(
                    "id", playlist.id,
                    "n", "120",
                    "s", "0",
                    "timestamp", String.valueOf(System.currentTimeMillis())
                ), true).json;
                JSONObject pl = res.optJSONObject("playlist");
                JSONArray tracks = pl == null ? null : pl.optJSONArray("tracks");
                result = parseNeteaseSongs(tracks);
            }
            if (result != null && !result.isEmpty()) {
                if (!dynamic) {
                    playlistTracksCache.put(cacheKey, new CachedTracks(result, SystemClock.uptimeMillis()));
                }
                if (playlist.name != null && (playlist.name.contains("喜欢") || playlist.subtitle.contains("红心"))) {
                    recordAccountTasteSeeds(result);
                }
            }
            return result == null ? Collections.emptyList() : result;
        });
    }

    // ---- 3-Platform Live Real-Time Radars + QQ Guess You Like + Qishui Official 4 Modes ----

    /**
     * QQ Music Official Live「猜你喜欢」Radio (pf.radiosvr / GetRadiosonglist, id=99):
     * Calls QQ's real-time personalized radio server with QQ Cookie when logged in, returning a
     * fresh live batch every single time it is opened or refreshed!
     */
    private List<Models.Track> fetchQqGuessYouLikeSync() {
        List<Models.Track> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        fetchQqRadioBatchInto(99, 1, 25, out, seen);
        if (out.size() < 20) {
            fetchQqRadioBatchInto(99, 0, 20, out, seen);
        }
        if (out.size() < 10) {
            // Fallback to QQ Hot New if network/radio momentarily returns thin batch
            for (Models.Track t : fetchQqToplistSync(4, 20)) {
                if (seen.add(t.id)) out.add(t);
            }
        }
        return out;
    }

    private void fetchQqRadioBatchInto(int radioId, int firstPlay, int num, List<Models.Track> out, Set<String> seen) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("comm", new JSONObject()
                .put("ct", 24)
                .put("cv", 0)
                .put("uin", isQqLoggedIn() ? getQqUin() : "0"));
            payload.put("guess", new JSONObject()
                .put("module", "pf.radiosvr")
                .put("method", "GetRadiosonglist")
                .put("param", new JSONObject()
                    .put("id", radioId)
                    .put("firstplay", firstPlay)
                    .put("num", num)));
            Map<String, String> headers = mapOf("Referer", "https://y.qq.com/");
            if (isQqLoggedIn()) headers.put("Cookie", qqCookieHeader());
            JSONObject res = postJson(QQ_MUSICU, payload.toString(), headers);
            JSONObject guess = res.optJSONObject("guess");
            JSONObject data = guess == null ? null : guess.optJSONObject("data");
            JSONArray list = data == null ? null : data.optJSONArray("track_list");
            if (list == null) return;
            for (int i = 0; i < list.length(); i++) {
                JSONObject item = list.optJSONObject(i);
                if (item == null) continue;
                String mid = optCleanString(item, "mid");
                if (mid.isEmpty()) mid = optCleanString(item, "songmid");
                if (mid.isEmpty()) continue;
                String tid = "qq:" + mid;
                if (!seen.add(tid)) continue;
                String name = optCleanString(item, "title");
                if (name.isEmpty()) name = optCleanString(item, "name");
                JSONArray singers = item.optJSONArray("singer");
                StringBuilder artistSb = new StringBuilder();
                if (singers != null) {
                    for (int s = 0; s < singers.length(); s++) {
                        JSONObject sg = singers.optJSONObject(s);
                        String sn = sg == null ? "" : optCleanString(sg, "name");
                        if (sn.isEmpty()) continue;
                        if (artistSb.length() > 0) artistSb.append(" / ");
                        artistSb.append(sn);
                    }
                }
                JSONObject alb = item.optJSONObject("album");
                String albumName = alb == null ? "" : optCleanString(alb, "name");
                String albumMid = alb == null ? "" : optCleanString(alb, "mid");
                String cover = albumMid.isEmpty() ? "" :
                    "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + albumMid + ".jpg";
                long durMs = item.optLong("interval", 0) * 1000L;
                out.add(new Models.Track(
                    tid, Models.Platform.QQ, mid,
                    name.isEmpty() ? "未知歌曲" : name,
                    artistSb.length() == 0 ? "未知歌手" : artistSb.toString(),
                    albumName, cover, durMs, 0, albumMid, null
                ));
            }
        } catch (Exception ignored) {
        }
    }

    private List<Models.Track> fetchQqPersonalRadarSync() {
        // Real-time QQ Personalized Radio (id=99) — genuinely refreshes live every open!
        List<Models.Track> out = fetchQqGuessYouLikeSync();
        if (out.size() >= 18) return out;
        Set<String> seen = new HashSet<>();
        for (Models.Track t : out) seen.add(t.id);
        Future<List<Models.Track>> f4 = subExecutor.submit(() -> fetchQqToplistSync(4, 16));
        Future<List<Models.Track>> f27 = subExecutor.submit(() -> fetchQqToplistSync(27, 12));
        for (Models.Track t : safeFuture(f4, Collections.emptyList(), 6)) {
            if (seen.add(t.id)) out.add(t);
        }
        for (Models.Track t : safeFuture(f27, Collections.emptyList(), 6)) {
            if (seen.add(t.id)) out.add(t);
        }
        return out;
    }

    private List<Models.Track> fetchQqToplistSync(int topId, int count) {
        List<Models.Track> out = new ArrayList<>();
        try {
            String url = "https://c.y.qq.com/v8/fcg-bin/fcg_v8_toplist_cp.fcg?topid=" + topId
                + "&format=json&inCharset=utf8&outCharset=utf-8&song_begin=0&song_num=" + count;
            JSONObject res = getJson(url, mapOf("Referer", "https://y.qq.com/"));
            JSONArray list = res.optJSONArray("songlist");
            if (list == null) return out;
            for (int i = 0; i < list.length(); i++) {
                JSONObject entry = list.optJSONObject(i);
                JSONObject item = entry == null ? null : entry.optJSONObject("data");
                if (item == null) continue;
                String mid = optCleanString(item, "songmid");
                if (mid.isEmpty()) continue;
                String name = optCleanString(item, "songname");
                JSONArray singers = item.optJSONArray("singer");
                StringBuilder artistSb = new StringBuilder();
                if (singers != null) {
                    for (int s = 0; s < singers.length(); s++) {
                        JSONObject sg = singers.optJSONObject(s);
                        String sn = sg == null ? "" : optCleanString(sg, "name");
                        if (sn.isEmpty()) continue;
                        if (artistSb.length() > 0) artistSb.append(" / ");
                        artistSb.append(sn);
                    }
                }
                String albumName = optCleanString(item, "albumname");
                String albumMid = optCleanString(item, "albummid");
                String cover = albumMid.isEmpty() ? "" :
                    "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + albumMid + ".jpg";
                long durMs = item.optLong("interval", 0) * 1000L;
                out.add(new Models.Track(
                    "qq:" + mid, Models.Platform.QQ, mid,
                    name.isEmpty() ? "未知歌曲" : name,
                    artistSb.length() == 0 ? "未知歌手" : artistSb.toString(),
                    albumName, cover, durMs, 0, albumMid, null
                ));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private List<Models.Track> fetchNeteasePersonalRadarSync(boolean shuffleRefresh) {
        List<Models.Track> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        boolean loggedIn = neteaseCookie().contains("MUSIC_U=");
        // When user explicitly taps refresh & is logged in, prepend live Personal FM songs first!
        if (shuffleRefresh && loggedIn) {
            try {
                for (int r = 0; r < 2; r++) {
                    JSONObject fm = postNetease(NETEASE_API + "/v1/radio/get", mapOf(
                        "timestamp", String.valueOf(System.currentTimeMillis() + r)
                    ), true).json;
                    for (Models.Track t : parseNeteaseSongs(fm.optJSONArray("data"))) {
                        if (seen.add(t.id)) out.add(t);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        try {
            JSONObject res = postNetease(NETEASE_API + "/v6/playlist/detail", mapOf(
                "id", "3136952023",
                "n", "60",
                "s", "0",
                "timestamp", String.valueOf(System.currentTimeMillis())
            ), true).json;
            JSONObject pl = res.optJSONObject("playlist");
            List<Models.Track> radar = parseNeteaseSongs(pl == null ? null : pl.optJSONArray("tracks"));
            if (shuffleRefresh) Collections.shuffle(radar, new java.util.Random(System.currentTimeMillis()));
            for (Models.Track t : radar) {
                if (seen.add(t.id)) out.add(t);
            }
        } catch (Exception ignored) {
        }
        if (out.size() < 20 && loggedIn) {
            try {
                JSONObject res = postNetease(NETEASE_API + "/v3/discovery/recommend/songs", mapOf(
                    "timestamp", String.valueOf(System.currentTimeMillis())
                ), true).json;
                JSONObject data = res.optJSONObject("data");
                for (Models.Track t : parseNeteaseSongs(data == null ? null : data.optJSONArray("dailySongs"))) {
                    if (seen.add(t.id)) out.add(t);
                }
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    /**
     * Qishui Music Official Real-Time Feed (/luna/pc/feed/song-tab) matching official Qishui Music modes:
     * - DEFAULT: 官方默认推荐 (no feed_preference)
     * - FRESH:   官方新鲜模式 (feed_preference.preference_mode = "fresh")
     * - DJ:      官方 DJ 模式 (feed_preference.scene_mode_id = 7)
     * - GUOFENG: 官方国风     (feed_preference.scene_mode_id = 12)
     */
    private List<Models.Track> fetchQishuiFeedTracksSync(Models.QishuiFeedMode mode) {
        Models.QishuiFeedMode safeMode = mode == null ? Models.QishuiFeedMode.DEFAULT : mode;
        List<Models.Track> out = new ArrayList<>();
        Set<String> seenTrackIds = new HashSet<>();

        // Pull 2 live batches from official /luna/pc/feed/song-tab so every open/refresh yields 20-30 real-time songs!
        for (int batch = 0; batch < 2 && out.size() < 24; batch++) {
            try {
                JSONObject payload = new JSONObject();
                payload.put("count", 20);
                payload.put("is_first_request", batch == 0);
                if (batch > 0) payload.put("is_did_first_request", true);
                payload.put("full_media", true);

                // Report recently played Qishui tracks so official feed avoids duplicates!
                JSONArray played = new JSONArray();
                int reported = 0;
                for (Models.Track t : out) {
                    if (t.platform == Models.Platform.QISHUI && !t.platformId.isEmpty()) {
                        played.put(new JSONObject()
                            .put("media_id", t.platformId)
                            .put("media_type", "track")
                            .put("duration", Math.max(1000L, t.durationMs)));
                        if (++reported >= 15) break;
                    }
                }
                if (reported == 0) {
                    for (Models.Track t : getRecentTracks()) {
                        if (t != null && t.platform == Models.Platform.QISHUI && !t.platformId.isEmpty()) {
                            played.put(new JSONObject()
                                .put("media_id", t.platformId)
                                .put("media_type", "track")
                                .put("duration", Math.max(1000L, t.durationMs)));
                            if (++reported >= 12) break;
                        }
                    }
                }
                if (played.length() > 0) {
                    payload.put("played_media", played);
                }

                if (safeMode.sceneModeId > 0) {
                    payload.put("feed_preference", new JSONObject().put("scene_mode_id", safeMode.sceneModeId));
                    payload.put("feed_counts", new JSONObject().put("mix_session_count", 1));
                } else if (!safeMode.preferenceMode.isEmpty()) {
                    payload.put("feed_preference", new JSONObject().put("preference_mode", safeMode.preferenceMode));
                    payload.put("feed_counts", new JSONObject().put("mix_session_count", 1));
                }

                String url = "https://api.qishui.com/luna/pc/feed/song-tab?" + qishuiPcQuery();
                Map<String, String> headers = qishuiPcHeaders(true);
                headers.put("Origin", "https://music.douyin.com");
                headers.put("Referer", "https://music.douyin.com/");
                JSONObject res = postJson(url, payload.toString(), headers);
                int added = parseQishuiMediaResources(res, out, seenTrackIds);
                if (added == 0) break;
            } catch (Exception ignored) {
                break;
            }
        }

        // Resilient fallback ONLY if official song-tab was completely unreachable
        if (out.size() < 8) {
            List<Models.Track> fallback = fetchQishuiPersonalRadarFallbackSync();
            for (Models.Track t : fallback) {
                if (seenTrackIds.add(t.platformId.isEmpty() ? t.id : t.platformId)) out.add(t);
            }
        }
        return out;
    }

    private List<Models.Track> fetchQishuiPersonalRadarFallbackSync() {
        List<Models.Playlist> seeds = new ArrayList<>();
        Set<String> seenPl = new HashSet<>();
        if (isQishuiLoggedIn()) {
            try {
                String url = "https://api.qishui.com/luna/me/playlist/recommend?" + qishuiMobileQuery();
                JSONObject res = getJson(url, qishuiMobileHeaders(true));
                parseQishuiPlaylistArray(res.optJSONArray("playlists"), seeds, seenPl, "汽水私人雷达");
            } catch (Exception ignored) {
            }
        }
        if (seeds.size() < 3) {
            try {
                String url = "https://api.qishui.com/luna/pc/discover/mix?" + qishuiPcQuery();
                JSONObject res = postJson(url, "{\"block_type\":\"daily_mix\",\"count\":10}", qishuiPcHeaders(true));
                JSONArray blocks = res.optJSONArray("inner_block");
                if (blocks != null) {
                    for (int i = 0; i < blocks.length(); i++) {
                        JSONObject b = blocks.optJSONObject(i);
                        JSONArray resources = b == null ? null : b.optJSONArray("resources");
                        if (resources == null) continue;
                        for (int r = 0; r < resources.length(); r++) {
                            JSONObject ro = resources.optJSONObject(r);
                            JSONObject ent = ro == null ? null : ro.optJSONObject("entity");
                            JSONObject pl = ent == null ? null : ent.optJSONObject("playlist");
                            if (pl != null) addQishuiPlaylistObject(pl, seeds, seenPl, "汽水私人雷达");
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
        List<Future<List<Models.Track>>> futures = new ArrayList<>();
        int pick = Math.min(3, seeds.size());
        for (int i = 0; i < pick; i++) {
            final String pid = seeds.get(i).id;
            futures.add(subExecutor.submit(() -> fetchQishuiPlaylistTracksSync(pid)));
        }
        List<Models.Track> out = new ArrayList<>();
        Set<String> seenTracks = new HashSet<>();
        for (Future<List<Models.Track>> f : futures) {
            for (Models.Track t : safeFuture(f, Collections.<Models.Track>emptyList(), 6)) {
                if (seenTracks.add(t.id)) out.add(t);
            }
        }
        return out;
    }

    private List<Models.Track> fetchQqPlaylistTracksSync(String disstid) throws Exception {
        String url = "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1&onlysong=0&disstid="
            + URLEncoder.encode(disstid, "UTF-8") + "&format=json&inCharset=utf8&outCharset=utf-8";
        Map<String, String> headers = mapOf("Referer", "https://y.qq.com/");
        if (isQqLoggedIn()) headers.put("Cookie", qqCookieHeader());
        JSONObject res = getJson(url, headers);
        JSONArray cdlist = res.optJSONArray("cdlist");
        List<Models.Track> out = new ArrayList<>();
        if (cdlist == null || cdlist.length() == 0) return out;
        JSONArray songs = cdlist.optJSONObject(0).optJSONArray("songlist");
        if (songs == null) return out;
        for (int i = 0; i < songs.length(); i++) {
            JSONObject item = songs.optJSONObject(i);
            if (item == null) continue;
            String mid = optCleanString(item, "songmid");
            if (mid.isEmpty()) mid = optCleanString(item, "mid");
            if (mid.isEmpty()) continue;
            String name = optCleanString(item, "songname");
            if (name.isEmpty()) name = optCleanString(item, "name");
            JSONArray singers = item.optJSONArray("singer");
            StringBuilder artistSb = new StringBuilder();
            if (singers != null) {
                for (int s = 0; s < singers.length(); s++) {
                    JSONObject sg = singers.optJSONObject(s);
                    if (sg == null) continue;
                    String sn = optCleanString(sg, "name");
                    if (sn.isEmpty()) continue;
                    if (artistSb.length() > 0) artistSb.append(" / ");
                    artistSb.append(sn);
                }
            }
            String albumName = optCleanString(item, "albumname");
            String albumMid = optCleanString(item, "albummid");
            String cover = albumMid.isEmpty() ? "" :
                "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + albumMid + ".jpg";
            long durMs = item.optLong("interval", 0) * 1000L;
            out.add(new Models.Track(
                "qq:" + mid, Models.Platform.QQ, mid,
                name.isEmpty() ? "未知歌曲" : name,
                artistSb.length() == 0 ? "未知歌手" : artistSb.toString(),
                albumName, cover, durMs, 0, albumMid, null
            ));
        }
        return out;
    }

    void fetchDailyOrHotSongs(Callback<List<Models.Track>> cb) {
        run(cb, this::fetchDailyOrHotSongsSync);
    }

    private List<Models.Track> fetchDailyOrHotSongsSync() throws Exception {
        if (!neteaseCookie().isEmpty()) {
            try {
                JSONObject res = postNetease(NETEASE_API + "/v3/discovery/recommend/songs", mapOf(
                    "timestamp", String.valueOf(System.currentTimeMillis())
                ), true).json;
                JSONObject data = res.optJSONObject("data");
                JSONArray daily = data == null ? null : data.optJSONArray("dailySongs");
                List<Models.Track> tracks = parseNeteaseSongs(daily);
                if (!tracks.isEmpty()) return tracks;
            } catch (Exception ignored) {
            }
        }
        JSONObject res = postNetease(NETEASE_API + "/v6/playlist/detail", mapOf(
            "id", "19723756",
            "n", "40",
            "s", "0"
        ), false).json;
        JSONObject pl = res.optJSONObject("playlist");
        return parseNeteaseSongs(pl == null ? null : pl.optJSONArray("tracks"));
    }

    void fetchPersonalFmSongs(Callback<List<Models.Track>> cb) {
        run(cb, () -> {
            if (!neteaseCookie().isEmpty()) {
                try {
                    JSONObject res = postNetease(NETEASE_API + "/v1/radio/get", mapOf(
                        "timestamp", String.valueOf(System.currentTimeMillis())
                    ), true).json;
                    List<Models.Track> fm = parseNeteaseSongs(res.optJSONArray("data"));
                    if (!fm.isEmpty()) return fm;
                } catch (Exception ignored) {
                }
            }
            JSONObject res = postNetease(NETEASE_API + "/v6/playlist/detail", mapOf(
                "id", "3778678",
                "n", "50",
                "s", "0"
            ), false).json;
            JSONObject pl = res.optJSONObject("playlist");
            List<Models.Track> list = parseNeteaseSongs(pl == null ? null : pl.optJSONArray("tracks"));
            Collections.shuffle(list);
            return list;
        });
    }

    // ---- Multi-Platform Aggregate Search (Original-First Smart Ranking!) ----

    void searchAggregate(String query, Models.Platform filter, Callback<List<Models.Track>> cb) {
        run(cb, () -> {
            String q = query == null ? "" : query.trim();
            if (q.isEmpty()) return Collections.emptyList();

            if (filter == Models.Platform.NETEASE) return rankSearchResults(q, searchNeteaseSync(q, 24));
            if (filter == Models.Platform.QQ) return rankSearchResults(q, searchQqSync(q, 24));
            if (filter == Models.Platform.KUWO) return rankSearchResults(q, searchKuwoSync(q, 24));
            if (filter == Models.Platform.KUGOU) return rankSearchResults(q, searchKugouSync(q, 24));

            // Parallel search across all 4 platforms on isolated subExecutor
            Future<List<Models.Track>> fQq = subExecutor.submit(() -> searchQqSync(q, 14));
            Future<List<Models.Track>> fNcm = subExecutor.submit(() -> searchNeteaseSync(q, 14));
            Future<List<Models.Track>> fKg = subExecutor.submit(() -> searchKugouSync(q, 10));
            Future<List<Models.Track>> fKw = subExecutor.submit(() -> searchKuwoSync(q, 10));

            List<Models.Track> combined = new ArrayList<>();
            combined.addAll(safeFuture(fQq, Collections.emptyList(), 10));
            combined.addAll(safeFuture(fNcm, Collections.emptyList(), 10));
            combined.addAll(safeFuture(fKg, Collections.emptyList(), 10));
            combined.addAll(safeFuture(fKw, Collections.emptyList(), 10));
            return rankSearchResults(q, combined);
        });
    }

    /**
     * Ranks authentic original studio recordings at #1 and suppresses fake covers
     * (like NetEase "晴天 (原唱 周杰伦) - RyaVocal") and KTV instrumentals!
     */
    private List<Models.Track> rankSearchResults(String query, List<Models.Track> raw) {
        if (raw == null || raw.isEmpty()) return Collections.emptyList();
        String normQuery = normalizeKeepBrackets(query);
        String[] queryTokens = query.trim().toLowerCase(Locale.ROOT).split("\\s+");
        boolean userWantsDerivative = isCoverOrDerivative(query);

        // Compute cross-platform consensus: count how many DISTINCT platforms list (title, primaryArtist)
        Map<String, Set<Models.Platform>> consensus = new HashMap<>();
        for (Models.Track t : raw) {
            if (isCoverOrDerivative(t.name)) continue;
            String key = normalizeKey(t.name) + "|" + normalizeKey(primaryArtistOf(t.artist));
            if (key.startsWith("|") || key.endsWith("|")) continue;
            Set<Models.Platform> set = consensus.get(key);
            if (set == null) {
                set = new HashSet<>();
                consensus.put(key, set);
            }
            set.add(t.platform);
        }

        List<ScoredTrack> scored = new ArrayList<>(raw.size());
        for (int i = 0; i < raw.size(); i++) {
            Models.Track t = raw.get(i);
            int score = 0;
            String titleClean = normalizeKey(t.name);
            String titleFull = normalizeKeepBrackets(t.name);
            String artistNorm = normalizeKeepBrackets(t.artist);
            String primaryArtist = normalizeKey(primaryArtistOf(t.artist));

            // 1. Exact title match with query
            if (!titleClean.isEmpty() && titleClean.equals(normQuery)) {
                score += 210;
            } else if (!titleFull.isEmpty() && normQuery.contains(titleClean) && !titleClean.isEmpty()) {
                score += 140;
            } else if (!titleClean.isEmpty() && titleClean.contains(normQuery)) {
                score += 95;
            }

            // Token matching (handles "晴天 周杰伦" or "周杰伦 晴天")
            int matchedTokens = 0;
            for (String tok : queryTokens) {
                String nt = normalizeKeepBrackets(tok);
                if (nt.isEmpty()) continue;
                if (titleFull.contains(nt) || artistNorm.contains(nt)) {
                    matchedTokens++;
                }
            }
            score += matchedTokens * 55;

            // 2. Cross-platform consensus bonus (authentic original artist appears across QQ + KuGou/NetEase!)
            String cKey = titleClean + "|" + primaryArtist;
            Set<Models.Platform> agreeingPlatforms = consensus.get(cKey);
            if (agreeingPlatforms != null && agreeingPlatforms.size() >= 2) {
                score += 135 * (agreeingPlatforms.size() - 1);
            }

            // 3. Massive penalty for covers, "原唱 xxx" fake uploads, KTV instrumentals, DJ/remixes
            if (!userWantsDerivative && isCoverOrDerivative(t.name)) {
                score -= 340;
            }
            if (!userWantsDerivative && isLiveVersion(t.name)) {
                score -= 75;
            }

            // 4. Studio quality metadata signals
            if (!t.album.isEmpty()) score += 28;
            if (!t.coverUrl.isEmpty()) score += 22;
            if (t.durationMs >= 110_000L && t.durationMs <= 420_000L) score += 25;
            else if (t.durationMs > 0 && t.durationMs < 75_000L) score -= 90;

            // 5. Catalog authority tie-breaker (QQ & NetEase originals have best covers/metadata)
            if (t.platform == Models.Platform.QQ) score += 24;
            else if (t.platform == Models.Platform.NETEASE) score += 20;
            else if (t.platform == Models.Platform.KUGOU) score += 12;

            // Preserve slight ordering bonus from platform's own top rank
            score -= Math.min(20, i % 14);
            scored.add(new ScoredTrack(t, score));
        }

        Collections.sort(scored, (a, b) -> Integer.compare(b.score, a.score));
        List<Models.Track> out = new ArrayList<>(scored.size());
        for (ScoredTrack st : scored) out.add(st.track);
        return out;
    }

    private static final class ScoredTrack {
        final Models.Track track;
        final int score;

        ScoredTrack(Models.Track track, int score) {
            this.track = track;
            this.score = score;
        }
    }

    private List<Models.Track> searchNeteaseSync(String query, int limit) throws Exception {
        JSONObject res = postNetease(NETEASE_API + "/cloudsearch/pc", mapOf(
            "s", query,
            "type", "1",
            "limit", String.valueOf(limit),
            "offset", "0",
            "total", "true"
        ), false).json;
        JSONObject result = res.optJSONObject("result");
        JSONArray songs = result == null ? null : result.optJSONArray("songs");
        if (songs == null) {
            res = postNetease(NETEASE_API + "/search/get", mapOf(
                "s", query,
                "type", "1",
                "limit", String.valueOf(limit),
                "offset", "0"
            ), false).json;
            result = res.optJSONObject("result");
            songs = result == null ? null : result.optJSONArray("songs");
        }
        return parseNeteaseSongs(songs);
    }

    private List<Models.Track> searchQqSync(String query, int limit) throws Exception {
        JSONObject payload = new JSONObject();
        payload.put("comm", new JSONObject().put("ct", "19").put("cv", "1859").put("uin", isQqLoggedIn() ? getQqUin() : "0"));
        JSONObject param = new JSONObject()
            .put("grp", 1)
            .put("num_per_page", limit)
            .put("page_num", 1)
            .put("query", query)
            .put("search_type", 0);
        payload.put("req", new JSONObject()
            .put("module", "music.search.SearchCgiService")
            .put("method", "DoSearchForQQMusicDesktop")
            .put("param", param));

        JSONObject res = postJson(QQ_MUSICU, payload.toString(), mapOf("Referer", "https://y.qq.com/"));
        JSONObject req = res.optJSONObject("req");
        JSONObject data = req == null ? null : req.optJSONObject("data");
        JSONObject body = data == null ? null : data.optJSONObject("body");
        JSONObject song = body == null ? null : body.optJSONObject("song");
        JSONArray list = song == null ? null : song.optJSONArray("list");

        List<Models.Track> out = new ArrayList<>();
        if (list == null) return out;
        for (int i = 0; i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if (item == null) continue;
            String mid = optCleanString(item, "mid");
            if (mid.isEmpty()) continue;
            String name = optCleanString(item, "name");
            JSONArray singers = item.optJSONArray("singer");
            StringBuilder artistSb = new StringBuilder();
            if (singers != null) {
                for (int s = 0; s < singers.length(); s++) {
                    JSONObject sg = singers.optJSONObject(s);
                    if (sg == null) continue;
                    String sn = optCleanString(sg, "name");
                    if (sn.isEmpty()) continue;
                    if (artistSb.length() > 0) artistSb.append(" / ");
                    artistSb.append(sn);
                }
            }
            JSONObject album = item.optJSONObject("album");
            String albumName = album == null ? "" : optCleanString(album, "name");
            String albumMid = album == null ? "" : optCleanString(album, "mid");
            String cover = albumMid.isEmpty() ? "" :
                "https://y.gtimg.cn/music/photo_new/T002R500x500M000" + albumMid + ".jpg";
            long durMs = item.optLong("interval", 0) * 1000L;
            JSONObject pay = item.optJSONObject("pay");
            int fee = (pay != null && pay.optInt("pay_play", 0) > 0) ? 1 : 0;
            JSONObject fileObj = item.optJSONObject("file");
            String mediaMid = fileObj == null ? "" : optCleanString(fileObj, "media_mid");
            out.add(new Models.Track(
                "qq:" + mid,
                Models.Platform.QQ,
                mid,
                name.isEmpty() ? "未知歌曲" : name,
                artistSb.length() == 0 ? "未知歌手" : artistSb.toString(),
                albumName,
                cover,
                durMs,
                fee,
                mediaMid.isEmpty() ? mid : mediaMid,
                null
            ));
        }
        return out;
    }

    private List<Models.Track> searchKuwoSync(String query, int limit) throws Exception {
        String url = "http://search.kuwo.cn/r.s?all=" + URLEncoder.encode(query, "UTF-8")
            + "&ft=music&rformat=json&encoding=utf8&rn=" + limit + "&pn=0";
        String raw = getText(url, null);
        JSONObject root = parseKuwoPseudoJson(raw);
        JSONArray list = root == null ? null : root.optJSONArray("abslist");
        List<Models.Track> out = new ArrayList<>();
        if (list == null) return out;
        for (int i = 0; i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if (item == null) continue;
            String musicRid = optCleanString(item, "MUSICRID");
            String rid = musicRid.replace("MUSIC_", "").trim();
            if (rid.isEmpty()) continue;
            String name = htmlDecode(item.optString("SONGNAME", item.optString("NAME", "未知歌曲")));
            String artist = htmlDecode(item.optString("ARTIST", "未知歌手")).replace("&", " / ");
            String album = htmlDecode(item.optString("ALBUM", ""));
            long durMs = parseLongSafe(item.optString("DURATION", "0")) * 1000L;
            String pic = optCleanString(item, "hts_MVPIC");
            if (pic.isEmpty()) {
                String shortPic = optCleanString(item, "web_albumpic_short");
                if (!shortPic.isEmpty()) {
                    if (shortPic.startsWith("http")) pic = shortPic;
                    else pic = "https://img2.kuwo.cn/star/albumcover/" + shortPic.replaceFirst("^\\d+/", "500/");
                }
            }
            out.add(new Models.Track(
                "kuwo:" + rid, Models.Platform.KUWO, rid, name, artist, album, pic, durMs, 0, "", null
            ));
        }
        return out;
    }

    private List<Models.Track> searchKugouSync(String query, int limit) throws Exception {
        String url = "http://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword="
            + URLEncoder.encode(query, "UTF-8") + "&page=1&pagesize=" + limit;
        JSONObject res = getJson(url, null);
        JSONObject data = res.optJSONObject("data");
        JSONArray info = data == null ? null : data.optJSONArray("info");
        List<Models.Track> out = new ArrayList<>();
        if (info == null) return out;
        for (int i = 0; i < info.length(); i++) {
            JSONObject item = info.optJSONObject(i);
            if (item == null) continue;
            String hash = optCleanString(item, "hash");
            if (hash.isEmpty()) continue;
            String name = optCleanString(item, "songname");
            String artist = optCleanString(item, "singername");
            String album = optCleanString(item, "album_name");
            long durMs = item.optLong("duration", 0) * 1000L;
            int fee = item.optInt("privilege", 0) >= 8 ? 1 : 0;
            out.add(new Models.Track(
                "kugou:" + hash, Models.Platform.KUGOU, hash,
                name.isEmpty() ? "未知歌曲" : name,
                artist.isEmpty() ? "未知歌手" : artist,
                album, "", durMs, fee, optCleanString(item, "album_id"), null
            ));
        }
        return out;
    }

    // ---- Smart Cross-Platform Playback Resolution (Strict Original-Artist Guarantee!) ----

    void resolvePlayableStream(Models.Track track, Models.Platform forcedPlatform, Callback<Models.ResolvedStream> cb) {
        if (track == null) {
            cb.onError("无效歌曲");
            return;
        }
        if (track.isLocal()) {
            cb.onSuccess(new Models.ResolvedStream(
                track.localUri.toString(), Models.Platform.LOCAL, "本地音乐", "原文件", false, false, null
            ));
            return;
        }
        run(cb, () -> resolvePlayableStreamSync(track, forcedPlatform));
    }

    void probeAllSources(Models.Track track, Callback<List<Models.ResolvedStream>> cb) {
        if (track == null || track.isLocal()) {
            cb.onSuccess(Collections.emptyList());
            return;
        }
        run(cb, () -> {
            List<Models.ResolvedStream> found = new ArrayList<>();
            Future<Models.ResolvedStream> fQs = track.platform == Models.Platform.QISHUI
                ? subExecutor.submit(() -> tryQishuiOfficialForTrack(track)) : null;
            Future<Models.ResolvedStream> fQq = subExecutor.submit(() -> tryQqOfficialForTrack(track));
            Future<Models.ResolvedStream> fNcm = subExecutor.submit(() -> tryNeteaseForTrack(track, false));
            Future<Models.ResolvedStream> fBili = subExecutor.submit(() -> tryBilibiliForTrack(track));
            Future<Models.ResolvedStream> fKw = subExecutor.submit(() -> tryKuwoForTrack(track));
            Future<Models.ResolvedStream> fCustom = subExecutor.submit(() -> tryCustomSourceForTrack(track));

            Models.ResolvedStream sCustom = safeFuture(fCustom, null, 8);
            Models.ResolvedStream sQs = fQs == null ? null : safeFuture(fQs, null, 8);
            Models.ResolvedStream sQq = safeFuture(fQq, null, 8);
            Models.ResolvedStream sNcm = safeFuture(fNcm, null, 8);
            Models.ResolvedStream sBili = safeFuture(fBili, null, 10);
            Models.ResolvedStream sKw = safeFuture(fKw, null, 8);

            if (sCustom != null) found.add(sCustom);
            if (sQs != null) found.add(sQs);
            if (sQq != null) found.add(sQq);
            if (sNcm != null) found.add(sNcm);
            if (sBili != null) found.add(sBili);
            if (sKw != null) found.add(sKw);
            return found;
        });
    }

    private Models.ResolvedStream resolvePlayableStreamSync(Models.Track track, Models.Platform forced) throws Exception {
        if (forced == Models.Platform.CUSTOM) {
            Models.ResolvedStream c = tryCustomSourceForTrack(track);
            if (c != null) return c;
            throw new IOException("自定义音源未能解析该歌曲");
        }
        if (forced == Models.Platform.QQ) {
            Models.ResolvedStream q = tryQqOfficialForTrack(track);
            if (q != null) return q;
            throw new IOException("QQ音乐官方暂无可用音源（建议扫码登录 QQ 音乐）");
        }
        if (forced == Models.Platform.NETEASE) {
            Models.ResolvedStream n = tryNeteaseForTrack(track, true);
            if (n != null) return n;
            throw new IOException("网易云官方暂无该原唱音源");
        }
        if (forced == Models.Platform.BILIBILI) {
            Models.ResolvedStream b = tryBilibiliForTrack(track);
            if (b != null) return b;
            throw new IOException("B站高音质未能匹配该原唱歌曲");
        }
        if (forced == Models.Platform.QISHUI) {
            Models.ResolvedStream qs = tryQishuiOfficialForTrack(track);
            if (qs != null) return qs;
            throw new IOException("汽水音乐官方暂无可用音频流");
        }
        if (forced == Models.Platform.KUWO) {
            Models.ResolvedStream k = tryKuwoForTrack(track);
            if (k != null) return k;
            throw new IOException("酷我换源未能找到该原唱歌曲");
        }

        Models.SourceMode mode = getSourceMode();
        Models.ResolvedStream trialFallback = null;

        // 1. Custom source first if preferred
        if (mode == Models.SourceMode.CUSTOM_FIRST && !getCustomSourceUrl().isEmpty()) {
            Models.ResolvedStream custom = tryCustomSourceForTrack(track);
            if (custom != null) return custom;
        }

        // 2. Own platform official source first!
        if (track.platform == Models.Platform.QQ) {
            Models.ResolvedStream qq = tryQqOfficialForTrack(track);
            if (qq != null) return qq;
            if (mode == Models.SourceMode.OFFICIAL) {
                throw new IOException("请扫码登录 QQ 音乐会员账号，或切换为自动智能换源");
            }
        } else if (track.platform == Models.Platform.NETEASE && mode != Models.SourceMode.KUWO_FIRST) {
            Models.ResolvedStream ncm = tryNeteaseForTrack(track, true);
            if (ncm != null && !ncm.isTrial) return ncm;
            if (ncm != null && ncm.isTrial) trialFallback = ncm;
            if (mode == Models.SourceMode.OFFICIAL) {
                if (trialFallback != null) return trialFallback;
                throw new IOException("该歌曲在网易云需要会员或暂无版权");
            }
        } else if (track.platform == Models.Platform.QISHUI) {
            // Try Qishui official share stream first; if full-length, play immediately!
            // If it's a 30s-60s official preview, save as guaranteed fallback while searching full track cross-platform.
            Models.ResolvedStream qs = tryQishuiOfficialForTrack(track);
            if (qs != null && !qs.isTrial) return qs;
            if (qs != null) trialFallback = qs;
            if (mode == Models.SourceMode.OFFICIAL) {
                if (trialFallback != null) return trialFallback;
                throw new IOException("汽水音乐官方暂不可播，建议切换为自动智能换源");
            }
        } else if (track.platform == Models.Platform.KUWO || mode == Models.SourceMode.KUWO_FIRST) {
            Models.ResolvedStream kw = tryKuwoForTrack(track);
            if (kw != null) return kw;
            if (mode == Models.SourceMode.OFFICIAL) throw new IOException("当前酷我音源暂不可用");
        }

        // 3. Smart Cross-Platform Fallback (strictly original-artist verified!)
        if (!getCustomSourceUrl().isEmpty() && mode != Models.SourceMode.CUSTOM_FIRST) {
            Models.ResolvedStream custom = tryCustomSourceForTrack(track);
            if (custom != null) return custom;
        }

        if (track.platform != Models.Platform.QQ && isQqLoggedIn()) {
            Models.ResolvedStream qqMatched = tryQqOfficialForTrack(track);
            if (qqMatched != null) return qqMatched;
        }

        if (track.platform != Models.Platform.NETEASE) {
            Models.ResolvedStream ncmMatched = tryNeteaseForTrack(track, false);
            if (ncmMatched != null && !ncmMatched.isTrial) return ncmMatched;
            if (ncmMatched != null && trialFallback == null) trialFallback = ncmMatched;
        }

        // Duration-matched Studio-Original Bilibili HQ M4A
        Models.ResolvedStream bili = tryBilibiliForTrack(track);
        if (bili != null) return bili;

        // Strictly artist-verified KuWo fallback
        if (track.platform != Models.Platform.KUWO && mode != Models.SourceMode.KUWO_FIRST) {
            Models.ResolvedStream kw = tryKuwoForTrack(track);
            if (kw != null) return kw;
        }

        if (trialFallback != null) return trialFallback;
        throw new IOException("未找到该原唱的可播音源，建议扫码登录 QQ/网易云或配置自定义音源");
    }

    // ---- QQ Music Official Playback (vkey.GetVkeyServer.CgiGetVkey) ----

    private Models.ResolvedStream tryQqOfficialForTrack(Models.Track track) {
        try {
            String songMid;
            String mediaMid;
            boolean isFallback;
            if (track.platform == Models.Platform.QQ) {
                songMid = track.platformId;
                mediaMid = track.extraId.isEmpty() ? songMid : track.extraId;
                isFallback = false;
            } else {
                String cleanTitle = searchTitleOf(track.name);
                List<Models.Track> cands = searchQqSync(cleanTitle + " " + primaryArtistOf(track.artist), 8);
                Models.Track best = pickStrictOriginalMatch(track, cands);
                if (best == null && !cleanTitle.equals(track.name)) {
                    cands = searchQqSync(track.name + " " + primaryArtistOf(track.artist), 6);
                    best = pickStrictOriginalMatch(track, cands);
                }
                if (best == null) return null;
                songMid = best.platformId;
                mediaMid = best.extraId.isEmpty() ? songMid : best.extraId;
                isFallback = true;
            }

            String uin = isQqLoggedIn() ? getQqUin() : "0";
            Models.QualityTier tier = getPreferredQuality();
            String[][] tries;
            if (tier == Models.QualityTier.LOSSLESS || tier == Models.QualityTier.HIRES) {
                tries = new String[][]{
                    {"F000", ".flac", "无损 FLAC"},
                    {"M800", ".mp3", "320K"},
                    {"M500", ".mp3", "128K"},
                    {"C400", ".m4a", "标准 M4A"}
                };
            } else if (tier == Models.QualityTier.HIGH) {
                tries = new String[][]{
                    {"M800", ".mp3", "320K"},
                    {"M500", ".mp3", "128K"},
                    {"C400", ".m4a", "标准 M4A"}
                };
            } else {
                tries = new String[][]{
                    {"M500", ".mp3", "128K"},
                    {"C400", ".m4a", "标准 M4A"}
                };
            }

            for (String[] spec : tries) {
                String filename = spec[0] + mediaMid + spec[1];
                JSONObject payload = new JSONObject();
                JSONObject comm = new JSONObject()
                    .put("ct", "19")
                    .put("cv", "1859")
                    .put("uin", uin)
                    .put("g_tk", calcGtk(getQqMusicKey()));
                payload.put("comm", comm);
                payload.put("vkey", new JSONObject()
                    .put("module", "vkey.GetVkeyServer")
                    .put("method", "CgiGetVkey")
                    .put("param", new JSONObject()
                        .put("guid", "1429839143")
                        .put("songmid", new JSONArray().put(songMid))
                        .put("filename", new JSONArray().put(filename))
                        .put("songtype", new JSONArray().put(0))
                        .put("uin", uin)
                        .put("loginflag", 1)
                        .put("platform", "20")));

                Map<String, String> headers = mapOf("Referer", "https://y.qq.com/");
                if (isQqLoggedIn()) headers.put("Cookie", qqCookieHeader());
                JSONObject res = postJson(QQ_MUSICU, payload.toString(), headers);
                JSONObject vData = res.optJSONObject("vkey");
                vData = vData == null ? null : vData.optJSONObject("data");
                if (vData == null) continue;
                JSONArray midInfo = vData.optJSONArray("midurlinfo");
                if (midInfo == null || midInfo.length() == 0) continue;
                String purl = optCleanString(midInfo.optJSONObject(0), "purl");
                if (purl.isEmpty()) continue;

                String sip = "https://isure.stream.qqmusic.qq.com/";
                JSONArray sips = vData.optJSONArray("sip");
                if (sips != null) {
                    for (int i = 0; i < sips.length(); i++) {
                        String candSip = sips.optString(i, "").trim();
                        if (candSip.startsWith("https://")) {
                            sip = candSip;
                            break;
                        }
                    }
                }
                String fullUrl = sip + purl;
                Map<String, String> playHeaders = mapOf("Referer", "https://y.qq.com/");
                return new Models.ResolvedStream(
                    fullUrl, Models.Platform.QQ, "QQ音乐", spec[2], isFallback, false, playHeaders
                );
            }
            return null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private Models.ResolvedStream tryNeteaseForTrack(Models.Track track, boolean allowTrial) {
        try {
            String ncmId = (track.platform == Models.Platform.NETEASE) ? track.platformId : findMatchingNeteaseId(track);
            if (ncmId == null || ncmId.isEmpty()) return null;

            Models.QualityTier quality = getPreferredQuality();
            int br = quality.neteaseBr;
            JSONObject res = postNetease(NETEASE_API + "/song/enhance/player/url", mapOf(
                "ids", "[" + ncmId + "]",
                "br", String.valueOf(br)
            ), true).json;
            JSONArray data = res.optJSONArray("data");
            if (data == null || data.length() == 0) return null;
            JSONObject item = data.optJSONObject(0);
            if (item == null) return null;

            String url = optCleanString(item, "url");
            if (!url.startsWith("http://") && !url.startsWith("https://")) return null;
            JSONObject trialObj = item.isNull("freeTrialInfo") ? null : item.optJSONObject("freeTrialInfo");
            boolean isTrial = trialObj != null;
            if (isTrial && !allowTrial) return null;
            long trialStartMs = isTrial ? Math.max(0L, trialObj.optLong("start", 0L) * 1000L) : 0L;

            int actualBr = item.optInt("br", 128000);
            String type = optCleanString(item, "type").toUpperCase(Locale.US);
            String qLabel;
            if (actualBr >= 1200000) qLabel = "Hi-Res";
            else if (actualBr >= 700000 || "FLAC".equals(type)) qLabel = "无损 FLAC";
            else if (actualBr >= 300000) qLabel = "320K";
            else qLabel = "128K";

            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Referer", NETEASE + "/");
            boolean isFallback = track.platform != Models.Platform.NETEASE;
            return new Models.ResolvedStream(
                url, Models.Platform.NETEASE, "网易云", qLabel, isFallback, isTrial, headers, trialStartMs
            );
        } catch (Exception ignored) {
            return null;
        }
    }

    private Models.ResolvedStream tryBilibiliForTrack(Models.Track track) {
        try {
            String primaryArtist = primaryArtistOf(track.artist);
            String cleanTitle = searchTitleOf(track.name);
            String keyword = cleanTitle + (primaryArtist.isEmpty() ? "" : (" " + primaryArtist));
            Map<String, String> biliHeaders = mapOf(
                "Referer", "https://www.bilibili.com/",
                "Origin", "https://www.bilibili.com",
                "Cookie", "buvid3=CODA-TV-C3-20261224-0001infoc"
            );
            String searchUrl = "https://api.bilibili.com/x/web-interface/search/type?search_type=video&page=1&page_size=14&keyword="
                + URLEncoder.encode(keyword, "UTF-8");
            JSONObject sJson = getJson(searchUrl, biliHeaders);
            JSONObject sData = sJson.optJSONObject("data");
            JSONArray results = sData == null ? null : sData.optJSONArray("result");
            if ((results == null || results.length() == 0) && !cleanTitle.equals(track.name)) {
                String rawUrl = "https://api.bilibili.com/x/web-interface/search/type?search_type=video&page=1&page_size=14&keyword="
                    + URLEncoder.encode(track.name + (primaryArtist.isEmpty() ? "" : (" " + primaryArtist)), "UTF-8");
                sJson = getJson(rawUrl, biliHeaders);
                sData = sJson.optJSONObject("data");
                results = sData == null ? null : sData.optJSONArray("result");
            }
            if (results == null || results.length() == 0) return null;

            long targetSec = track.durationMs > 0 ? (track.durationMs / 1000L) : 0L;
            String wantTitle = normalizeKey(track.name);
            String wantArtist = normalizeKey(primaryArtist);
            boolean targetIsDeriv = isCoverOrDerivative(track.name);
            boolean targetIsLive = isLiveVersion(track.name);

            String bestBvid = "";
            int bestScore = Integer.MIN_VALUE;
            for (int i = 0; i < results.length(); i++) {
                JSONObject it = results.optJSONObject(i);
                if (it == null) continue;
                String bvid = optCleanString(it, "bvid");
                if (bvid.isEmpty()) continue;
                String rawTitle = optCleanString(it, "title")
                    .replace("<em class=\"keyword\">", "")
                    .replace("</em>", "");
                long durSec = parseColonDurationSec(optCleanString(it, "duration"));
                if (durSec < 45 || durSec > 660) continue;

                String normTitle = normalizeKeepBrackets(rawTitle);
                boolean hasTitle = !wantTitle.isEmpty() && normTitle.contains(wantTitle);
                boolean hasArtist = wantArtist.isEmpty() || normTitle.contains(wantArtist);
                if (!hasTitle) continue;

                int score = 95;
                if (hasArtist) score += 85;
                else score -= 60;

                if (targetSec > 30) {
                    long diff = Math.abs(durSec - targetSec);
                    if (diff > 20) continue; // Reject MV intros / live edits whose duration drifts out of lyric sync!
                    if (diff <= 3) score += 165;
                    else if (diff <= 8) score += 120;
                    else if (diff <= 14) score += 70;
                    else score += 20;
                }

                String lower = rawTitle.toLowerCase(Locale.ROOT);
                if (!targetIsDeriv) {
                    if (lower.contains("翻唱") || lower.contains("cover") || lower.contains("伴奏")
                        || lower.contains("ktv") || lower.contains("循环") || lower.contains("教学")
                        || lower.contains("reaction") || lower.contains("反应") || lower.contains("合集")
                        || lower.contains("串烧") || lower.contains("钢琴") || lower.contains("吉他")
                        || lower.contains("dj") || lower.contains("ai") || lower.contains("翻弹")
                        || lower.contains("翻奏") || lower.contains("合唱") || lower.contains("改编")
                        || lower.contains("女声版") || lower.contains("男声版")) {
                        score -= 160;
                    }
                    if (lower.contains("hi-res") || lower.contains("无损") || lower.contains("原唱")
                        || lower.contains("原版") || lower.contains("官方音频") || lower.contains("纯享")
                        || lower.contains("录音室") || lower.contains("flac") || lower.contains("完整")) {
                        score += 45;
                    }
                    if (lower.contains("mv") || lower.contains("music video")) {
                        score -= 42;
                    }
                }
                if (!targetIsLive && (lower.contains("演唱会") || lower.contains("live") || lower.contains("现场"))) {
                    score -= 110;
                }
                if (score > bestScore) {
                    bestScore = score;
                    bestBvid = bvid;
                }
            }
            if (bestBvid.isEmpty() || bestScore < 80) return null;

            JSONObject viewJson = getJson("https://api.bilibili.com/x/web-interface/view?bvid=" + bestBvid, biliHeaders);
            JSONObject viewData = viewJson.optJSONObject("data");
            long cid = viewData == null ? 0L : viewData.optLong("cid", 0L);
            if (cid <= 0) return null;

            JSONObject playJson = getJson(
                "https://api.bilibili.com/x/player/playurl?bvid=" + bestBvid + "&cid=" + cid + "&qn=64&fnval=16",
                biliHeaders
            );
            JSONObject pData = playJson.optJSONObject("data");
            JSONObject dash = pData == null ? null : pData.optJSONObject("dash");
            JSONArray audios = dash == null ? null : dash.optJSONArray("audio");
            if (audios == null || audios.length() == 0) return null;

            JSONObject bestAudio = null;
            long bestBw = -1;
            for (int i = 0; i < audios.length(); i++) {
                JSONObject a = audios.optJSONObject(i);
                if (a == null) continue;
                long bw = a.optLong("bandwidth", 0);
                if (bw > bestBw) {
                    bestBw = bw;
                    bestAudio = a;
                }
            }
            if (bestAudio == null) return null;

            List<String> urls = new ArrayList<>();
            String base = optCleanString(bestAudio, "baseUrl");
            if (base.isEmpty()) base = optCleanString(bestAudio, "base_url");
            if (base.startsWith("http")) urls.add(base);
            JSONArray backups = bestAudio.optJSONArray("backupUrl");
            if (backups == null) backups = bestAudio.optJSONArray("backup_url");
            if (backups != null) {
                for (int i = 0; i < backups.length(); i++) {
                    String bu = backups.optString(i, "").trim();
                    if (bu.startsWith("http")) urls.add(bu);
                }
            }
            if (urls.isEmpty()) return null;

            String chosenUrl = urls.get(0);
            for (String u : urls) {
                if (u.contains("upos-")) {
                    chosenUrl = u;
                    break;
                }
            }

            String qLabel = bestBw >= 170_000 ? "HQ M4A 原声" : "M4A 原声";
            Map<String, String> playHeaders = new LinkedHashMap<>();
            playHeaders.put("Referer", "https://www.bilibili.com/");
            playHeaders.put("Origin", "https://www.bilibili.com");
            return new Models.ResolvedStream(
                chosenUrl, Models.Platform.BILIBILI, "B站高音质", qLabel, true, false, playHeaders
            );
        } catch (Exception ignored) {
            return null;
        }
    }

    private Models.ResolvedStream tryKuwoForTrack(Models.Track track) {
        try {
            String rid;
            boolean isFallback;
            if (track.platform == Models.Platform.KUWO) {
                rid = track.platformId;
                isFallback = false;
            } else {
                rid = findMatchingKuwoRid(track);
                isFallback = true;
            }
            if (rid == null || rid.isEmpty()) return null;

            String url = resolveKuwoDirectUrl(rid);
            if (url == null || url.isEmpty()) return null;
            if (!verifyStreamLooksFull(url)) return null;

            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Referer", "https://www.kuwo.cn/");
            if (isKuwoLoggedIn()) {
                headers.put("Cookie", getKuwoCookie());
            }
            return new Models.ResolvedStream(
                url, Models.Platform.KUWO, "酷我", "MP3 全曲", isFallback, false, headers
            );
        } catch (Exception ignored) {
            return null;
        }
    }

    private String resolveKuwoDirectUrl(String rid) throws Exception {
        String apiUrl = "http://antiserver.kuwo.cn/anti.s?type=convert_url&rid=MUSIC_"
            + URLEncoder.encode(rid, "UTF-8") + "&format=mp3&response=url";
        String body = getText(apiUrl, null).trim();
        if (body.startsWith("http://") || body.startsWith("https://")) return body;
        return "";
    }

    private Models.ResolvedStream tryCustomSourceForTrack(Models.Track track) {
        String[] slots = getCustomSourceSlots();
        int active = getActiveCustomSourceSlot();
        // Try the active slot first, then gracefully cascade through the remaining configured slots!
        for (int offset = 0; offset < slots.length; offset++) {
            String tpl = slots[(active + offset) % slots.length];
            if (tpl == null || tpl.isEmpty()) continue;
            // In non-CUSTOM_FIRST fallback mode, only run the active slot here (remaining native fallbacks run next)
            if (offset > 0 && getSourceMode() != Models.SourceMode.CUSTOM_FIRST && tpl.startsWith("builtin://")) {
                continue;
            }
            Models.ResolvedStream hit = resolveSingleSlot(tpl, track);
            if (hit != null && !hit.isTrial) return hit;
        }
        return null;
    }

    private Models.ResolvedStream resolveSingleSlot(String template, Models.Track track) {
        if (template == null || template.isEmpty() || track == null) return null;
        if ("builtin://bilibili".equals(template)) return tryBilibiliForTrack(track);
        if ("builtin://kuwo".equals(template)) return tryKuwoForTrack(track);
        if ("builtin://netease".equals(template)) {
            Models.ResolvedStream ncm = tryNeteaseForTrack(track, false);
            return (ncm != null && !ncm.isTrial) ? ncm : null;
        }
        if ("builtin://qq".equals(template)) return tryQqOfficialForTrack(track);
        try {
            String url;
            if (template.contains("{name}") || template.contains("{id}")) {
                url = template
                    .replace("{name}", URLEncoder.encode(track.name, "UTF-8"))
                    .replace("{artist}", URLEncoder.encode(track.artist, "UTF-8"))
                    .replace("{id}", URLEncoder.encode(track.platformId, "UTF-8"))
                    .replace("{source}", URLEncoder.encode(track.platform.id, "UTF-8"))
                    .replace("{quality}", URLEncoder.encode(getPreferredQuality().id, "UTF-8"));
            } else {
                String sep = template.contains("?") ? "&" : "?";
                url = template + sep
                    + "name=" + URLEncoder.encode(track.name, "UTF-8")
                    + "&artist=" + URLEncoder.encode(track.artist, "UTF-8")
                    + "&id=" + URLEncoder.encode(track.platformId, "UTF-8")
                    + "&source=" + URLEncoder.encode(track.platform.id, "UTF-8");
            }
            String body = getText(url, null).trim();
            String resolved = extractAudioUrlFromResponse(body);
            String qLabel = "自定义";
            if (body.startsWith("{")) {
                JSONObject json = new JSONObject(body);
                qLabel = json.optString("quality", json.optString("br", "自定义"));
            }
            if (!resolved.startsWith("http")) return null;
            return new Models.ResolvedStream(
                resolved, Models.Platform.CUSTOM, "自定义音源", qLabel, true, false, null
            );
        } catch (Exception ignored) {
            return null;
        }
    }

    // ---- Qishui Official Stream & Native Lyric Resolver (music.douyin.com/qishui/share/track) ----

    private JSONObject fetchQishuiShareOptionSync(String trackId) {
        if (trackId == null || trackId.isEmpty()) return null;
        try {
            String shareUrl = "https://music.douyin.com/qishui/share/track?track_id=" + URLEncoder.encode(trackId, "UTF-8");
            String ua = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1";
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("User-Agent", ua);
            headers.put("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
            if (isQishuiLoggedIn()) {
                headers.put("Cookie", getQishuiCookie());
            }
            String html = getText(shareUrl, headers);
            int marker = html.indexOf("_ROUTER_DATA");
            if (marker < 0) return null;
            int jsonStart = html.indexOf('{', marker);
            int scriptEnd = html.indexOf("</script>", jsonStart);
            if (jsonStart < 0 || scriptEnd <= jsonStart) return null;
            String rawJson = html.substring(jsonStart, scriptEnd).trim();
            if (rawJson.endsWith(";")) rawJson = rawJson.substring(0, rawJson.length() - 1).trim();

            JSONObject router = new JSONObject(rawJson);
            JSONObject loader = router.optJSONObject("loaderData");
            JSONObject page = loader == null ? null : loader.optJSONObject("track_page");
            JSONObject opt = page == null ? null : page.optJSONObject("audioWithLyricsOption");
            if (opt != null) {
                Models.LyricBundle parsed = LyricEngine.parseQishuiLyrics(opt.optJSONObject("lyrics"));
                if (!parsed.isEmpty()) {
                    qishuiLyricsCache.put(trackId, parsed);
                }
                // Extract native Qishui official chorus segment (trackInfo.chorus / audition_info) for zero-cost chorus markers!
                JSONObject ti = opt.optJSONObject("trackInfo");
                if (ti != null) {
                    JSONObject chObj = ti.optJSONObject("chorus");
                    JSONObject audObj = ti.optJSONObject("audition_info");
                    long chStart = chObj != null ? chObj.optLong("start", 0L) : 0L;
                    long chDur = chObj != null ? chObj.optLong("duration", 0L) : 0L;
                    if (chStart <= 0L && audObj != null) {
                        chStart = audObj.optLong("start_time_ms", 0L);
                    }
                    if (chDur <= 0L && audObj != null) {
                        chDur = audObj.optLong("duration_ms", 0L);
                    }
                    if (chStart >= 8_000L) {
                        long chEnd = chDur > 5_000L ? (chStart + chDur) : (chStart + 32_000L);
                        qishuiChorusCache.put(trackId, new Models.ChorusInfo(chStart, chEnd, "汽水官方高潮"));
                    }
                }
            }
            return opt;
        } catch (Exception ignored) {
            return null;
        }
    }

    private Models.LyricBundle fetchQishuiLyricsSync(String trackId) {
        if (trackId == null || trackId.isEmpty()) return null;
        Models.LyricBundle cached = qishuiLyricsCache.get(trackId);
        if (cached != null && !cached.isEmpty()) return cached;
        fetchQishuiShareOptionSync(trackId);
        Models.LyricBundle loaded = qishuiLyricsCache.get(trackId);
        return (loaded != null && !loaded.isEmpty()) ? loaded : null;
    }

    private Models.ResolvedStream tryQishuiOfficialForTrack(Models.Track track) {
        if (track == null || track.platform != Models.Platform.QISHUI || track.platformId == null || track.platformId.isEmpty()) {
            return null;
        }
        try {
            String ua = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1";
            JSONObject opt = fetchQishuiShareOptionSync(track.platformId);
            if (opt == null) return null;

            String audioUrl = optCleanString(opt, "url");
            if (!audioUrl.startsWith("http")) return null;

            // Fast HEAD check to detect whether Qishui returned full-length audio or 30s-60s audition clip
            long contentLen = -1L;
            try {
                Request headReq = new Request.Builder()
                    .url(audioUrl)
                    .head()
                    .header("User-Agent", ua)
                    .build();
                try (Response hr = http.newCall(headReq).execute()) {
                    if (!hr.isSuccessful()) return null;
                    String cl = hr.header("Content-Length");
                    if (cl != null) contentLen = Long.parseLong(cl.trim());
                }
            } catch (Exception ignored) {
            }

            boolean isShortClip = (contentLen > 0 && contentLen < 1_100_000L)
                && (track.durationMs <= 0 || track.durationMs > 75_000L);
            double previewStartSec = opt.optDouble("previewStart", 0.0);
            long trialStartMs = (isShortClip && previewStartSec > 0.5) ? Math.round(previewStartSec * 1000.0) : 0L;
            Map<String, String> playHeaders = new LinkedHashMap<>();
            playHeaders.put("User-Agent", ua);
            playHeaders.put("Referer", "https://music.douyin.com/");
            return new Models.ResolvedStream(
                audioUrl,
                Models.Platform.QISHUI,
                "汽水音乐官方",
                isShortClip ? "官方试听 M4A" : "官方原声 M4A",
                false,
                isShortClip,
                playHeaders,
                trialStartMs
            );
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String searchTitleOf(String rawName) {
        if (rawName == null) return "";
        String cleaned = rawName
            .replaceAll("\\s*[\\(（\\[【][^\\)）\\]】]{2,}[\\)）\\]】]\\s*", " ")
            .replaceAll("\\s+", " ")
            .trim();
        return cleaned.isEmpty() ? rawName.trim() : cleaned;
    }

    private String findMatchingKuwoRid(Models.Track track) {
        try {
            String primaryArtist = primaryArtistOf(track.artist);
            String cleanTitle = searchTitleOf(track.name);
            List<Models.Track> candidates = searchKuwoSync(cleanTitle + " " + primaryArtist, 8);
            Models.Track best = pickStrictOriginalMatch(track, candidates);
            if (best == null && !cleanTitle.equals(track.name)) {
                candidates = searchKuwoSync(track.name + " " + primaryArtist, 8);
                best = pickStrictOriginalMatch(track, candidates);
            }
            return best == null ? "" : best.platformId;
        } catch (Exception ignored) {
            return "";
        }
    }

    private String findMatchingNeteaseId(Models.Track track) {
        if (track.platform == Models.Platform.NETEASE) return track.platformId;
        String cached = ncmIdMatchCache.get(track.id);
        if (cached != null) return cached;
        try {
            String primaryArtist = primaryArtistOf(track.artist);
            String cleanTitle = searchTitleOf(track.name);
            List<Models.Track> candidates = searchNeteaseSync(cleanTitle + " " + primaryArtist, 8);
            Models.Track best = pickStrictOriginalMatch(track, candidates);
            if (best == null && !cleanTitle.equals(track.name)) {
                candidates = searchNeteaseSync(track.name + " " + primaryArtist, 8);
                best = pickStrictOriginalMatch(track, candidates);
            }
            String id = best == null ? "" : best.platformId;
            ncmIdMatchCache.put(track.id, id);
            return id;
        } catch (Exception ignored) {
            return "";
        }
    }

    /**
     * Strictly enforces title, original-artist, version (Live/Remix) AND duration agreement,
     * rejecting fake covers & mismatched versions so cross-platform audio and lyrics NEVER desync!
     */
    private static Models.Track pickStrictOriginalMatch(Models.Track target, List<Models.Track> candidates) {
        if (candidates == null || candidates.isEmpty()) return null;
        String wantTitle = normalizeKey(target.name);
        String wantArtist = normalizeKey(primaryArtistOf(target.artist));
        if (wantTitle.isEmpty()) return null;
        boolean targetIsDeriv = isCoverOrDerivative(target.name);
        boolean targetIsLive = isLiveVersion(target.name);

        Models.Track best = null;
        int bestScore = Integer.MIN_VALUE;
        for (Models.Track c : candidates) {
            if (!targetIsDeriv && isCoverOrDerivative(c.name)) continue;
            if (!targetIsLive && isLiveVersion(c.name)) continue;

            String cTitle = normalizeKey(c.name);
            if (cTitle.isEmpty()) continue;
            String cArtistFull = normalizeKeepBrackets(c.artist);
            String cPrimaryArtist = normalizeKey(primaryArtistOf(c.artist));
            boolean artistOk = wantArtist.isEmpty()
                || (!cArtistFull.isEmpty() && cArtistFull.contains(wantArtist))
                || (!cPrimaryArtist.isEmpty() && cPrimaryArtist.length() >= 2 && wantArtist.contains(cPrimaryArtist));
            if (!artistOk) continue; // STRICT original-artist gate (guards empty-string trap!)

            int score = 0;
            if (cTitle.equals(wantTitle)) {
                score += 130;
            } else if (wantTitle.length() > 2 && cTitle.length() > 2
                && (cTitle.contains(wantTitle) || wantTitle.contains(cTitle))) {
                float ratio = Math.min(cTitle.length(), wantTitle.length()) / (float) Math.max(cTitle.length(), wantTitle.length());
                if (ratio < 0.65f) continue; // Prevent short-substring false matches!
                score += 70;
            } else {
                continue;
            }

            score += 80; // artist matched
            if (target.durationMs > 0 && c.durationMs > 0) {
                long diffSec = Math.abs(target.durationMs - c.durationMs) / 1000L;
                long maxAllowed = targetIsDeriv ? 12L : 25L;
                if (diffSec > maxAllowed) continue; // HARD duration gate prevents wrong-version / out-of-sync lyrics!
                if (diffSec <= 4) score += 50;
                else if (diffSec <= 10) score += 30;
                else if (diffSec <= 18) score += 10;
                else score -= 25;
            }
            if (score > bestScore) {
                bestScore = score;
                best = c;
            }
        }
        return bestScore >= 165 ? best : null;
    }

    private boolean verifyStreamLooksFull(String url) {
        Request req = new Request.Builder().url(url).head().header("User-Agent", UA_BROWSER).build();
        try (Response resp = http.newCall(req).execute()) {
            if (!resp.isSuccessful()) return false;
            String lenStr = resp.header("Content-Length");
            if (lenStr != null) {
                long len = parseLongSafe(lenStr);
                if (len > 0 && len < 180_000L) return false;
            }
            return true;
        } catch (Exception ignored) {
            return true;
        }
    }

    // ---- Official Chorus / Climax Segment Fetcher (NetEase + QQ + Qishui) ----

    void fetchChorusInfo(Models.Track track, Callback<Models.ChorusInfo> cb) {
        if (track == null) {
            cb.onSuccess(null);
            return;
        }
        Models.ChorusInfo cached = chorusCache.get(track.id);
        if (cached != null) {
            cb.onSuccess(cached);
            return;
        }
        run(cb, () -> {
            Models.ChorusInfo hit = null;

            // 1. QISHUI native official chorus (trackInfo.chorus / audition_info)
            if (track.platform == Models.Platform.QISHUI && !track.platformId.isEmpty()) {
                hit = qishuiChorusCache.get(track.platformId);
                if (hit == null) {
                    fetchQishuiShareOptionSync(track.platformId);
                    hit = qishuiChorusCache.get(track.platformId);
                }
            }

            // 2. NETEASE native official chorus (/api/song/chorus)
            if (hit == null && track.platform == Models.Platform.NETEASE && !track.platformId.isEmpty()) {
                hit = fetchNeteaseChorusSync(track.platformId);
            }

            // 3. QQ native official climax/preview segment (UniformRuleCtrl / CgiGetTrackInfo try_begin..try_end)
            if (hit == null && track.platform == Models.Platform.QQ && !track.platformId.isEmpty()) {
                hit = fetchQqChorusSync(track.platformId);
            }

            // 4. Strictly matched NetEase official chorus fallback for QQ/Qishui/KuWo/KuGou/Local tracks missing native chorus
            if (hit == null && !track.isLocal()) {
                String ncmId = (track.platform == Models.Platform.NETEASE) ? track.platformId : findMatchingNeteaseId(track);
                if (ncmId != null && !ncmId.isEmpty()) {
                    hit = fetchNeteaseChorusSync(ncmId);
                }
            }

            if (hit != null && hit.isValid(track.durationMs)) {
                chorusCache.put(track.id, hit);
                return hit;
            }
            return null;
        });
    }

    private Models.ChorusInfo fetchNeteaseChorusSync(String songId) {
        try {
            String url = NETEASE_API + "/song/chorus?ids=[" + URLEncoder.encode(songId, "UTF-8") + "]";
            JSONObject res = getJson(url, mapOf("Referer", NETEASE + "/"));
            JSONArray arr = res.optJSONArray("chorus");
            if (arr == null || arr.length() == 0) arr = res.optJSONArray("data");
            if (arr == null || arr.length() == 0) return null;
            JSONObject first = arr.optJSONObject(0);
            if (first == null) return null;
            long start = first.optLong("startTime", 0L);
            long end = first.optLong("endTime", 0L);
            if (start < 8_000L) return null;
            if (end <= start + 4_000L) end = start + 32_000L;
            return new Models.ChorusInfo(start, end, "网易云官方高潮");
        } catch (Exception ignored) {
            return null;
        }
    }

    private Models.ChorusInfo fetchQqChorusSync(String songMid) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("comm", new JSONObject().put("ct", 24).put("cv", 0));
            payload.put("req", new JSONObject()
                .put("module", "music.trackInfo.UniformRuleCtrl")
                .put("method", "CgiGetTrackInfo")
                .put("param", new JSONObject()
                    .put("mids", new JSONArray().put(songMid))
                    .put("types", new JSONArray().put(0))));
            JSONObject res = postJson(QQ_MUSICU, payload.toString(), mapOf("Referer", "https://y.qq.com/"));
            JSONObject req = res.optJSONObject("req");
            JSONObject data = req == null ? null : req.optJSONObject("data");
            JSONArray tracks = data == null ? null : data.optJSONArray("tracks");
            if (tracks == null || tracks.length() == 0) return null;
            JSONObject t0 = tracks.optJSONObject(0);
            JSONObject file = t0 == null ? null : t0.optJSONObject("file");
            if (file == null) return null;
            long start = file.optLong("try_begin", 0L);
            long end = file.optLong("try_end", 0L);
            if (start < 8_000L) return null;
            if (end <= start + 4_000L) end = start + 32_000L;
            return new Models.ChorusInfo(start, end, "QQ 官方高潮");
        } catch (Exception ignored) {
            return null;
        }
    }

    // ---- Multi-Source Lyrics (Native Exact-ID First: Qishui / QQ / NetEase -> AMLL -> Verified Fallback) ----

    void fetchLyrics(Models.Track track, Callback<Models.LyricBundle> cb) {
        if (track == null) {
            cb.onSuccess(new Models.LyricBundle(Collections.emptyList(), ""));
            return;
        }
        run(cb, () -> {
            // 1. QISHUI track: ALWAYS prioritize native Qishui word-by-word lyrics for this exact track_id!
            if (track.platform == Models.Platform.QISHUI && !track.platformId.isEmpty()) {
                Models.LyricBundle qishuiNative = fetchQishuiLyricsSync(track.platformId);
                if (qishuiNative != null && !qishuiNative.isEmpty()) {
                    return qishuiNative;
                }
            }

            // 2. QQ track: prioritize EXACT native QQ songMID (AMLL qq-lyrics + QQ official PlayLyricInfo)!
            if (track.platform == Models.Platform.QQ && !track.platformId.isEmpty()) {
                final String exactQqMid = track.platformId;
                Future<Models.LyricBundle> fAmllQq = isAmllEnabled()
                    ? subExecutor.submit(() -> fetchAmllTtmlSync("qq-lyrics/" + exactQqMid + ".ttml")) : null;
                Future<Models.LyricBundle> fQqNative = subExecutor.submit(() -> fetchQqLyricsSync(exactQqMid));

                Models.LyricBundle amllQq = fAmllQq == null ? null : safeFuture(fAmllQq, null, 4);
                if (amllQq != null && !amllQq.isEmpty()) return amllQq;

                Models.LyricBundle qqNative = safeFuture(fQqNative, null, 5);
                if (qqNative != null && !qqNative.isEmpty()) return qqNative;

                // Only if exact QQ lyrics were absent, fall back to strictly verified NetEase match
                String matchedNcm = findMatchingNeteaseId(track);
                if (matchedNcm != null && !matchedNcm.isEmpty()) {
                    Models.LyricBundle ncmFb = fetchNeteaseLyricsSync(matchedNcm);
                    if (ncmFb != null && !ncmFb.isEmpty()) return ncmFb;
                }
                return new Models.LyricBundle(Collections.emptyList(), "暂无歌词");
            }

            // 3. NETEASE track: prioritize EXACT native NetEase ID (AMLL ncm-lyrics + NetEase official YRC/LRC)!
            if (track.platform == Models.Platform.NETEASE && !track.platformId.isEmpty()) {
                final String exactNcmId = track.platformId;
                Future<Models.LyricBundle> fAmllNcm = isAmllEnabled()
                    ? subExecutor.submit(() -> fetchAmllTtmlSync("ncm-lyrics/" + exactNcmId + ".ttml")) : null;
                Future<Models.LyricBundle> fNcmNative = subExecutor.submit(() -> fetchNeteaseLyricsSync(exactNcmId));

                Models.LyricBundle amllNcm = fAmllNcm == null ? null : safeFuture(fAmllNcm, null, 4);
                if (amllNcm != null && !amllNcm.isEmpty()) return amllNcm;

                Models.LyricBundle ncmNative = safeFuture(fNcmNative, null, 5);
                if (ncmNative != null && !ncmNative.isEmpty()) return ncmNative;

                // Only if exact NetEase lyrics were absent, fall back to strictly verified QQ match
                try {
                    List<Models.Track> qqCands = searchQqSync(searchTitleOf(track.name) + " " + primaryArtistOf(track.artist), 6);
                    Models.Track bestQq = pickStrictOriginalMatch(track, qqCands);
                    if (bestQq != null && !bestQq.platformId.isEmpty()) {
                        Models.LyricBundle qqFb = fetchQqLyricsSync(bestQq.platformId);
                        if (qqFb != null && !qqFb.isEmpty()) return qqFb;
                    }
                } catch (Exception ignored) {
                }
                return new Models.LyricBundle(Collections.emptyList(), "暂无歌词");
            }

            // 4. Other platforms (KuWo / KuGou / Local / Qishui-no-native-lyric): strict verified match only!
            String ncmId = findMatchingNeteaseId(track);
            String qqMid = "";
            if (track.platform != Models.Platform.LOCAL) {
                try {
                    List<Models.Track> qqCands = searchQqSync(searchTitleOf(track.name) + " " + primaryArtistOf(track.artist), 6);
                    Models.Track bestQq = pickStrictOriginalMatch(track, qqCands);
                    if (bestQq != null) qqMid = bestQq.platformId;
                } catch (Exception ignored) {
                }
            }
            final String finalQqMid = qqMid;
            final String finalNcmId = ncmId;

            Future<Models.LyricBundle> fAmll = isAmllEnabled() ? subExecutor.submit(() -> {
                Models.LyricBundle b = null;
                if (!finalQqMid.isEmpty()) b = fetchAmllTtmlSync("qq-lyrics/" + finalQqMid + ".ttml");
                if ((b == null || b.isEmpty()) && finalNcmId != null && !finalNcmId.isEmpty()) {
                    b = fetchAmllTtmlSync("ncm-lyrics/" + finalNcmId + ".ttml");
                }
                return b;
            }) : null;
            Future<Models.LyricBundle> fNcm = (finalNcmId != null && !finalNcmId.isEmpty())
                ? subExecutor.submit(() -> fetchNeteaseLyricsSync(finalNcmId)) : null;
            Future<Models.LyricBundle> fQq = !finalQqMid.isEmpty()
                ? subExecutor.submit(() -> fetchQqLyricsSync(finalQqMid)) : null;

            Models.LyricBundle amll = fAmll == null ? null : safeFuture(fAmll, null, 4);
            if (amll != null && !amll.isEmpty()) return amll;
            Models.LyricBundle ncmBundle = fNcm == null ? null : safeFuture(fNcm, null, 5);
            if (ncmBundle != null && !ncmBundle.isEmpty()) return ncmBundle;
            Models.LyricBundle qqBundle = fQq == null ? null : safeFuture(fQq, null, 5);
            if (qqBundle != null && !qqBundle.isEmpty()) return qqBundle;

            return new Models.LyricBundle(Collections.emptyList(), "暂无歌词");
        });
    }

    private Models.LyricBundle fetchAmllTtmlSync(String relPath) {
        for (String base : AMLL_BASES) {
            try {
                Request req = new Request.Builder()
                    .url(base + relPath)
                    .header("User-Agent", "CodaTV/1.1")
                    .build();
                try (Response resp = http.newCall(req).execute()) {
                    if (!resp.isSuccessful() || resp.body() == null) continue;
                    String xml = resp.body().string();
                    if (!xml.contains("<tt")) continue;
                    Models.LyricBundle parsed = LyricEngine.parseTtml(xml, "AMLL 逐字歌词");
                    if (!parsed.isEmpty()) return parsed;
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private Models.LyricBundle fetchNeteaseLyricsSync(String songId) {
        try {
            JSONObject res = postNetease(NETEASE_INTERFACE3 + "/song/lyric/v1", mapOf(
                "id", songId, "cp", "false",
                "tv", "-1", "lv", "-1", "rv", "-1",
                "kv", "-1", "yv", "-1", "ytv", "-1", "yrv", "-1"
            ), false).json;
            String yrc = optLyric(res, "yrc");
            String lrc = optLyric(res, "lrc");
            String tlyric = optLyric(res, "tlyric");
            String romalrc = optLyric(res, "romalrc");
            return LyricEngine.parseNetease(yrc, lrc, tlyric, romalrc, "网易云歌词");
        } catch (Exception ignored) {
            return null;
        }
    }

    private Models.LyricBundle fetchQqLyricsSync(String songMid) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("comm", new JSONObject().put("ct", "24").put("cv", "0").put("uin", "0"));
            payload.put("lyric", new JSONObject()
                .put("module", "music.musichallSong.PlayLyricInfo")
                .put("method", "GetPlayLyricInfo")
                .put("param", new JSONObject()
                    .put("songMID", songMid).put("crypt", 0).put("qrc", 0).put("trans", 1).put("roma", 1)));
            JSONObject res = postJson(QQ_MUSICU, payload.toString(), mapOf("Referer", "https://y.qq.com/"));
            JSONObject data = res.optJSONObject("lyric");
            data = data == null ? null : data.optJSONObject("data");
            if (data == null) return null;
            String lrc = decodeBase64(optCleanString(data, "lyric"));
            String trans = decodeBase64(optCleanString(data, "trans"));
            return LyricEngine.parseNetease("", lrc, trans, "", "QQ 音乐歌词");
        } catch (Exception ignored) {
            return null;
        }
    }

    // ---- Atmospheric Song Visuals (HD Cover + Artist Portrait + Album Metadata) ----

    void fetchSongVisuals(Models.Track track, Callback<Models.SongVisuals> cb) {
        if (track == null) {
            cb.onSuccess(null);
            return;
        }
        run(cb, () -> {
            String hdCover = upgradeCoverToHd(track.coverUrl);
            String artistPhoto = "";
            String albumName = track.album;
            String releaseDate = "";
            String company = "";

            // 1. Try QQ Music album/singer metadata for HD 800px artwork + artist portrait
            try {
                String albumMid = track.platform == Models.Platform.QQ ? extractQqAlbumMid(track.coverUrl) : "";
                if (albumMid.isEmpty() && !track.isLocal()) {
                    List<Models.Track> qqCands = searchQqSync(track.name + " " + primaryArtistOf(track.artist), 4);
                    Models.Track bestQq = pickStrictOriginalMatch(track, qqCands);
                    if (bestQq != null) {
                        albumMid = extractQqAlbumMid(bestQq.coverUrl);
                        if (hdCover.isEmpty()) hdCover = upgradeCoverToHd(bestQq.coverUrl);
                        if (albumName.isEmpty()) albumName = bestQq.album;
                    }
                }
                if (!albumMid.isEmpty()) {
                    String url = "https://c.y.qq.com/v8/fcg-bin/fcg_v8_album_info_cp.fcg?albummid="
                        + URLEncoder.encode(albumMid, "UTF-8") + "&format=json&inCharset=utf8&outCharset=utf-8";
                    JSONObject res = getJson(url, mapOf("Referer", "https://y.qq.com/"));
                    JSONObject data = res.optJSONObject("data");
                    if (data != null) {
                        String an = optCleanString(data, "name");
                        if (!an.isEmpty()) albumName = an;
                        releaseDate = optCleanString(data, "aDate");
                        company = optCleanString(data, "company");
                        String singerMid = optCleanString(data, "singermid");
                        if (!singerMid.isEmpty()) {
                            artistPhoto = "https://y.gtimg.cn/music/photo_new/T001R500x500M000" + singerMid + ".jpg";
                        }
                        hdCover = "https://y.gtimg.cn/music/photo_new/T002R800x800M000" + albumMid + ".jpg";
                    }
                }
            } catch (Exception ignored) {
            }

            // 2. Supplement artist photo & release metadata from NetEase if still missing
            if ((artistPhoto.isEmpty() || releaseDate.isEmpty() || hdCover.isEmpty()) && !track.isLocal()) {
                try {
                    String ncmId = (track.platform == Models.Platform.NETEASE) ? track.platformId : findMatchingNeteaseId(track);
                    if (ncmId != null && !ncmId.isEmpty()) {
                        JSONObject sRes = getJson(
                            NETEASE_API + "/song/detail/?ids=[" + URLEncoder.encode(ncmId, "UTF-8") + "]",
                            mapOf("Referer", NETEASE + "/")
                        );
                        JSONArray songs = sRes.optJSONArray("songs");
                        JSONObject s0 = (songs != null && songs.length() > 0) ? songs.optJSONObject(0) : null;
                        if (s0 != null) {
                            JSONObject al = s0.optJSONObject("album");
                            if (al != null) {
                                if (albumName.isEmpty()) albumName = optCleanString(al, "name");
                                if (hdCover.isEmpty()) {
                                    String pic = optCleanString(al, "picUrl");
                                    if (!pic.isEmpty()) hdCover = pic + "?param=800y800";
                                }
                                long pub = al.optLong("publishTime", 0L);
                                if (releaseDate.isEmpty() && pub > 0) {
                                    releaseDate = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(pub));
                                }
                                if (company.isEmpty()) company = optCleanString(al, "company");
                            }
                            if (artistPhoto.isEmpty()) {
                                JSONArray ars = s0.optJSONArray("artists");
                                JSONObject ar0 = (ars != null && ars.length() > 0) ? ars.optJSONObject(0) : null;
                                long artistId = ar0 == null ? 0L : ar0.optLong("id", 0L);
                                if (artistId > 0) {
                                    JSONObject aRes = getJson(
                                        NETEASE_API + "/v1/artist/" + artistId,
                                        mapOf("Referer", NETEASE + "/")
                                    );
                                    JSONObject art = aRes.optJSONObject("artist");
                                    String pic = art == null ? "" : optCleanString(art, "picUrl");
                                    if (!pic.isEmpty()) artistPhoto = pic + "?param=500y500";
                                }
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            }

            return new Models.SongVisuals(
                hdCover.isEmpty() ? track.coverUrl : hdCover,
                artistPhoto,
                track.artist,
                albumName,
                releaseDate,
                company
            );
        });
    }

    private static String upgradeCoverToHd(String url) {
        if (url == null || url.isEmpty()) return "";
        if (url.contains("T002R300x300M000")) return url.replace("T002R300x300M000", "T002R800x800M000");
        if (url.contains("T002R500x500M000")) return url.replace("T002R500x500M000", "T002R800x800M000");
        if (url.contains("?param=320y320")) return url.replace("?param=320y320", "?param=800y800");
        if (url.contains("?param=360y360")) return url.replace("?param=360y360", "?param=800y800");
        if (url.contains("?param=500y500")) return url.replace("?param=500y500", "?param=800y800");
        if (url.contains("~c5_320x320.jpg")) return url.replace("~c5_320x320.jpg", "~c5_800x800.jpg");
        return url;
    }

    private static String extractQqAlbumMid(String coverUrl) {
        if (coverUrl == null || coverUrl.isEmpty()) return "";
        Matcher m = QQ_ALBUM_MID_PATTERN.matcher(coverUrl);
        return m.find() ? m.group(1) : "";
    }

    // ---- Hot Comments ----

    void fetchHotComments(Models.Track track, Callback<List<Models.CommentItem>> cb) {
        if (track == null || track.isLocal()) {
            cb.onSuccess(Collections.emptyList());
            return;
        }
        run(cb, () -> {
            String ncmId = (track.platform == Models.Platform.NETEASE) ? track.platformId : findMatchingNeteaseId(track);
            if (ncmId == null || ncmId.isEmpty()) return Collections.emptyList();

            JSONObject res = getJson(
                NETEASE_API + "/v1/resource/hotcomments/R_SO_4_" + ncmId + "?limit=20&offset=0",
                mapOf("Referer", NETEASE + "/")
            );
            JSONArray arr = res.optJSONArray("hotComments");
            List<Models.CommentItem> out = new ArrayList<>();
            if (arr == null) return out;
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item == null) continue;
                JSONObject user = item.optJSONObject("user");
                String nick = user == null ? "音乐同好" : optCleanString(user, "nickname");
                String content = optCleanString(item, "content").replace("\n", " ").trim();
                long likes = item.optLong("likedCount", 0);
                long time = item.optLong("time", 0);
                String tStr = time > 0 ? sdf.format(new Date(time)) : "";
                if (!content.isEmpty()) {
                    out.add(new Models.CommentItem(nick.isEmpty() ? "音乐同好" : nick, content, likes, tStr));
                }
            }
            return out;
        });
    }

    // ---- Multi-Platform QR Login (NetEase + QQ Music QQ QR + QQ Music WeChat QR) ----

    void createQrForChannel(Models.LoginChannel channel, Callback<Models.QrLogin> cb) {
        if (channel == Models.LoginChannel.QQ_MUSIC_QQ) {
            createQqQr(cb);
        } else if (channel == Models.LoginChannel.QQ_MUSIC_WX) {
            createWechatQqQr(cb);
        } else if (channel == Models.LoginChannel.KUGOU) {
            createKugouQr(cb);
        } else {
            createNeteaseQr(cb);
        }
    }

    void checkQrForChannel(Models.QrLogin qr, Callback<Models.LoginState> cb) {
        if (qr == null) {
            cb.onError("无效二维码会话");
            return;
        }
        if (qr.channel == Models.LoginChannel.QQ_MUSIC_QQ) {
            checkQqQr(qr, cb);
        } else if (qr.channel == Models.LoginChannel.QQ_MUSIC_WX) {
            checkWechatQqQr(qr, cb);
        } else if (qr.channel == Models.LoginChannel.KUGOU) {
            checkKugouQr(qr, cb);
        } else {
            checkNeteaseQr(qr.key, cb);
        }
    }

    // 4) KuGou Official QR Login (login-user.kugou.com/v2/qrcode + MD5 signature)
    private static String signKugouParams(java.util.TreeMap<String, String> sorted) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append(KUGOU_WEB_SALT);
        for (Map.Entry<String, String> e : sorted.entrySet()) {
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        sb.append(KUGOU_WEB_SALT);
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
        byte[] digest = md.digest(sb.toString().getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            hex.append(Character.forDigit((b >> 4) & 0xF, 16));
            hex.append(Character.forDigit(b & 0xF, 16));
        }
        return hex.toString();
    }

    private static String buildKugouSignedUrl(String baseUrl, java.util.TreeMap<String, String> sorted) throws Exception {
        String sig = signKugouParams(sorted);
        StringBuilder qs = new StringBuilder(baseUrl).append('?');
        for (Map.Entry<String, String> e : sorted.entrySet()) {
            qs.append(e.getKey()).append('=').append(URLEncoder.encode(e.getValue(), "UTF-8")).append('&');
        }
        qs.append("signature=").append(sig);
        return qs.toString();
    }

    private void createKugouQr(Callback<Models.QrLogin> cb) {
        run(cb, () -> {
            java.util.TreeMap<String, String> params = new java.util.TreeMap<>();
            params.put("appid", "1014");
            params.put("clienttime", String.valueOf(System.currentTimeMillis()));
            params.put("clientver", "20000");
            params.put("dfid", "-");
            params.put("mid", "211008");
            params.put("plat", "4");
            params.put("qrcode_txt", "https://h5.kugou.com/apps/loginQRCode/html/index.html?appid=1014&");
            params.put("srcappid", "2919");
            params.put("type", "1");
            params.put("uuid", "-");

            String url = buildKugouSignedUrl("https://login-user.kugou.com/v2/qrcode", params);
            JSONObject res = getJson(url, mapOf("User-Agent", QISHUI_PC_UA));
            JSONObject data = res.optJSONObject("data");
            String qrKey = data == null ? "" : optCleanString(data, "qrcode");
            if (qrKey.isEmpty()) {
                throw new IOException("酷狗二维码申请失败 (code=" + res.optInt("error_code", -1) + ")");
            }
            Bitmap bmp = null;
            String imgData = optCleanString(data, "qrcode_img");
            if (imgData.contains("base64,")) {
                try {
                    String b64 = imgData.substring(imgData.indexOf("base64,") + 7);
                    byte[] raw = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
                    bmp = BitmapFactory.decodeByteArray(raw, 0, raw.length);
                } catch (Exception ignored) {
                }
            }
            String scanUrl = "https://h5.kugou.com/apps/loginQRCode/html/index.html?appid=1014&qrcode=" + qrKey;
            if (bmp == null) bmp = createQrBitmap(scanUrl, 420);
            return new Models.QrLogin(Models.LoginChannel.KUGOU, qrKey, scanUrl, "", bmp);
        });
    }

    private void checkKugouQr(Models.QrLogin qr, Callback<Models.LoginState> cb) {
        run(cb, () -> {
            java.util.TreeMap<String, String> params = new java.util.TreeMap<>();
            params.put("appid", "1014");
            params.put("clienttime", String.valueOf(System.currentTimeMillis()));
            params.put("clientver", "20000");
            params.put("dfid", "-");
            params.put("mid", "211008");
            params.put("plat", "4");
            params.put("qrcode", qr.key);
            params.put("srcappid", "2919");
            params.put("uuid", "-");

            String url = buildKugouSignedUrl("https://login-user.kugou.com/v2/get_userinfo_qrcode", params);
            JSONObject res = getJson(url, mapOf("User-Agent", QISHUI_PC_UA));
            JSONObject data = res.optJSONObject("data");
            int st = data == null ? 0 : data.optInt("status", 0);
            if (st == 4) {
                String uid = optCleanString(data, "userid");
                String token = optCleanString(data, "token");
                String nick = optCleanString(data, "nickname");
                if (nick.isEmpty()) nick = "酷狗用户";
                saveKugouSession(uid, token, nick);
                return new Models.LoginState(803, true, uid, nick, "", "酷狗音乐登录成功");
            }
            if (st == 2) {
                return new Models.LoginState(802, false, "", "", "", "已扫码，请在手机酷狗 App 点击确认登录");
            }
            if (st == 0) {
                return new Models.LoginState(800, false, "", "", "", "酷狗二维码已过期，按确认键刷新");
            }
            return new Models.LoginState(801, false, "", "", "", "等待手机酷狗音乐 App 扫码...");
        });
    }

    // 1) NetEase QR Login (Fixed: noCookie on QR endpoints, clean Set-Cookie parsing, sync commit, guaranteed 803 refresh!)
    private void createNeteaseQr(Callback<Models.QrLogin> cb) {
        run(cb, () -> {
            JSONObject res = postNetease(NETEASE_INTERFACE + "/login/qrcode/unikey", mapOf(
                "type", "3",
                "timestamp", String.valueOf(System.currentTimeMillis())
            ), false).json;
            String key = optCleanString(res, "unikey");
            if (key.isEmpty() && res.optJSONObject("data") != null) {
                key = optCleanString(res.optJSONObject("data"), "unikey");
            }
            if (key.isEmpty()) throw new IOException("无法获取网易云二维码");
            String url = NETEASE + "/login?codekey=" + URLEncoder.encode(key, "UTF-8");
            return new Models.QrLogin(Models.LoginChannel.NETEASE, key, url, "", createQrBitmap(url, 420));
        });
    }

    private void checkNeteaseQr(String key, Callback<Models.LoginState> cb) {
        run(cb, () -> {
            HttpResult res = postNetease(NETEASE_INTERFACE + "/login/qrcode/client/login", mapOf(
                "key", key,
                "type", "3",
                "timestamp", String.valueOf(System.currentTimeMillis())
            ), false);
            int code = res.json.optInt("code", 0);
            if (code == 803) {
                String bodyCookie = optCleanString(res.json, "cookie");
                // Clear stale cookie first so fresh MUSIC_U is clean
                prefs.edit().remove(KEY_NETEASE_COOKIE).commit();
                if (!bodyCookie.isEmpty()) saveNeteaseCookie(bodyCookie);
                if (!res.setCookie.isEmpty()) saveNeteaseCookie(res.setCookie);

                // Immediately fetch real profile synchronously so projector refreshes in ONE shot!
                Models.LoginState profile = fetchNeteaseLoginStatusSync();
                if (profile.loggedIn) return profile;

                // Even if account endpoint lagged or returned null profile, 803 means phone confirmed!
                String nick = optCleanString(res.json, "nickname");
                return new Models.LoginState(
                    803,
                    true,
                    "",
                    nick.isEmpty() ? "网易云用户" : nick,
                    "",
                    "登录成功"
                );
            }
            String rawMsg = optCleanString(res.json, "message");
            String msg = rawMsg.isEmpty() ? neteaseQrMessage(code) : rawMsg;
            if (code == 802) {
                String nick = optCleanString(res.json, "nickname");
                msg = nick.isEmpty() ? "已扫码！请在手机网易云点击「确认登录」" : ("已扫码（" + nick + "），请在手机点击确认");
            }
            return new Models.LoginState(code, false, "", "", "", msg);
        });
    }

    void fetchLoginStatus(Callback<Models.LoginState> cb) {
        if (neteaseCookie().isEmpty()) {
            cb.onSuccess(new Models.LoginState(0, false, "", "", "", "未登录"));
            return;
        }
        run(cb, this::fetchNeteaseLoginStatusSync);
    }

    private Models.LoginState fetchNeteaseLoginStatusSync() throws Exception {
        String[] endpoints = new String[]{
            NETEASE_API + "/nuser/account/get",
            NETEASE_INTERFACE + "/nuser/account/get",
            NETEASE_INTERFACE + "/w/nuser/account/get"
        };
        for (String ep : endpoints) {
            try {
                JSONObject res = postNetease(ep, mapOf(
                    "timestamp", String.valueOf(System.currentTimeMillis())
                ), true).json;
                JSONObject profile = res.optJSONObject("profile");
                JSONObject account = res.optJSONObject("account");
                if (profile == null && res.optJSONObject("data") != null) {
                    profile = res.optJSONObject("data").optJSONObject("profile");
                    account = res.optJSONObject("data").optJSONObject("account");
                }
                String uid = profile == null ? "" : String.valueOf(profile.optLong("userId", 0));
                if ((uid.isEmpty() || "0".equals(uid)) && account != null) {
                    uid = String.valueOf(account.optLong("id", 0));
                }
                if (!uid.isEmpty() && !"0".equals(uid)) {
                    String nick = profile == null ? "" : optCleanString(profile, "nickname");
                    String avatar = profile == null ? "" : optCleanString(profile, "avatarUrl");
                    return new Models.LoginState(200, true, uid, nick.isEmpty() ? "网易云用户" : nick, avatar, "已登录");
                }
            } catch (Exception ignored) {
            }
        }
        boolean hasMusicU = neteaseCookie().contains("MUSIC_U=");
        return new Models.LoginState(hasMusicU ? 200 : 0, hasMusicU, "", hasMusicU ? "网易云用户" : "", "", hasMusicU ? "已登录" : "未登录");
    }

    // 2) QQ Music — QQ QR Login (ptqrshow -> ptqrlogin -> check_sig -> OAuth authorize -> musicu QQLogin)
    private void createQqQr(Callback<Models.QrLogin> cb) {
        run(cb, () -> {
            String qrUrl = "https://ssl.ptlogin2.qq.com/ptqrshow?appid=716027609&e=2&l=M&s=3&d=72&v=4&t="
                + Math.random() + "&daid=383&pt_3rd_aid=100497308";
            Request req = new Request.Builder()
                .url(qrUrl)
                .header("User-Agent", UA_BROWSER)
                .header("Referer", "https://xui.ptlogin2.qq.com/")
                .build();
            try (Response resp = http.newCall(req).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) throw new IOException("无法获取 QQ 登录二维码");
                byte[] png = resp.body().bytes();
                String qrsig = extractCookieValue(resp.headers("Set-Cookie"), "qrsig");
                if (qrsig.isEmpty()) throw new IOException("QQ 二维码会话缺少 qrsig");
                Bitmap bmp = BitmapFactory.decodeByteArray(png, 0, png.length);
                if (bmp == null) throw new IOException("QQ 二维码解码失败");
                return new Models.QrLogin(Models.LoginChannel.QQ_MUSIC_QQ, qrsig, qrUrl, qrsig, bmp);
            }
        });
    }

    private void checkQqQr(Models.QrLogin qr, Callback<Models.LoginState> cb) {
        run(cb, () -> {
            String qrsig = qr.sessionToken;
            long token = calcPtQrToken(qrsig);
            String pollUrl = "https://ssl.ptlogin2.qq.com/ptqrlogin?u1="
                + URLEncoder.encode("https://graph.qq.com/oauth2.0/login_jump", "UTF-8")
                + "&ptqrtoken=" + token + "&ptredirect=0&h=1&t=1&g=1&from_ui=1&ptlang=2052"
                + "&action=0-0-" + System.currentTimeMillis()
                + "&js_ver=20102616&js_type=1&login_sig=&pt_uistyle=40"
                + "&aid=716027609&daid=383&pt_3rd_aid=100497308&has_onekey=1";
            Request req = new Request.Builder()
                .url(pollUrl)
                .header("User-Agent", UA_BROWSER)
                .header("Referer", "https://xui.ptlogin2.qq.com/")
                .header("Cookie", "qrsig=" + qrsig)
                .build();
            String body;
            try (Response resp = http.newCall(req).execute()) {
                body = resp.body() == null ? "" : resp.body().string();
            }
            String[] fields = parsePtuiCb(body);
            if (fields.length < 5) {
                return new Models.LoginState(801, false, "", "", "", "等待手机 QQ 扫码...");
            }
            String ptCode = fields[0];
            String checkSigUrl = fields[2];
            String ptMsg = fields[4];
            String ptNick = fields.length > 5 ? fields[5] : "";

            if ("66".equals(ptCode)) {
                return new Models.LoginState(801, false, "", "", "", "请使用手机 QQ 扫码登录 QQ 音乐");
            }
            if ("67".equals(ptCode)) {
                return new Models.LoginState(802, false, "", ptNick, "", "手机 QQ 已扫码！请在手机上点击「确认登录」");
            }
            if ("65".equals(ptCode)) {
                return new Models.LoginState(800, false, "", "", "", "QQ 二维码已过期，按确认键刷新");
            }
            if ("0".equals(ptCode) && checkSigUrl.startsWith("http")) {
                return exchangeQqCheckSigForMusicKey(checkSigUrl, ptNick);
            }
            return new Models.LoginState(801, false, "", "", "", ptMsg.isEmpty() ? "等待扫码..." : ptMsg);
        });
    }

    private Models.LoginState exchangeQqCheckSigForMusicKey(String checkSigUrl, String fallbackNick) throws Exception {
        // Step 1: Visit check_sig (no redirect) to capture p_skey, skey, uin
        Map<String, String> jar = new LinkedHashMap<>();
        Request r1 = new Request.Builder()
            .url(checkSigUrl)
            .header("User-Agent", UA_BROWSER)
            .build();
        try (Response resp1 = noRedirectHttp.newCall(r1).execute()) {
            collectCookiesIntoMap(jar, resp1.headers("Set-Cookie"));
            String loc = resp1.header("Location");
            if (loc != null && loc.startsWith("http")) {
                Request r1b = new Request.Builder()
                    .url(loc)
                    .header("User-Agent", UA_BROWSER)
                    .header("Cookie", formatCookieMap(jar))
                    .build();
                try (Response resp1b = noRedirectHttp.newCall(r1b).execute()) {
                    collectCookiesIntoMap(jar, resp1b.headers("Set-Cookie"));
                }
            }
        }
        String pSkey = jar.containsKey("p_skey") ? jar.get("p_skey") : jar.get("skey");
        if (pSkey == null) pSkey = "";
        long gtk = calcGtk(pSkey);

        // Step 2: Authorize graph.qq.com to obtain OAuth code for QQ Music (client_id=100497308)
        FormBody form = new FormBody.Builder(StandardCharsets.UTF_8)
            .add("response_type", "code")
            .add("client_id", "100497308")
            .add("redirect_uri", "https://y.qq.com/portal/wx_redirect.html?login_type=1&surl=https://y.qq.com/")
            .add("scope", "get_user_info,get_app_friends")
            .add("state", "state")
            .add("switch", "")
            .add("from_ptlogin", "1")
            .add("src", "1")
            .add("update_auth", "1")
            .add("openapi", "1010_1030")
            .add("g_tk", String.valueOf(gtk))
            .add("auth_time", String.valueOf(System.currentTimeMillis()))
            .add("ui", java.util.UUID.randomUUID().toString())
            .build();
        Request r2 = new Request.Builder()
            .url("https://graph.qq.com/oauth2.0/authorize")
            .post(form)
            .header("User-Agent", UA_BROWSER)
            .header("Referer", "https://graph.qq.com/oauth2.0/show?which=Login&display=pc&response_type=code&client_id=100497308")
            .header("Cookie", formatCookieMap(jar))
            .build();
        String code = "";
        try (Response resp2 = noRedirectHttp.newCall(r2).execute()) {
            String loc = resp2.header("Location");
            if (loc != null) {
                Matcher m = Pattern.compile("[?&]code=([^&]+)").matcher(loc);
                if (m.find()) code = m.group(1);
            }
        }
        if (code.isEmpty()) {
            throw new IOException("QQ 授权码获取失败，请尝试微信扫码或重新扫码");
        }
        return exchangeCodeWithQqMusicu(code, 1, fallbackNick);
    }

    // 3) QQ Music — WeChat QR Login (open.weixin.qq.com -> lp.open.weixin.qq.com -> musicu Login)
    private void createWechatQqQr(Callback<Models.QrLogin> cb) {
        run(cb, () -> {
            String pageUrl = "https://open.weixin.qq.com/connect/qrconnect?appid=wx48db31d50e334801"
                + "&redirect_uri=https%3A%2F%2Fy.qq.com%2Fportal%2Fwx_redirect.html%3Flogin_type%3D2%26surl%3Dhttps%3A%2F%2Fy.qq.com%2F"
                + "&response_type=code&scope=snsapi_login&state=STATE#wechat_redirect";
            String html = getText(pageUrl, null);
            Matcher m = WX_UUID_PATTERN.matcher(html);
            if (!m.find()) throw new IOException("无法获取微信登录二维码");
            String uuid = m.group(1);
            String imgUrl = "https://open.weixin.qq.com/connect/qrcode/" + uuid;
            Request req = new Request.Builder()
                .url(imgUrl)
                .header("User-Agent", UA_BROWSER)
                .header("Referer", "https://open.weixin.qq.com/")
                .build();
            try (Response resp = http.newCall(req).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) throw new IOException("微信二维码下载失败");
                byte[] bytes = resp.body().bytes();
                Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                if (bmp == null) throw new IOException("微信二维码解码失败");
                return new Models.QrLogin(Models.LoginChannel.QQ_MUSIC_WX, uuid, imgUrl, uuid, bmp);
            }
        });
    }

    private void checkWechatQqQr(Models.QrLogin qr, Callback<Models.LoginState> cb) {
        run(cb, () -> {
            String pollUrl = "https://lp.open.weixin.qq.com/connect/l/qrconnect?uuid="
                + URLEncoder.encode(qr.sessionToken, "UTF-8") + "&_=" + System.currentTimeMillis();
            Request req = new Request.Builder()
                .url(pollUrl)
                .header("User-Agent", UA_BROWSER)
                .header("Referer", "https://open.weixin.qq.com/")
                .build();
            String body;
            try (Response resp = shortPollHttp.newCall(req).execute()) {
                body = resp.body() == null ? "" : resp.body().string();
            } catch (java.net.SocketTimeoutException timeout) {
                // Normal for WeChat long-polling while waiting for scan
                return new Models.LoginState(801, false, "", "", "", "请使用微信扫码登录 QQ 音乐");
            }
            Matcher em = WX_ERRCODE_PATTERN.matcher(body);
            int err = em.find() ? (int) parseLongSafe(em.group(1)) : 408;
            if (err == 408) {
                return new Models.LoginState(801, false, "", "", "", "请使用微信扫码登录 QQ 音乐");
            }
            if (err == 404) {
                return new Models.LoginState(802, false, "", "", "", "微信已扫码！请在手机微信点击「确认登录」");
            }
            if (err == 402 || err == 403) {
                return new Models.LoginState(800, false, "", "", "", "微信二维码已过期或取消，按确认键刷新");
            }
            if (err == 405) {
                Matcher cm = WX_CODE_PATTERN.matcher(body);
                String wxCode = cm.find() ? cm.group(1) : "";
                if (wxCode.isEmpty()) throw new IOException("微信未返回授权码");
                return exchangeCodeWithQqMusicu(wxCode, 2, "QQ音乐微信用户");
            }
            return new Models.LoginState(801, false, "", "", "", "等待微信扫码...");
        });
    }

    private Models.LoginState exchangeCodeWithQqMusicu(String authCode, int loginType, String fallbackNick) throws Exception {
        JSONObject payload = new JSONObject();
        payload.put("comm", new JSONObject()
            .put("tmeLoginType", String.valueOf(loginType))
            .put("ct", 24)
            .put("cv", 0));

        if (loginType == 1) {
            payload.put("req", new JSONObject()
                .put("module", "QQConnectLogin.LoginServer")
                .put("method", "QQLogin")
                .put("param", new JSONObject().put("code", authCode)));
        } else {
            payload.put("req", new JSONObject()
                .put("module", "music.login.LoginServer")
                .put("method", "Login")
                .put("param", new JSONObject()
                    .put("code", authCode)
                    .put("strAppid", "wx48db31d50e334801")
                    .put("loginMode", 2)));
        }

        JSONObject res = postJson(QQ_MUSICU, payload.toString(), mapOf("Referer", "https://y.qq.com/"));
        JSONObject reqObj = res.optJSONObject("req");
        JSONObject data = reqObj == null ? null : reqObj.optJSONObject("data");
        if (data == null) throw new IOException("QQ 音乐换取登录态失败");

        String musickey = optCleanString(data, "musickey");
        String uin = optCleanString(data, "str_musicid");
        if (uin.isEmpty()) {
            long idNum = data.optLong("musicid", 0);
            if (idNum > 0) uin = String.valueOf(idNum);
        }
        String nick = optCleanString(data, "nick");
        if (nick.isEmpty()) nick = fallbackNick;
        if (musickey.isEmpty() || uin.isEmpty()) {
            throw new IOException("QQ 音乐未返回有效 musickey");
        }
        saveQqCredentials(uin, musickey, nick.isEmpty() ? ("QQ " + uin) : nick);
        return new Models.LoginState(803, true, uin, getQqNickname(), "", "QQ 音乐登录成功");
    }

    // ---- User Playlists (NetEase + QQ Music) ----

    void fetchUserPlaylists(String userId, Callback<List<Models.Playlist>> cb) {
        run(cb, () -> {
            JSONObject res = postNetease(NETEASE_API + "/user/playlist", mapOf(
                "uid", userId,
                "limit", "50",
                "offset", "0",
                "timestamp", String.valueOf(System.currentTimeMillis())
            ), true).json;
            List<Models.Playlist> out = parseNeteasePlaylists(res.optJSONArray("playlist"), "user");
            if (!out.isEmpty()) saveCachedPlaylistList(KEY_CACHE_NCM_PL, out);
            return out;
        });
    }

    void fetchQqUserPlaylists(Callback<List<Models.Playlist>> cb) {
        if (!isQqLoggedIn()) {
            cb.onSuccess(Collections.emptyList());
            return;
        }
        run(cb, () -> {
            String uin = getQqUin();
            String url = "https://c.y.qq.com/rsc/fcgi-bin/fcg_get_profile_homepage.fcg?format=json&inCharset=utf8&outCharset=utf-8&cid=205360838&ct=20&userid="
                + URLEncoder.encode(uin, "UTF-8") + "&reqfrom=1&reqtype=0";
            Map<String, String> headers = mapOf("Referer", "https://y.qq.com/", "Cookie", qqCookieHeader());
            JSONObject res = getJson(url, headers);
            JSONObject data = res.optJSONObject("data");
            List<Models.Playlist> out = new ArrayList<>();
            if (data == null) return out;

            JSONObject mymusic = data.optJSONObject("mymusic");
            if (mymusic == null && data.optJSONArray("mymusic") != null && data.optJSONArray("mymusic").length() > 0) {
                mymusic = data.optJSONArray("mymusic").optJSONObject(0);
            }
            if (mymusic != null) {
                String favId = optCleanString(mymusic, "id");
                if (!favId.isEmpty() && !"0".equals(favId)) {
                    out.add(new Models.Playlist(
                        favId, Models.Platform.QQ, "QQ 音乐 · 我喜欢",
                        mymusic.optString("subtitle", ""),
                        optCleanString(mymusic, "laypic"),
                        mymusic.optInt("num0", 0), 0, "user", null
                    ));
                }
            }
            JSONObject mydiss = data.optJSONObject("mydiss");
            JSONArray list = mydiss == null ? null : mydiss.optJSONArray("list");
            if (list != null) {
                for (int i = 0; i < list.length(); i++) {
                    JSONObject item = list.optJSONObject(i);
                    if (item == null) continue;
                    String id = optCleanString(item, "dissid");
                    if (id.isEmpty()) continue;
                    out.add(new Models.Playlist(
                        id, Models.Platform.QQ,
                        optCleanString(item, "title"),
                        optCleanString(item, "subtitle"),
                        optCleanString(item, "picurl"),
                        0, 0, "user", null
                    ));
                }
            }
            if (!out.isEmpty()) saveCachedPlaylistList(KEY_CACHE_QQ_PL, out);
            return out;
        });
    }

    void logoutNetease() {
        prefs.edit().remove(KEY_NETEASE_COOKIE).remove(KEY_CACHE_NCM_PL).commit();
    }

    // ---- Fast 2-Tier Bitmap Loading (RAM LruCache + Disk Cache + In-Flight Deduplication + Dedicated Pool) ----

    Bitmap getCachedBitmap(String url) {
        if (url == null || url.isEmpty()) return null;
        Bitmap bmp = imageCache.get(url);
        return (bmp != null && !bmp.isRecycled()) ? bmp : null;
    }

    void loadBitmap(String url, Callback<Bitmap> cb) {
        if (url == null || url.isEmpty()) {
            if (cb != null) cb.onError("empty url");
            return;
        }
        Bitmap cached = getCachedBitmap(url);
        if (cached != null) {
            if (cb != null) cb.onSuccess(cached);
            return;
        }
        Long failUntil = failedBitmapUntil.get(url);
        if (failUntil != null && SystemClock.uptimeMillis() < failUntil) {
            return;
        }

        boolean shouldLaunch = false;
        synchronized (inFlightBitmaps) {
            List<Callback<Bitmap>> waiters = inFlightBitmaps.get(url);
            if (waiters != null) {
                if (cb != null && waiters.size() < 4) waiters.add(cb);
                return;
            }
            waiters = new ArrayList<>(2);
            if (cb != null) waiters.add(cb);
            inFlightBitmaps.put(url, waiters);
            shouldLaunch = true;
        }
        if (!shouldLaunch) return;

        imageExecutor.execute(() -> {
            Bitmap result = null;
            String errMsg = "decode failed";
            try {
                boolean isHd = url.contains("800x800") || url.contains("800y800");
                int targetMax = isHd ? 800 : 420;
                File diskFile = coverCacheFile(url);
                byte[] data = readDiskBytes(diskFile);
                if (data == null || data.length < 64) {
                    String fetchUrl = normalizeThumbUrl(url);
                    Request req = new Request.Builder()
                        .url(fetchUrl)
                        .header("User-Agent", UA_BROWSER)
                        .build();
                    try (Response resp = imageHttp.newCall(req).execute()) {
                        if (!resp.isSuccessful() || resp.body() == null) {
                            throw new IOException("HTTP " + resp.code());
                        }
                        data = resp.body().bytes();
                        if (data.length >= 64) {
                            writeDiskBytes(diskFile, data);
                        }
                    }
                }
                if (data != null && data.length >= 64) {
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(data, 0, data.length, opts);
                    int sample = 1;
                    while (opts.outWidth / sample > targetMax || opts.outHeight / sample > targetMax) sample *= 2;
                    opts.inJustDecodeBounds = false;
                    opts.inSampleSize = sample;
                    opts.inPreferredConfig = isHd ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
                    result = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
                }
            } catch (Exception e) {
                errMsg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }

            List<Callback<Bitmap>> waiters;
            synchronized (inFlightBitmaps) {
                waiters = inFlightBitmaps.remove(url);
            }
            if (result != null) {
                failedBitmapUntil.remove(url);
                imageCache.put(url, result);
                final Bitmap finalBmp = result;
                if (waiters != null && !waiters.isEmpty()) {
                    main.post(() -> {
                        for (Callback<Bitmap> w : waiters) w.onSuccess(finalBmp);
                    });
                }
            } else {
                failedBitmapUntil.put(url, SystemClock.uptimeMillis() + 45_000L);
                final String finalErr = errMsg;
                if (waiters != null && !waiters.isEmpty()) {
                    main.post(() -> {
                        for (Callback<Bitmap> w : waiters) w.onError(finalErr);
                    });
                }
            }
        });
    }

    private static String normalizeThumbUrl(String url) {
        if (url == null || url.isEmpty()) return "";
        if (url.contains("800x800") || url.contains("800y800")) return url;
        if (url.contains("music.126.net")) {
            if (!url.contains("?param=")) return url + "?param=360y360";
            if (url.contains("?param=500y500")) return url.replace("?param=500y500", "?param=360y360");
            if (url.contains("?param=460y460")) return url.replace("?param=460y460", "?param=360y360");
        }
        if (url.contains("T002R500x500M000")) {
            return url.replace("T002R500x500M000", "T002R300x300M000");
        }
        if (url.contains("~c5_500x500.jpg")) {
            return url.replace("~c5_500x500.jpg", "~c5_320x320.jpg");
        }
        return url;
    }

    private File coverCacheFile(String url) {
        return new File(coverCacheDir, sha1Hex(url) + ".img");
    }

    private static byte[] readDiskBytes(File f) {
        if (f == null || !f.exists() || f.length() < 64 || f.length() > 4 * 1024 * 1024) return null;
        try (FileInputStream in = new FileInputStream(f)) {
            int len = (int) f.length();
            byte[] buf = new byte[len];
            int off = 0;
            while (off < len) {
                int r = in.read(buf, off, len - off);
                if (r <= 0) break;
                off += r;
            }
            return off == len ? buf : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void writeDiskBytes(File f, byte[] data) {
        if (f == null || data == null || data.length == 0) return;
        File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(data);
            out.flush();
        } catch (Exception ignored) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(f)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    private void pruneCoverCacheAsync() {
        imageExecutor.execute(() -> {
            try {
                File[] files = coverCacheDir.listFiles();
                if (files == null || files.length <= 280) return;
                Arrays.sort(files, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
                int toDelete = files.length - 220;
                for (int i = 0; i < toDelete; i++) {
                    //noinspection ResultOfMethodCallIgnored
                    files[i].delete();
                }
            } catch (Exception ignored) {
            }
        });
    }

    private static String sha1Hex(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] digest = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(String.format(Locale.US, "%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }

    static Bitmap createQrBitmap(String text, int size) throws WriterException {
        Map<EncodeHintType, Object> hints = new HashMap<>();
        hints.put(EncodeHintType.MARGIN, 1);
        hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
        hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
        BitMatrix matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints);
        int[] pixels = new int[size * size];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                pixels[y * size + x] = matrix.get(x, y) ? 0xFF0E1422 : 0xFFFFFFFF;
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888);
    }

    // ---- HTTP & Cookie Helpers ----

    private HttpResult postNetease(String url, Map<String, String> params, boolean withCookie) throws Exception {
        FormBody.Builder form = new FormBody.Builder(StandardCharsets.UTF_8);
        for (Map.Entry<String, String> entry : params.entrySet()) form.add(entry.getKey(), entry.getValue());
        Request.Builder rb = new Request.Builder()
            .url(url)
            .post(form.build())
            .header("User-Agent", UA_BROWSER)
            .header("Referer", NETEASE + "/")
            .header("Accept", "application/json,text/plain,*/*");
        if (withCookie && !neteaseCookie().isEmpty()) {
            rb.header("Cookie", "os=pc; appver=8.9.75; " + neteaseCookie());
        } else {
            rb.header("Cookie", "os=pc; appver=8.9.75");
        }
        try (Response resp = http.newCall(rb.build()).execute()) {
            ResponseBody body = resp.body();
            String raw = body == null ? "{}" : body.string();
            if (!resp.isSuccessful()) throw new IOException("HTTP " + resp.code());
            return new HttpResult(new JSONObject(raw), mergeSetCookies(resp.headers("Set-Cookie")));
        }
    }

    private JSONObject postJson(String url, String jsonBody, Map<String, String> headers) throws Exception {
        Request.Builder rb = new Request.Builder()
            .url(url)
            .post(RequestBody.create(jsonBody, JSON_MEDIA))
            .header("User-Agent", UA_BROWSER)
            .header("Accept", "application/json");
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) rb.header(e.getKey(), e.getValue());
        }
        try (Response resp = http.newCall(rb.build()).execute()) {
            ResponseBody body = resp.body();
            String raw = body == null ? "{}" : body.string();
            if (!resp.isSuccessful()) throw new IOException("HTTP " + resp.code());
            return new JSONObject(raw);
        }
    }

    private JSONObject getJson(String url, Map<String, String> headers) throws Exception {
        return new JSONObject(getText(url, headers));
    }

    private String getText(String url, Map<String, String> headers) throws Exception {
        Request.Builder rb = new Request.Builder().url(url).get().header("User-Agent", UA_BROWSER);
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) rb.header(e.getKey(), e.getValue());
        }
        try (Response resp = http.newCall(rb.build()).execute()) {
            ResponseBody body = resp.body();
            String raw = body == null ? "" : body.string();
            if (!resp.isSuccessful()) throw new IOException("HTTP " + resp.code());
            return raw;
        }
    }

    private String neteaseCookie() {
        return prefs.getString(KEY_NETEASE_COOKIE, "").trim();
    }

    private String qqCookieHeader() {
        String uin = getQqUin();
        String key = getQqMusicKey();
        return "uin=" + uin + "; qqmusic_uin=" + uin + "; qm_keyst=" + key + "; qqmusic_key=" + key + "; psrf_qqopenid=0";
    }

    private void saveNeteaseCookie(String incoming) {
        Map<String, String> merged = new LinkedHashMap<>();
        addCleanCookiePairs(merged, neteaseCookie());
        addCleanCookiePairs(merged, incoming);
        if (merged.isEmpty()) return;
        List<String> pairs = new ArrayList<>();
        for (Map.Entry<String, String> entry : merged.entrySet()) {
            pairs.add(entry.getKey() + "=" + entry.getValue());
        }
        prefs.edit().putString(KEY_NETEASE_COOKIE, String.join("; ", pairs)).commit();
    }

    private static void addCleanCookiePairs(Map<String, String> target, String raw) {
        if (raw == null || raw.trim().isEmpty()) return;
        for (String part : raw.split(";")) {
            String token = part.trim();
            int eq = token.indexOf('=');
            if (eq <= 0) continue;
            String k = token.substring(0, eq).trim();
            String v = token.substring(eq + 1).trim();
            if (k.isEmpty() || v.isEmpty() || "null".equalsIgnoreCase(v)) continue;
            if (COOKIE_ATTRS.contains(k.toLowerCase(Locale.US))) continue;
            target.put(k, v);
        }
    }

    private static String mergeSetCookies(List<String> headers) {
        Map<String, String> clean = new LinkedHashMap<>();
        for (String h : headers) {
            if (h == null) continue;
            String first = h.split(";", 2)[0].trim();
            addCleanCookiePairs(clean, first);
        }
        return formatCookieMap(clean);
    }

    private static void collectCookiesIntoMap(Map<String, String> jar, List<String> setCookies) {
        for (String h : setCookies) {
            if (h == null) continue;
            String first = h.split(";", 2)[0].trim();
            addCleanCookiePairs(jar, first);
        }
    }

    private static String extractCookieValue(List<String> setCookies, String wantedName) {
        for (String h : setCookies) {
            if (h == null) continue;
            String first = h.split(";", 2)[0].trim();
            int eq = first.indexOf('=');
            if (eq > 0 && wantedName.equals(first.substring(0, eq).trim())) {
                return first.substring(eq + 1).trim();
            }
        }
        return "";
    }

    private static String formatCookieMap(Map<String, String> jar) {
        List<String> pairs = new ArrayList<>();
        for (Map.Entry<String, String> e : jar.entrySet()) {
            if (!e.getKey().isEmpty() && !e.getValue().isEmpty()) {
                pairs.add(e.getKey() + "=" + e.getValue());
            }
        }
        return String.join("; ", pairs);
    }

    private static long calcPtQrToken(String qrsig) {
        long e = 0;
        for (int i = 0; i < qrsig.length(); i++) {
            e += (e << 5) + qrsig.charAt(i);
        }
        return 2147483647L & e;
    }

    private static long calcGtk(String skey) {
        long hash = 5381;
        if (skey != null) {
            for (int i = 0; i < skey.length(); i++) {
                hash += (hash << 5) + skey.charAt(i);
            }
        }
        return hash & 0x7fffffffL;
    }

    private static String[] parsePtuiCb(String raw) {
        if (raw == null) return new String[0];
        Matcher m = PTUICB_PATTERN.matcher(raw);
        if (!m.find()) return new String[0];
        String inside = m.group(1);
        List<String> parts = new ArrayList<>();
        Matcher itemM = Pattern.compile("'([^']*)'").matcher(inside);
        while (itemM.find()) parts.add(itemM.group(1));
        return parts.toArray(new String[0]);
    }

    private static List<Models.Track> parseNeteaseSongs(JSONArray arr) {
        List<Models.Track> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject raw = arr.optJSONObject(i);
            if (raw != null) out.add(Models.Track.fromNetease(raw));
        }
        return out;
    }

    private static List<Models.Playlist> parseNeteasePlaylists(JSONArray arr, String kind) {
        List<Models.Playlist> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject raw = arr.optJSONObject(i);
            if (raw != null) out.add(Models.Playlist.fromNetease(raw, kind));
        }
        return out;
    }

    private static JSONObject parseKuwoPseudoJson(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        try {
            return new JSONObject(raw);
        } catch (Exception ignored) {
        }
        try {
            StringBuilder sb = new StringBuilder(raw.length());
            boolean inSingle = false;
            for (int i = 0; i < raw.length(); i++) {
                char c = raw.charAt(i);
                if (c == '\'') {
                    if (i > 0 && raw.charAt(i - 1) == '\\') sb.append('\'');
                    else {
                        sb.append('"');
                        inSingle = !inSingle;
                    }
                } else if (c == '"' && inSingle) {
                    sb.append("\\\"");
                } else if (c == '\n' || c == '\r') {
                    sb.append(' ');
                } else {
                    sb.append(c);
                }
            }
            return new JSONObject(sb.toString());
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String optCleanString(JSONObject obj, String key) {
        if (obj == null || obj.isNull(key)) return "";
        String v = obj.optString(key, "").trim();
        return "null".equalsIgnoreCase(v) ? "" : v;
    }

    private static String htmlDecode(String s) {
        if (s == null) return "";
        return s.replace("\\/", "/")
            .replace("\\u0026", "&")
            .replace("\\u0027", "'")
            .replace("&amp;", "&")
            .replace("&nbsp;", " ")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .trim();
    }

    private static String optLyric(JSONObject root, String key) {
        if (root == null) return "";
        JSONObject obj = root.optJSONObject(key);
        return obj == null ? "" : optCleanString(obj, "lyric");
    }

    private static String decodeBase64(String b64) {
        if (b64 == null || b64.isEmpty()) return "";
        try {
            return new String(Base64.decode(b64, Base64.DEFAULT), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String primaryArtistOf(String artist) {
        if (artist == null) return "";
        String[] parts = artist.split("[/,、&]");
        return parts.length > 0 ? parts[0].trim() : artist.trim();
    }

    private static String normalizeKey(String raw) {
        if (raw == null) return "";
        String cleaned = raw.replaceAll("[\\(（\\[【][^\\)）\\]】]*[\\)）\\]】]", "");
        return cleaned.toLowerCase(Locale.ROOT).replaceAll("[^\\u4e00-\\u9fff\\u3040-\\u30ff\\uac00-\\ud7afa-z0-9]", "");
    }

    private static String normalizeKeepBrackets(String raw) {
        if (raw == null) return "";
        return raw.toLowerCase(Locale.ROOT).replaceAll("[^\\u4e00-\\u9fff\\u3040-\\u30ff\\uac00-\\ud7afa-z0-9]", "");
    }

    private static boolean isCoverOrDerivative(String title) {
        if (title == null) return false;
        String lower = title.toLowerCase(Locale.ROOT);
        return lower.contains("原唱") || lower.contains("翻唱") || lower.contains("cover")
            || lower.contains("伴奏") || lower.contains("ktv") || lower.contains("dj")
            || lower.contains("铃声") || lower.contains("纯音乐") || lower.contains("钢琴版")
            || lower.contains("吉他版") || lower.contains("remix") || lower.contains("片段")
            || lower.contains("女声版") || lower.contains("男声版") || lower.contains("深情版")
            || lower.contains("网友改编") || lower.contains("改编") || lower.contains("奥特曼")
            || lower.contains("作业版") || lower.contains("慢摇") || lower.contains("变速");
    }

    private static boolean isLiveVersion(String title) {
        if (title == null) return false;
        String lower = title.toLowerCase(Locale.ROOT);
        return lower.contains("live") || lower.contains("演唱会") || lower.contains("现场");
    }

    private static long parseColonDurationSec(String text) {
        if (text == null || text.isEmpty()) return 0;
        String[] parts = text.trim().split(":");
        try {
            if (parts.length == 2) return Long.parseLong(parts[0]) * 60L + Long.parseLong(parts[1]);
            if (parts.length == 3) return Long.parseLong(parts[0]) * 3600L + Long.parseLong(parts[1]) * 60L + Long.parseLong(parts[2]);
        } catch (Exception ignored) {
        }
        return 0;
    }

    private static String neteaseQrMessage(int code) {
        if (code == 800) return "二维码已过期，按确认键刷新";
        if (code == 801) return "请使用手机网易云音乐 App 扫码";
        if (code == 802) return "已扫码！请在手机上点击「确认登录」";
        if (code == 803) return "登录成功";
        return "等待扫码中...";
    }

    private static long parseLongSafe(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception ignored) {
            return 0;
        }
    }

    private static Map<String, String> mapOf(String... kv) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) map.put(kv[i], kv[i + 1]);
        return map;
    }

    private static <T> T safeFuture(Future<T> future, T fallback, long timeoutSec) {
        try {
            T val = future.get(timeoutSec, TimeUnit.SECONDS);
            return val == null ? fallback : val;
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private <T> void run(Callback<T> cb, Callable<T> task) {
        executor.execute(() -> {
            try {
                T value = task.call();
                main.post(() -> cb.onSuccess(value));
            } catch (Exception error) {
                String msg = error.getMessage();
                if (msg == null || msg.isEmpty()) msg = error.getClass().getSimpleName();
                final String finalMsg = msg;
                main.post(() -> cb.onError(finalMsg));
            }
        });
    }

    void shutdown() {
        executor.shutdownNow();
        subExecutor.shutdownNow();
        imageExecutor.shutdownNow();
        imageCache.evictAll();
    }

    private static final class HttpResult {
        final JSONObject json;
        final String setCookie;

        HttpResult(JSONObject json, String setCookie) {
            this.json = json;
            this.setCookie = setCookie == null ? "" : setCookie;
        }
    }
}
