package com.coda.tv;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class Models {
    enum Platform {
        NETEASE("netease", "网易云", Color.rgb(236, 73, 73)),
        QQ("qq", "QQ音乐", Color.rgb(49, 194, 124)),
        QISHUI("qishui", "汽水音乐", Color.rgb(0, 214, 158)),
        KUWO("kuwo", "酷我", Color.rgb(245, 180, 0)),
        KUGOU("kugou", "酷狗", Color.rgb(43, 140, 255)),
        BILIBILI("bilibili", "B站高音质", Color.rgb(251, 114, 153)),
        CUSTOM("custom", "自定义源", Color.rgb(0, 194, 209)),
        LOCAL("local", "本地", Color.rgb(154, 123, 255));

        final String id;
        final String label;
        final int color;

        Platform(String id, String label, int color) {
            this.id = id;
            this.label = label;
            this.color = color;
        }

        static Platform fromId(String id) {
            if (id != null) {
                for (Platform p : values()) {
                    if (p.id.equalsIgnoreCase(id)) return p;
                }
            }
            return NETEASE;
        }
    }

    enum SourceMode {
        AUTO("auto", "自动智能换源"),
        OFFICIAL("official", "仅官方音源"),
        KUWO_FIRST("kuwo", "优先酷我全曲"),
        CUSTOM_FIRST("custom", "优先自定义源");

        final String id;
        final String label;

        SourceMode(String id, String label) {
            this.id = id;
            this.label = label;
        }

        static SourceMode fromId(String id) {
            for (SourceMode m : values()) if (m.id.equals(id)) return m;
            return AUTO;
        }

        SourceMode next() {
            SourceMode[] all = values();
            return all[(ordinal() + 1) % all.length];
        }
    }

    enum QualityTier {
        STANDARD("standard", "标准 128K", 128000),
        HIGH("high", "极高 320K", 320000),
        LOSSLESS("lossless", "无损 FLAC", 999000),
        HIRES("hires", "Hi-Res 母带", 1999000);

        final String id;
        final String label;
        final int neteaseBr;

        QualityTier(String id, String label, int neteaseBr) {
            this.id = id;
            this.label = label;
            this.neteaseBr = neteaseBr;
        }

        static QualityTier fromId(String id) {
            for (QualityTier q : values()) if (q.id.equals(id)) return q;
            return HIGH;
        }

        QualityTier next() {
            QualityTier[] all = values();
            return all[(ordinal() + 1) % all.length];
        }
    }

    enum PlayMode {
        SEQUENCE("列表循环"),
        SINGLE("单曲循环"),
        SHUFFLE("随机播放");

        final String label;

        PlayMode(String label) {
            this.label = label;
        }

        PlayMode next() {
            PlayMode[] all = values();
            return all[(ordinal() + 1) % all.length];
        }
    }

    enum StartupPage {
        HOME("home", "默认主界面"),
        NOW_PLAYING("now_playing", "默认歌曲详情页"),
        REMEMBER("remember", "记住上次界面");

        final String id;
        final String label;

        StartupPage(String id, String label) {
            this.id = id;
            this.label = label;
        }

        static StartupPage fromId(String id) {
            for (StartupPage p : values()) if (p.id.equals(id)) return p;
            return HOME;
        }

        StartupPage next() {
            StartupPage[] all = values();
            return all[(ordinal() + 1) % all.length];
        }
    }

    enum QishuiFeedMode {
        DEFAULT("default", "默认模式", "官方个性默认推荐流", -1, ""),
        FRESH("fresh", "新鲜模式", "官方新鲜发现推荐流", -1, "fresh"),
        DJ("dj", "DJ模式", "官方高燃 DJ 场景推荐", 7, ""),
        GUOFENG("guofeng", "国风", "官方国风古韵场景推荐", 12, "");

        final String id;
        final String label;
        final String description;
        final int sceneModeId;
        final String preferenceMode;

        QishuiFeedMode(String id, String label, String description, int sceneModeId, String preferenceMode) {
            this.id = id;
            this.label = label;
            this.description = description;
            this.sceneModeId = sceneModeId;
            this.preferenceMode = preferenceMode;
        }

        static QishuiFeedMode fromId(String id) {
            if (id != null) {
                for (QishuiFeedMode m : values()) {
                    if (m.id.equalsIgnoreCase(id)) return m;
                }
            }
            return DEFAULT;
        }

        String playlistId() {
            return "qishui_mode:" + id;
        }
    }

    static final class Track {
        final String id;
        final Platform platform;
        final String platformId;
        final String name;
        final String artist;
        final String album;
        final String coverUrl;
        final long durationMs;
        final int fee;
        final String extraId;
        final Uri localUri;

        Track(
            String id,
            Platform platform,
            String platformId,
            String name,
            String artist,
            String album,
            String coverUrl,
            long durationMs,
            int fee,
            String extraId,
            Uri localUri
        ) {
            this.id = safe(id);
            this.platform = platform == null ? Platform.NETEASE : platform;
            this.platformId = safe(platformId);
            this.name = safe(name, "未知歌曲");
            this.artist = safe(artist, "未知歌手");
            this.album = safe(album);
            this.coverUrl = upgradeHttps(safe(coverUrl));
            this.durationMs = Math.max(0, durationMs);
            this.fee = fee;
            this.extraId = safe(extraId);
            this.localUri = localUri;
        }

        boolean isLocal() {
            return platform == Platform.LOCAL && localUri != null;
        }

        String subtitle() {
            if (album.isEmpty()) return artist;
            return artist + " · " + album;
        }

        String formattedDuration() {
            return formatTime(durationMs);
        }

        JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("id", id);
                obj.put("platform", platform.id);
                obj.put("platformId", platformId);
                obj.put("name", name);
                obj.put("artist", artist);
                obj.put("album", album);
                obj.put("coverUrl", coverUrl);
                obj.put("durationMs", durationMs);
                obj.put("fee", fee);
                obj.put("extraId", extraId);
                if (localUri != null) obj.put("localUri", localUri.toString());
            } catch (Exception ignored) {
            }
            return obj;
        }

        static Track fromJson(JSONObject obj) {
            if (obj == null) return null;
            String uriStr = obj.optString("localUri", "");
            return new Track(
                obj.optString("id", ""),
                Platform.fromId(obj.optString("platform", "netease")),
                obj.optString("platformId", ""),
                obj.optString("name", "未知歌曲"),
                obj.optString("artist", "未知歌手"),
                obj.optString("album", ""),
                obj.optString("coverUrl", ""),
                obj.optLong("durationMs", 0),
                obj.optInt("fee", 0),
                obj.optString("extraId", ""),
                uriStr.isEmpty() ? null : Uri.parse(uriStr)
            );
        }

        static Track fromNetease(JSONObject raw) {
            String sid = String.valueOf(raw.optLong("id", 0));
            String name = raw.optString("name", "未知歌曲");
            JSONArray ar = raw.optJSONArray("ar");
            if (ar == null) ar = raw.optJSONArray("artists");
            StringBuilder artists = new StringBuilder();
            if (ar != null) {
                for (int i = 0; i < ar.length(); i++) {
                    JSONObject item = ar.optJSONObject(i);
                    if (item == null) continue;
                    String an = item.optString("name", "").trim();
                    if (an.isEmpty()) continue;
                    if (artists.length() > 0) artists.append(" / ");
                    artists.append(an);
                }
            }
            JSONObject al = raw.optJSONObject("al");
            if (al == null) al = raw.optJSONObject("album");
            String albumName = al == null ? "" : al.optString("name", "");
            long albumIdNum = al == null ? 0L : al.optLong("id", 0L);
            String albumId = albumIdNum > 0 ? String.valueOf(albumIdNum) : "";
            String cover = al == null ? "" : al.optString("picUrl", "");
            if (!cover.isEmpty() && !cover.contains("?param=")) {
                cover = cover + "?param=320y320";
            }
            long dt = raw.optLong("dt", raw.optLong("duration", 0));
            int fee = raw.optInt("fee", 0);
            return new Track(
                "netease:" + sid,
                Platform.NETEASE,
                sid,
                name,
                artists.length() == 0 ? "未知歌手" : artists.toString(),
                albumName,
                cover,
                dt,
                fee,
                albumId,
                null
            );
        }

        static Track local(String id, String name, String artist, String album, long durationMs, Uri uri) {
            return new Track(
                "local:" + id,
                Platform.LOCAL,
                id,
                name,
                artist,
                album,
                "",
                durationMs,
                0,
                "",
                uri
            );
        }
    }

    static final class Playlist {
        final String id;
        final Platform platform;
        final String name;
        final String subtitle;
        final String coverUrl;
        final int trackCount;
        final long playCount;
        final String kind;
        final List<Track> preloadedTracks;

        Playlist(
            String id,
            Platform platform,
            String name,
            String subtitle,
            String coverUrl,
            int trackCount,
            long playCount,
            String kind,
            List<Track> preloadedTracks
        ) {
            this.id = safe(id);
            this.platform = platform == null ? Platform.NETEASE : platform;
            this.name = safe(name, "未命名歌单");
            this.subtitle = safe(subtitle);
            this.coverUrl = upgradeHttps(safe(coverUrl));
            this.trackCount = Math.max(0, trackCount);
            this.playCount = Math.max(0, playCount);
            this.kind = safe(kind, "playlist");
            this.preloadedTracks = preloadedTracks == null ? Collections.emptyList() : preloadedTracks;
        }

        String formattedPlayCount() {
            if (playCount >= 100_000_000L) {
                return String.format("%.1f亿", playCount / 100_000_000.0);
            }
            if (playCount >= 10_000L) {
                return String.format("%.1f万", playCount / 10_000.0);
            }
            if (playCount > 0) return String.valueOf(playCount);
            return trackCount > 0 ? trackCount + " 首" : "";
        }

        JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("id", id);
                obj.put("platform", platform.id);
                obj.put("name", name);
                obj.put("subtitle", subtitle);
                obj.put("coverUrl", coverUrl);
                obj.put("trackCount", trackCount);
                obj.put("playCount", playCount);
                obj.put("kind", kind);
            } catch (Exception ignored) {
            }
            return obj;
        }

        static Playlist fromJson(JSONObject obj) {
            if (obj == null) return null;
            String id = obj.optString("id", "");
            if (id.isEmpty()) return null;
            return new Playlist(
                id,
                Platform.fromId(obj.optString("platform", "netease")),
                obj.optString("name", "未命名歌单"),
                obj.optString("subtitle", ""),
                obj.optString("coverUrl", ""),
                obj.optInt("trackCount", 0),
                obj.optLong("playCount", 0),
                obj.optString("kind", "playlist"),
                null
            );
        }

        static Playlist fromNetease(JSONObject raw, String kind) {
            String pid = String.valueOf(raw.optLong("id", 0));
            String name = raw.optString("name", "未命名歌单");
            String pic = raw.optString("picUrl", raw.optString("coverImgUrl", ""));
            if (!pic.isEmpty() && !pic.contains("?param=")) {
                pic = pic + "?param=360y360";
            }
            String sub = raw.optString("copywriter", raw.optString("updateFrequency", ""));
            if (sub.isEmpty()) {
                JSONObject creator = raw.optJSONObject("creator");
                if (creator != null) sub = creator.optString("nickname", "");
            }
            int count = raw.optInt("trackCount", 0);
            long playCount = raw.optLong("playCount", 0);
            return new Playlist(pid, Platform.NETEASE, name, sub, pic, count, playCount, kind, null);
        }
    }

    static final class CommentItem {
        final String author;
        final String content;
        final long likedCount;
        final String timeText;

        CommentItem(String author, String content, long likedCount, String timeText) {
            this.author = safe(author, "音乐同好");
            this.content = safe(content);
            this.likedCount = Math.max(0, likedCount);
            this.timeText = safe(timeText);
        }

        String formattedLikes() {
            if (likedCount >= 10000) return String.format("%.1fw", likedCount / 10000.0);
            return String.valueOf(likedCount);
        }
    }

    static final class ResolvedStream {
        final String url;
        final Platform sourcePlatform;
        final String sourceLabel;
        final String qualityLabel;
        final boolean isFallback;
        final boolean isTrial;
        final Map<String, String> headers;
        final long trialStartMs;

        ResolvedStream(
            String url,
            Platform sourcePlatform,
            String sourceLabel,
            String qualityLabel,
            boolean isFallback,
            boolean isTrial,
            Map<String, String> headers
        ) {
            this(url, sourcePlatform, sourceLabel, qualityLabel, isFallback, isTrial, headers, 0L);
        }

        ResolvedStream(
            String url,
            Platform sourcePlatform,
            String sourceLabel,
            String qualityLabel,
            boolean isFallback,
            boolean isTrial,
            Map<String, String> headers,
            long trialStartMs
        ) {
            this.url = safe(url);
            this.sourcePlatform = sourcePlatform == null ? Platform.NETEASE : sourcePlatform;
            this.sourceLabel = safe(sourceLabel, this.sourcePlatform.label);
            this.qualityLabel = safe(qualityLabel, "标准");
            this.isFallback = isFallback;
            this.isTrial = isTrial;
            this.headers = headers == null ? new LinkedHashMap<>() : new LinkedHashMap<>(headers);
            this.trialStartMs = Math.max(0L, trialStartMs);
        }

        String badgeText() {
            if (isTrial) return "试听片段 · " + sourceLabel;
            if (isFallback) return "换源 · " + sourceLabel + " " + qualityLabel;
            return sourceLabel + " · " + qualityLabel;
        }
    }

    static final class LyricSyllable {
        final String text;
        final long startMs;
        final long endMs;

        LyricSyllable(String text, long startMs, long endMs) {
            this.text = text == null ? "" : text;
            this.startMs = Math.max(0, startMs);
            this.endMs = Math.max(this.startMs, endMs);
        }
    }

    static final class LyricLine {
        final long timeMs;
        final long durationMs;
        final String text;
        String translation;
        String romanization;
        final List<LyricSyllable> syllables;

        LyricLine(long timeMs, long durationMs, String text, String translation, String romanization, List<LyricSyllable> syllables) {
            this.timeMs = Math.max(0, timeMs);
            this.durationMs = Math.max(0, durationMs);
            this.text = safe(text);
            this.translation = safe(translation);
            this.romanization = safe(romanization);
            this.syllables = syllables == null ? new ArrayList<>() : syllables;
        }

        boolean isWordSynced() {
            return !syllables.isEmpty();
        }
    }

    static final class LyricBundle {
        final List<LyricLine> lines;
        final String sourceLabel;

        LyricBundle(List<LyricLine> lines, String sourceLabel) {
            this.lines = lines == null ? Collections.emptyList() : lines;
            this.sourceLabel = safe(sourceLabel);
        }

        boolean isEmpty() {
            return lines.isEmpty();
        }
    }

    static final class ChorusInfo {
        final long startMs;
        final long endMs;
        final String sourceLabel;

        ChorusInfo(long startMs, long endMs, String sourceLabel) {
            this.startMs = Math.max(0L, startMs);
            this.endMs = Math.max(this.startMs, endMs);
            this.sourceLabel = safe(sourceLabel);
        }

        boolean isValid(long durationMs) {
            if (startMs < 8_000L) return false;
            if (durationMs > 0L && startMs >= durationMs - 8_000L) return false;
            return true;
        }
    }

    static final class LoginState {
        final int code;
        final boolean loggedIn;
        final String userId;
        final String nickname;
        final String avatarUrl;
        final String message;

        LoginState(int code, boolean loggedIn, String userId, String nickname, String avatarUrl, String message) {
            this.code = code;
            this.loggedIn = loggedIn;
            this.userId = safe(userId);
            this.nickname = safe(nickname);
            this.avatarUrl = upgradeHttps(safe(avatarUrl));
            this.message = safe(message);
        }
    }

    enum LoginChannel {
        NETEASE("netease", "网易云", "请使用手机网易云音乐 App 扫码"),
        QQ_MUSIC_QQ("qq_qq", "QQ 音乐", "请使用手机 QQ 扫码登录 QQ 音乐"),
        QQ_MUSIC_WX("qq_wx", "QQ(微信)", "请使用微信扫码登录 QQ 音乐"),
        QISHUI("qishui", "汽水音乐", "请使用手机汽水音乐 App 扫码登录"),
        KUGOU("kugou", "酷狗音乐", "请使用手机酷狗音乐 App 扫码登录"),
        KUWO("kuwo", "酷我音乐", "手机扫码打开伴侣页，一键导入酷我账号 Cookie 登录");

        final String id;
        final String label;
        final String hint;

        LoginChannel(String id, String label, String hint) {
            this.id = id;
            this.label = label;
            this.hint = hint;
        }
    }

    static final class SearchSuggestion {
        final String title;
        final String subtitle;
        final String queryText;
        final String tag;

        SearchSuggestion(String title, String subtitle, String queryText, String tag) {
            this.title = safe(title);
            this.subtitle = safe(subtitle);
            this.queryText = safe(queryText);
            this.tag = safe(tag);
        }
    }

    static final class QrLogin {
        final LoginChannel channel;
        final String key;
        final String url;
        final String sessionToken;
        final Bitmap bitmap;

        QrLogin(LoginChannel channel, String key, String url, String sessionToken, Bitmap bitmap) {
            this.channel = channel == null ? LoginChannel.NETEASE : channel;
            this.key = safe(key);
            this.url = safe(url);
            this.sessionToken = safe(sessionToken);
            this.bitmap = bitmap;
        }
    }

    static final class HomeData {
        final List<Playlist> recommendedPlaylists;
        final List<Playlist> qqRecommendedPlaylists;
        final List<Playlist> qishuiRecommendedPlaylists;
        final List<Playlist> toplists;
        final List<Track> newSongs;

        HomeData(
            List<Playlist> recommendedPlaylists,
            List<Playlist> qqRecommendedPlaylists,
            List<Playlist> qishuiRecommendedPlaylists,
            List<Playlist> toplists,
            List<Track> newSongs
        ) {
            this.recommendedPlaylists = recommendedPlaylists == null ? new ArrayList<>() : recommendedPlaylists;
            this.qqRecommendedPlaylists = qqRecommendedPlaylists == null ? new ArrayList<>() : qqRecommendedPlaylists;
            this.qishuiRecommendedPlaylists = qishuiRecommendedPlaylists == null ? new ArrayList<>() : qishuiRecommendedPlaylists;
            this.toplists = toplists == null ? new ArrayList<>() : toplists;
            this.newSongs = newSongs == null ? new ArrayList<>() : newSongs;
        }

        JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("rec", playlistsToJson(recommendedPlaylists));
                obj.put("qqRec", playlistsToJson(qqRecommendedPlaylists));
                obj.put("qsRec", playlistsToJson(qishuiRecommendedPlaylists));
                obj.put("top", playlistsToJson(toplists));
                JSONArray ns = new JSONArray();
                for (Track t : newSongs) ns.put(t.toJson());
                obj.put("news", ns);
            } catch (Exception ignored) {
            }
            return obj;
        }

        static HomeData fromJson(JSONObject obj) {
            if (obj == null) return null;
            List<Playlist> rec = playlistsFromJson(obj.optJSONArray("rec"));
            List<Playlist> qqRec = playlistsFromJson(obj.optJSONArray("qqRec"));
            List<Playlist> qsRec = playlistsFromJson(obj.optJSONArray("qsRec"));
            List<Playlist> top = playlistsFromJson(obj.optJSONArray("top"));
            List<Track> news = new ArrayList<>();
            JSONArray ns = obj.optJSONArray("news");
            if (ns != null) {
                for (int i = 0; i < ns.length(); i++) {
                    Track t = Track.fromJson(ns.optJSONObject(i));
                    if (t != null) news.add(t);
                }
            }
            if (rec.isEmpty() && qqRec.isEmpty() && qsRec.isEmpty()) return null;
            return new HomeData(rec, qqRec, qsRec, top, news);
        }

        static JSONArray playlistsToJson(List<Playlist> list) {
            JSONArray arr = new JSONArray();
            if (list != null) {
                for (Playlist pl : list) arr.put(pl.toJson());
            }
            return arr;
        }

        static List<Playlist> playlistsFromJson(JSONArray arr) {
            List<Playlist> out = new ArrayList<>();
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    Playlist pl = Playlist.fromJson(arr.optJSONObject(i));
                    if (pl != null) out.add(pl);
                }
            }
            return out;
        }
    }

    static final class SongVisuals {
        final String hdCoverUrl;
        final String artistPhotoUrl;
        final String artistName;
        final String albumName;
        final String releaseDate;
        final String company;

        SongVisuals(
            String hdCoverUrl,
            String artistPhotoUrl,
            String artistName,
            String albumName,
            String releaseDate,
            String company
        ) {
            this.hdCoverUrl = upgradeHttps(safe(hdCoverUrl));
            this.artistPhotoUrl = upgradeHttps(safe(artistPhotoUrl));
            this.artistName = safe(artistName);
            this.albumName = safe(albumName);
            this.releaseDate = safe(releaseDate);
            this.company = safe(company);
        }
    }

    static final class PlaybackSnapshot {
        final List<Track> queue;
        final int queueIndex;
        final long positionMs;
        final PlayMode playMode;
        final boolean wasFullscreen;

        PlaybackSnapshot(List<Track> queue, int queueIndex, long positionMs, PlayMode playMode, boolean wasFullscreen) {
            this.queue = queue == null ? new ArrayList<>() : new ArrayList<>(queue);
            this.queueIndex = queueIndex;
            this.positionMs = Math.max(0L, positionMs);
            this.playMode = playMode == null ? PlayMode.SEQUENCE : playMode;
            this.wasFullscreen = wasFullscreen;
        }
    }

    static final class DayStat {
        final String dateKey;
        final String dayNum;
        final String weekday;
        final long seconds;
        final int playCount;
        final List<String> songs;

        DayStat(String dateKey, String dayNum, String weekday, long seconds, int playCount, List<String> songs) {
            this.dateKey = safe(dateKey);
            this.dayNum = safe(dayNum);
            this.weekday = safe(weekday);
            this.seconds = Math.max(0L, seconds);
            this.playCount = Math.max(0, playCount);
            this.songs = songs == null ? Collections.emptyList() : songs;
        }
    }

    static final class TopTrackStat {
        final String name;
        final String artist;
        final Platform platform;
        final int plays;
        final long seconds;

        TopTrackStat(String name, String artist, Platform platform, int plays, long seconds) {
            this.name = safe(name, "未知歌曲");
            this.artist = safe(artist, "未知歌手");
            this.platform = platform == null ? Platform.NETEASE : platform;
            this.plays = Math.max(0, plays);
            this.seconds = Math.max(0L, seconds);
        }
    }

    static final class ListeningStats {
        final long totalSeconds;
        final long todaySeconds;
        final long weekSeconds;
        final int totalPlays;
        final int neteaseScrobbled;
        final List<DayStat> recentDays;
        final Map<String, Long> platformSeconds;
        final List<TopTrackStat> topTracks;

        ListeningStats(
            long totalSeconds,
            long todaySeconds,
            long weekSeconds,
            int totalPlays,
            int neteaseScrobbled,
            List<DayStat> recentDays,
            Map<String, Long> platformSeconds,
            List<TopTrackStat> topTracks
        ) {
            this.totalSeconds = Math.max(0L, totalSeconds);
            this.todaySeconds = Math.max(0L, todaySeconds);
            this.weekSeconds = Math.max(0L, weekSeconds);
            this.totalPlays = Math.max(0, totalPlays);
            this.neteaseScrobbled = Math.max(0, neteaseScrobbled);
            this.recentDays = recentDays == null ? Collections.emptyList() : recentDays;
            this.platformSeconds = platformSeconds == null ? new LinkedHashMap<>() : platformSeconds;
            this.topTracks = topTracks == null ? Collections.emptyList() : topTracks;
        }
    }

    static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    static String safe(String value, String fallback) {
        String s = safe(value);
        return s.isEmpty() ? fallback : s;
    }

    static String upgradeHttps(String url) {
        if (url.startsWith("http://")) {
            return "https://" + url.substring(7);
        }
        return url;
    }

    static String formatTime(long ms) {
        long totalSec = Math.max(0, ms / 1000L);
        long min = totalSec / 60L;
        long sec = totalSec % 60L;
        return String.format("%d:%02d", min, sec);
    }
}
