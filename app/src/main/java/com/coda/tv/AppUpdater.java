package com.coda.tv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * In-app OTA updater for Coda TV (Android 9 / 大眼橙 C3).
 * Checks GitHub Releases / updates/latest.json through mainland-China-friendly mirrors
 * with automatic fallback, SHA-256 verification, and Android 9 FileProvider installation.
 */
final class AppUpdater {

    static final String REPO = "jmspjca107-cell/Coda-TV-C3";

    private static final String[] MANIFEST_URLS = new String[]{
        "https://gh-proxy.com/https://raw.githubusercontent.com/" + REPO + "/main/updates/latest.json",
        "https://ghfast.top/https://raw.githubusercontent.com/" + REPO + "/main/updates/latest.json",
        "https://cdn.jsdelivr.net/gh/" + REPO + "@main/updates/latest.json",
        "https://raw.githubusercontent.com/" + REPO + "/main/updates/latest.json"
    };

    private static final String[] RELEASES_LIST_URLS = new String[]{
        "https://api.github.com/repos/" + REPO + "/releases?per_page=15",
        "https://gh-proxy.com/https://api.github.com/repos/" + REPO + "/releases?per_page=15"
    };

    private static final String[][] DOWNLOAD_MIRRORS = new String[][]{
        {"国内加速节点 1", "https://gh-proxy.com/"},
        {"国内加速节点 2", "https://ghfast.top/"},
        {"国内加速节点 3", "https://ghproxy.net/"},
        {"GitHub 官方直连", ""}
    };

    static final class UpdateInfo {
        final int versionCode;
        final String versionName;
        final String tag;
        final String apkUrl;
        final String sha256;
        final long sizeBytes;
        final String releaseNotes;
        final String sourceLabel;

        UpdateInfo(int versionCode, String versionName, String tag, String apkUrl,
                   String sha256, long sizeBytes, String releaseNotes, String sourceLabel) {
            this.versionCode = versionCode;
            this.versionName = versionName == null ? "" : versionName;
            this.tag = tag == null ? "" : tag;
            this.apkUrl = apkUrl == null ? "" : apkUrl;
            this.sha256 = sha256 == null ? "" : sha256.trim().toLowerCase(Locale.US);
            this.sizeBytes = sizeBytes;
            this.releaseNotes = releaseNotes == null ? "" : releaseNotes;
            this.sourceLabel = sourceLabel == null ? "" : sourceLabel;
        }
    }

    interface ProgressListener {
        void onProgress(long downloadedBytes, long totalBytes, long speedBytesPerSec, String nodeLabel);
    }

    private final OkHttpClient metaHttp;
    private final OkHttpClient dlHttp;

    AppUpdater() {
        this.metaHttp = new OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(9, TimeUnit.SECONDS)
            .followRedirects(true)
            .build();
        this.dlHttp = new OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .followRedirects(true)
            .build();
    }

    static int getCurrentVersionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) {
                return (int) pi.getLongVersionCode();
            }
            @SuppressWarnings("deprecation")
            int code = pi.versionCode;
            return code;
        } catch (Exception e) {
            return 10800;
        }
    }

    static String getCurrentVersionName(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            if (pi.versionName != null && !pi.versionName.isEmpty()) {
                return pi.versionName.replace("-c3tv", "");
            }
        } catch (Exception ignored) {
        }
        return "1.8.0";
    }

    /**
     * Queries ALL manifest mirrors AND GitHub Releases list concurrently, and ALWAYS selects the
     * strictly highest versionCode across every non-draft release and mirror so stale CDN caches
     * or multiple back-to-back releases never cause an older version to be picked!
     */
    UpdateInfo checkLatestUpdate() {
        final String ts = String.valueOf(System.currentTimeMillis());
        final List<UpdateInfo> candidates = new ArrayList<>();
        final int taskCount = MANIFEST_URLS.length + RELEASES_LIST_URLS.length;
        final CountDownLatch latch = new CountDownLatch(taskCount);
        final ExecutorService pool = Executors.newFixedThreadPool(taskCount);

        for (int idx = 0; idx < MANIFEST_URLS.length; idx++) {
            final int i = idx;
            pool.execute(() -> {
                try {
                    UpdateInfo info = fetchManifestCandidate(MANIFEST_URLS[i] + "?t=" + ts,
                        i < 3 ? ("国内镜像 " + (i + 1)) : "GitHub 直连");
                    if (info != null) {
                        synchronized (candidates) {
                            candidates.add(info);
                        }
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        for (int idx = 0; idx < RELEASES_LIST_URLS.length; idx++) {
            final int i = idx;
            pool.execute(() -> {
                try {
                    UpdateInfo info = fetchHighestFromReleasesList(RELEASES_LIST_URLS[i],
                        i == 0 ? "GitHub Releases" : "Releases 国内镜像");
                    if (info != null) {
                        synchronized (candidates) {
                            candidates.add(info);
                        }
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        try {
            latch.await(7, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } finally {
            pool.shutdownNow();
        }

        UpdateInfo best = null;
        synchronized (candidates) {
            for (UpdateInfo c : candidates) {
                if (c == null || c.versionCode <= 0 || c.apkUrl.isEmpty()) continue;
                if (best == null || c.versionCode > best.versionCode) {
                    best = c;
                } else if (c.versionCode == best.versionCode) {
                    // Merge verified SHA-256 & richer release notes when same max version is found on multiple sources
                    String mergedSha = !best.sha256.isEmpty() ? best.sha256 : c.sha256;
                    long mergedSize = best.sizeBytes > 0 ? best.sizeBytes : c.sizeBytes;
                    String mergedNotes = best.releaseNotes.length() >= c.releaseNotes.length() ? best.releaseNotes : c.releaseNotes;
                    String mergedSource = !c.sha256.isEmpty() ? c.sourceLabel : best.sourceLabel;
                    best = new UpdateInfo(
                        best.versionCode, best.versionName, best.tag,
                        best.apkUrl, mergedSha, mergedSize, mergedNotes, mergedSource
                    );
                }
            }
        }
        return best;
    }

    private UpdateInfo fetchManifestCandidate(String url, String sourceLabel) {
        try {
            Request req = new Request.Builder()
                .url(url)
                .header("User-Agent", "LsleonTV-Updater/2.0")
                .header("Cache-Control", "no-cache, no-store")
                .header("Pragma", "no-cache")
                .build();
            try (Response resp = metaHttp.newCall(req).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) return null;
                String body = resp.body().string();
                if (body == null || !body.trim().startsWith("{")) return null;
                JSONObject obj = new JSONObject(body);
                int vc = obj.optInt("versionCode", 0);
                String vn = obj.optString("versionName", "");
                String apkUrl = obj.optString("apkUrl", "");
                if (vc <= 0 && !vn.isEmpty()) vc = parseTagToVersionCode(vn);
                if (vc > 0 && !apkUrl.isEmpty()) {
                    return new UpdateInfo(
                        vc,
                        vn.isEmpty() ? formatCodeToName(vc) : vn,
                        obj.optString("tag", "v" + (vn.isEmpty() ? formatCodeToName(vc) : vn)),
                        apkUrl,
                        obj.optString("sha256", ""),
                        obj.optLong("sizeBytes", 0L),
                        obj.optString("notes", "性能优化与体验提升"),
                        sourceLabel
                    );
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private UpdateInfo fetchHighestFromReleasesList(String url, String sourceLabel) {
        try {
            Request req = new Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "LsleonTV-Updater/2.0")
                .header("Cache-Control", "no-cache")
                .build();
            try (Response resp = metaHttp.newCall(req).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) return null;
                String body = resp.body().string();
                if (body == null || !body.trim().startsWith("[")) return null;
                JSONArray arr = new JSONArray(body);
                UpdateInfo highest = null;
                for (int r = 0; r < arr.length(); r++) {
                    JSONObject obj = arr.optJSONObject(r);
                    if (obj == null || obj.optBoolean("draft", false)) continue;
                    String tag = obj.optString("tag_name", "");
                    int vc = parseTagToVersionCode(tag);
                    if (vc <= 0) continue;
                    if (highest != null && vc <= highest.versionCode) continue;

                    String apkUrl = "";
                    long sizeBytes = 0L;
                    JSONArray assets = obj.optJSONArray("assets");
                    if (assets != null) {
                        for (int i = 0; i < assets.length(); i++) {
                            JSONObject a = assets.optJSONObject(i);
                            if (a == null) continue;
                            String name = a.optString("name", "");
                            if (name.toLowerCase(Locale.US).endsWith(".apk")) {
                                apkUrl = a.optString("browser_download_url", "");
                                sizeBytes = a.optLong("size", 0L);
                                break;
                            }
                        }
                    }
                    if (!apkUrl.isEmpty()) {
                        String cleanVer = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
                        highest = new UpdateInfo(
                            vc,
                            cleanVer,
                            tag,
                            apkUrl,
                            "",
                            sizeBytes,
                            obj.optString("body", "包含新功能与稳定性修复"),
                            sourceLabel
                        );
                    }
                }
                return highest;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    File downloadUpdate(Context ctx, UpdateInfo info, ProgressListener listener, AtomicBoolean cancelFlag) throws Exception {
        if (info == null || info.apkUrl.isEmpty()) {
            throw new IllegalArgumentException("无效的更新包地址");
        }
        File dir = new File(ctx.getCacheDir(), "updates");
        if (!dir.exists()) dir.mkdirs();

        // Clean stale APKs from older updates
        File[] existing = dir.listFiles();
        if (existing != null) {
            for (File f : existing) {
                if (f.isFile() && f.getName().endsWith(".apk")) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        }

        String safeVer = info.versionName.replaceAll("[^0-9A-Za-z._-]", "_");
        File outFile = new File(dir, "Coda-TV-C3-" + safeVer + ".apk");
        File tmpFile = new File(dir, "Coda-TV-C3-" + safeVer + ".apk.part");

        Exception lastErr = null;
        for (String[] mirror : DOWNLOAD_MIRRORS) {
            if (cancelFlag != null && cancelFlag.get()) {
                throw new InterruptedException("已取消下载");
            }
            String nodeLabel = mirror[0];
            String prefix = mirror[1];
            String fullUrl = prefix.isEmpty() ? info.apkUrl : (prefix + info.apkUrl);
            try {
                if (tmpFile.exists()) //noinspection ResultOfMethodCallIgnored
                    tmpFile.delete();
                if (listener != null) listener.onProgress(0L, info.sizeBytes, 0L, "连接 " + nodeLabel + "...");

                Request req = new Request.Builder()
                    .url(fullUrl)
                    .header("User-Agent", "CodaTV-Updater/1.8")
                    .build();
                try (Response resp = dlHttp.newCall(req).execute()) {
                    if (!resp.isSuccessful() || resp.body() == null) {
                        lastErr = new RuntimeException(nodeLabel + " HTTP " + resp.code());
                        continue;
                    }
                    String ct = resp.header("Content-Type", "");
                    if (ct != null && ct.toLowerCase(Locale.US).contains("text/html")) {
                        lastErr = new RuntimeException(nodeLabel + " 返回非 APK 页面");
                        continue;
                    }
                    ResponseBody body = resp.body();
                    long total = body.contentLength();
                    if (total <= 0L) total = info.sizeBytes;

                    MessageDigest md = MessageDigest.getInstance("SHA-256");
                    byte[] buf = new byte[16 * 1024];
                    long downloaded = 0L;
                    long lastTickMs = System.currentTimeMillis();
                    long lastTickBytes = 0L;
                    boolean magicChecked = false;

                    try (InputStream in = body.byteStream(); FileOutputStream fos = new FileOutputStream(tmpFile)) {
                        int n;
                        while ((n = in.read(buf)) != -1) {
                            if (cancelFlag != null && cancelFlag.get()) {
                                throw new InterruptedException("已取消下载");
                            }
                            if (!magicChecked) {
                                if (n < 2 || buf[0] != 'P' || buf[1] != 'K') {
                                    throw new RuntimeException(nodeLabel + " 文件头校验失败");
                                }
                                magicChecked = true;
                            }
                            fos.write(buf, 0, n);
                            md.update(buf, 0, n);
                            downloaded += n;

                            long now = System.currentTimeMillis();
                            if (listener != null && now - lastTickMs >= 140L) {
                                long dtMs = Math.max(1L, now - lastTickMs);
                                long speed = ((downloaded - lastTickBytes) * 1000L) / dtMs;
                                listener.onProgress(downloaded, total, speed, nodeLabel);
                                lastTickMs = now;
                                lastTickBytes = downloaded;
                            }
                        }
                        fos.flush();
                    }

                    if (!magicChecked || downloaded < 200_000L) {
                        lastErr = new RuntimeException(nodeLabel + " 下载文件不完整");
                        continue;
                    }

                    if (!info.sha256.isEmpty()) {
                        String actualSha = toHex(md.digest());
                        if (!info.sha256.equalsIgnoreCase(actualSha)) {
                            lastErr = new RuntimeException(nodeLabel + " SHA-256 校验不匹配");
                            continue;
                        }
                    }

                    if (outFile.exists()) //noinspection ResultOfMethodCallIgnored
                        outFile.delete();
                    if (!tmpFile.renameTo(outFile)) {
                        throw new RuntimeException("保存更新包失败");
                    }
                    if (listener != null) listener.onProgress(downloaded, Math.max(total, downloaded), 0L, nodeLabel + " · 校验通过");
                    return outFile;
                }
            } catch (InterruptedException ie) {
                if (tmpFile.exists()) //noinspection ResultOfMethodCallIgnored
                    tmpFile.delete();
                throw ie;
            } catch (Exception e) {
                lastErr = e;
                if (tmpFile.exists()) //noinspection ResultOfMethodCallIgnored
                    tmpFile.delete();
            }
        }
        throw (lastErr != null ? lastErr : new RuntimeException("所有下载节点均不可用，请检查网络"));
    }

    /**
     * Launches the system APK installer on Android 9 TV.
     * Returns true if installer opened, or false if the user must first grant
     * "Allow installing unknown apps" (in which case system settings is opened).
     */
    static boolean installApk(Activity activity, File apkFile) {
        if (activity == null || apkFile == null || !apkFile.exists()) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!activity.getPackageManager().canRequestPackageInstalls()) {
                Intent permIntent = new Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName())
                );
                permIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivity(permIntent);
                return false;
            }
        }
        Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".fileprovider", apkFile);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        activity.startActivity(intent);
        return true;
    }

    static String formatBytes(long bytes) {
        if (bytes <= 0L) return "0 MB";
        if (bytes < 1024L * 1024L) return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    private static int parseTagToVersionCode(String tag) {
        if (tag == null) return 0;
        String s = tag.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        String[] parts = s.split("[^0-9]+");
        if (parts.length == 0) return 0;
        try {
            int major = parts.length > 0 && !parts[0].isEmpty() ? Integer.parseInt(parts[0]) : 0;
            int minor = parts.length > 1 && !parts[1].isEmpty() ? Integer.parseInt(parts[1]) : 0;
            int patch = parts.length > 2 && !parts[2].isEmpty() ? Integer.parseInt(parts[2]) : 0;
            return major * 10000 + minor * 100 + patch;
        } catch (Exception e) {
            return 0;
        }
    }

    private static String formatCodeToName(int vc) {
        int major = vc / 10000;
        int minor = (vc % 10000) / 100;
        int patch = vc % 100;
        return major + "." + minor + "." + patch;
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
