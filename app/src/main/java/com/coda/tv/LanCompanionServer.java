package com.coda.tv;

import android.content.Context;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight zero-dependency LAN Companion HTTP Server for Coda TV.
 * Users scan a QR code on their DaYanCheng C3 projector to:
 *  - Send search queries from their phone (no TV remote typing!)
 *  - Control playback (play/pause/prev/next)
 *  - Configure custom audio source API URLs
 *  - Upload local MP3/FLAC/M4A files directly over Wi-Fi
 */
final class LanCompanionServer {
    interface Listener {
        void onRemoteSearch(String query);
        void onRemoteCommand(String action);
        void onRemoteCustomSource(String url);
        void onRemoteNeteaseCookie(String rawCookie);
        void onRemoteQishuiCookie(String rawCookie);
        void onRemoteKuwoCookie(String rawCookie);
        void onRemoteKugouToken(String rawToken);
        void onRemoteUploadedTrack(Models.Track track);
        String getNowPlayingSummary();
        String getCustomSourceUrl();
    }

    private static final int PORT = 8910;
    private final Context appContext;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private volatile boolean running;
    private ServerSocket serverSocket;

    LanCompanionServer(Context context, Listener listener) {
        this.appContext = context.getApplicationContext();
        this.listener = listener;
    }

    void start() {
        if (running) return;
        running = true;
        pool.execute(() -> {
            try {
                serverSocket = new ServerSocket(PORT);
                while (running && !serverSocket.isClosed()) {
                    Socket client = serverSocket.accept();
                    pool.execute(() -> handleClient(client));
                }
            } catch (Exception ignored) {
            }
        });
    }

    void stop() {
        running = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (Exception ignored) {
        }
        pool.shutdownNow();
    }

    String getServerUrl() {
        return "http://" + detectLocalIp() + ":" + PORT;
    }

    private String detectLocalIp() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface iface = ifaces.nextElement();
                if (!iface.isUp() || iface.isLoopback()) continue;
                Enumeration<InetAddress> addrs = iface.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        String ip = addr.getHostAddress();
                        if (ip != null && !ip.startsWith("127.")) return ip;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "127.0.0.1";
    }

    private void handleClient(Socket socket) {
        try (Socket s = socket) {
            s.setSoTimeout(15_000);
            BufferedInputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();

            String requestLine = readLine(in);
            if (requestLine == null || requestLine.isEmpty()) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0];
            String fullPath = parts[1];
            String path = fullPath;
            String queryStr = "";
            int qIdx = fullPath.indexOf('?');
            if (qIdx >= 0) {
                path = fullPath.substring(0, qIdx);
                queryStr = fullPath.substring(qIdx + 1);
            }

            Map<String, String> headers = new HashMap<>();
            String hLine;
            while ((hLine = readLine(in)) != null && !hLine.isEmpty()) {
                int colon = hLine.indexOf(':');
                if (colon > 0) {
                    headers.put(hLine.substring(0, colon).trim().toLowerCase(Locale.US), hLine.substring(colon + 1).trim());
                }
            }

            int contentLength = 0;
            try {
                if (headers.containsKey("content-length")) {
                    contentLength = Integer.parseInt(headers.get("content-length"));
                }
            } catch (Exception ignored) {
            }

            if ("GET".equalsIgnoreCase(method) && "/".equals(path)) {
                writeResponse(out, 200, "text/html; charset=utf-8", buildHtmlPage());
            } else if ("GET".equalsIgnoreCase(method) && "/api/status".equals(path)) {
                JSONObject obj = new JSONObject();
                obj.put("nowPlaying", listener.getNowPlayingSummary());
                obj.put("customSource", listener.getCustomSourceUrl());
                writeResponse(out, 200, "application/json; charset=utf-8", obj.toString());
            } else if ("POST".equalsIgnoreCase(method) && "/api/search".equals(path)) {
                String body = new String(readFixed(in, Math.min(contentLength, 4096)), StandardCharsets.UTF_8);
                JSONObject json = new JSONObject(body);
                String q = json.optString("query", "").trim();
                if (!q.isEmpty()) main.post(() -> listener.onRemoteSearch(q));
                writeResponse(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("POST".equalsIgnoreCase(method) && "/api/control".equals(path)) {
                String body = new String(readFixed(in, Math.min(contentLength, 2048)), StandardCharsets.UTF_8);
                JSONObject json = new JSONObject(body);
                String action = json.optString("action", "");
                if (!action.isEmpty()) main.post(() -> listener.onRemoteCommand(action));
                writeResponse(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("POST".equalsIgnoreCase(method) && "/api/source".equals(path)) {
                String body = new String(readFixed(in, Math.min(contentLength, 8192)), StandardCharsets.UTF_8);
                JSONObject json = new JSONObject(body);
                String url = json.optString("url", "").trim();
                main.post(() -> listener.onRemoteCustomSource(url));
                writeResponse(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("POST".equalsIgnoreCase(method) && "/api/cookie".equals(path)) {
                String body = new String(readFixed(in, Math.min(contentLength, 16384)), StandardCharsets.UTF_8);
                JSONObject json = new JSONObject(body);
                String ck = json.optString("cookie", "").trim();
                main.post(() -> listener.onRemoteNeteaseCookie(ck));
                writeResponse(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("POST".equalsIgnoreCase(method) && "/api/qishui-cookie".equals(path)) {
                String body = new String(readFixed(in, Math.min(contentLength, 16384)), StandardCharsets.UTF_8);
                JSONObject json = new JSONObject(body);
                String ck = json.optString("cookie", "").trim();
                main.post(() -> listener.onRemoteQishuiCookie(ck));
                writeResponse(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("POST".equalsIgnoreCase(method) && "/api/kuwo-cookie".equals(path)) {
                String body = new String(readFixed(in, Math.min(contentLength, 16384)), StandardCharsets.UTF_8);
                JSONObject json = new JSONObject(body);
                String ck = json.optString("cookie", "").trim();
                main.post(() -> listener.onRemoteKuwoCookie(ck));
                writeResponse(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("POST".equalsIgnoreCase(method) && "/api/kugou-token".equals(path)) {
                String body = new String(readFixed(in, Math.min(contentLength, 8192)), StandardCharsets.UTF_8);
                JSONObject json = new JSONObject(body);
                String tk = json.optString("token", "").trim();
                main.post(() -> listener.onRemoteKugouToken(tk));
                writeResponse(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("POST".equalsIgnoreCase(method) && "/api/upload".equals(path)) {
                if (contentLength <= 0 || contentLength > 80 * 1024 * 1024) {
                    writeResponse(out, 400, "application/json; charset=utf-8", "{\"error\":\"invalid file size\"}");
                    return;
                }
                Map<String, String> qp = parseQuery(queryStr);
                String rawName = qp.get("name");
                if (rawName == null || rawName.trim().isEmpty()) rawName = "track_" + System.currentTimeMillis() + ".mp3";
                String safeName = rawName.replaceAll("[\\\\/:*?\"<>|]", "_");
                File musicDir = new File(appContext.getFilesDir(), "uploaded_music");
                if (!musicDir.exists()) musicDir.mkdirs();
                File target = new File(musicDir, System.currentTimeMillis() + "_" + safeName);
                try (FileOutputStream fos = new FileOutputStream(target)) {
                    byte[] buf = new byte[16384];
                    int remain = contentLength;
                    while (remain > 0) {
                        int n = in.read(buf, 0, Math.min(buf.length, remain));
                        if (n <= 0) break;
                        fos.write(buf, 0, n);
                        remain -= n;
                    }
                }
                Models.Track track = buildLocalTrack(target, safeName);
                main.post(() -> listener.onRemoteUploadedTrack(track));
                writeResponse(out, 200, "application/json; charset=utf-8", "{\"ok\":true,\"name\":\"" + escapeJson(track.name) + "\"}");
            } else {
                writeResponse(out, 404, "text/plain; charset=utf-8", "Not Found");
            }
        } catch (Exception ignored) {
        }
    }

    private Models.Track buildLocalTrack(File file, String fallbackName) {
        String title = fallbackName.replaceFirst("\\.[^.]+$", "");
        String artist = "局域网传歌";
        String album = "本地音乐库";
        long durationMs = 0;
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(file.getAbsolutePath());
            String t = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            String a = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            String al = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            String dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (t != null && !t.trim().isEmpty()) title = t.trim();
            if (a != null && !a.trim().isEmpty()) artist = a.trim();
            if (al != null && !al.trim().isEmpty()) album = al.trim();
            if (dur != null) durationMs = Long.parseLong(dur.trim());
        } catch (Exception ignored) {
        } finally {
            try {
                mmr.release();
            } catch (Exception ignored) {
            }
        }
        return Models.Track.local(
            file.getName(),
            title,
            artist,
            album,
            durationMs,
            Uri.fromFile(file)
        );
    }

    private String buildHtmlPage() {
        String now = escapeHtml(listener.getNowPlayingSummary());
        String custom = escapeHtml(listener.getCustomSourceUrl());
        return "<!DOCTYPE html><html lang='zh-CN'><head><meta charset='utf-8'>"
            + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
            + "<title>听屿 lsleon 手机伴侣</title>"
            + "<style>"
            + "body{margin:0;padding:20px;font-family:-apple-system,BlinkMacSystemFont,sans-serif;background:#0b101b;color:#f2f6ff;}"
            + ".card{background:#141d2e;border:1px solid rgba(255,255,255,.1);border-radius:18px;padding:18px;margin-bottom:16px;}"
            + "h1{margin:0 0 6px;font-size:22px;} .sub{color:#8fa6cc;font-size:13px;margin-bottom:14px;}"
            + "input[type=text]{width:100%;box-sizing:border-box;padding:13px 14px;border-radius:12px;border:1px solid #2b3c5e;background:#0d1422;color:#fff;font-size:15px;margin-bottom:10px;}"
            + "button{padding:11px 16px;border:none;border-radius:12px;background:#267dff;color:#fff;font-size:15px;font-weight:600;cursor:pointer;}"
            + "button.sec{background:#22304d;} .row{display:flex;gap:10px;flex-wrap:wrap;}"
            + "#msg{margin-top:8px;color:#5ee29a;font-size:13px;min-height:18px;}"
            + "</style></head><body>"
            + "<h1>听屿 lsleon · 手机伴侣</h1><div class='sub'>大眼橙 C3 局域网遥控 · 正在播放：<span id='np'>" + now + "</span></div>"
            + "<div class='card'><b>全网聚合点歌 / 搜索</b><div style='height:10px'></div>"
            + "<input id='q' type='text' placeholder='输入歌名或歌手，发送到投影仪搜索'>"
            + "<button onclick='sendSearch()'>发送到 听屿 搜索</button></div>"
            + "<div class='card'><b>快捷播控</b><div style='height:10px'></div><div class='row'>"
            + "<button class='sec' onclick=\"cmd('prev')\">上一首</button>"
            + "<button onclick=\"cmd('toggle')\">播放 / 暂停</button>"
            + "<button class='sec' onclick=\"cmd('next')\">下一首</button>"
            + "<button class='sec' onclick=\"cmd('fullscreen')\">全屏歌词</button></div></div>"
            + "<div class='card'><b>网易云 Cookie / MUSIC_U 快速登录</b><div class='sub'>若扫码遇到风控，可直接粘贴 MUSIC_U 或完整 Cookie 一键同步</div>"
            + "<input id='ck' type='text' placeholder='粘贴 MUSIC_U=...'>"
            + "<button onclick='saveCookie()'>发送到投影仪登录网易云</button></div>"
            + "<div class='card'><b>汽水音乐 Cookie / sessionid 快速登录</b><div class='sub'>若汽水扫码触发 2046 验证，可粘贴汽水网页端 Cookie 或 sessionid_ss 一键同步</div>"
            + "<input id='qsck' type='text' placeholder='粘贴汽水 Cookie 或 sessionid_ss=...'>"
            + "<button onclick='saveQishuiCookie()'>发送到投影仪登录汽水音乐</button></div>"
            + "<div class='card'><b>酷我音乐 Cookie / websid 登录</b><div class='sub'>粘贴酷我网页端 Cookie（含 userid / websid）一键同步至投影仪</div>"
            + "<input id='kwck' type='text' placeholder='粘贴酷我 Cookie 或 userid=...; websid=...'>"
            + "<button onclick='saveKuwoCookie()'>发送到投影仪登录酷我音乐</button></div>"
            + "<div class='card'><b>酷狗音乐 Token 快捷登录</b><div class='sub'>除电视扫码外，也可粘贴酷狗 userid:token 快速导入</div>"
            + "<input id='kgtk' type='text' placeholder='粘贴酷狗 userid:token'>"
            + "<button onclick='saveKugouToken()'>发送到投影仪登录酷狗音乐</button></div>"
            + "<div class='card'><b>自定义播放源 API 地址</b><div class='sub'>支持 {name} {artist} {id} {source} 占位符，留空恢复默认</div>"
            + "<input id='src' type='text' value='" + custom + "' placeholder='https://your-source/api?name={name}&artist={artist}'>"
            + "<button onclick='saveSrc()'>保存自定义音源</button></div>"
            + "<div class='card'><b>局域网传歌（FLAC / MP3 / M4A）</b><div style='height:10px'></div>"
            + "<input id='file' type='file' accept='audio/*' style='margin-bottom:10px;color:#b8c7e0'><br>"
            + "<button onclick='uploadFile()'>上传到投影仪本地库</button></div>"
            + "<div id='msg'></div>"
            + "<script>"
            + "function tip(t){document.getElementById('msg').innerText=t;}"
            + "async function sendSearch(){const q=document.getElementById('q').value.trim();if(!q)return;"
            + "await fetch('/api/search',{method:'POST',body:JSON.stringify({query:q})});tip('已发送搜索：'+q);}"
            + "async function cmd(a){await fetch('/api/control',{method:'POST',body:JSON.stringify({action:a})});tip('已执行播控：'+a);}"
            + "async function saveSrc(){const u=document.getElementById('src').value.trim();"
            + "await fetch('/api/source',{method:'POST',body:JSON.stringify({url:u})});tip('自定义音源已更新');}"
            + "async function saveCookie(){const c=document.getElementById('ck').value.trim();if(!c)return;"
            + "await fetch('/api/cookie',{method:'POST',body:JSON.stringify({cookie:c})});tip('已发送网易云凭证到投影仪，请看电视屏幕');}"
            + "async function saveQishuiCookie(){const c=document.getElementById('qsck').value.trim();if(!c)return;"
            + "await fetch('/api/qishui-cookie',{method:'POST',body:JSON.stringify({cookie:c})});tip('已发送汽水凭证到投影仪，请看电视屏幕');}"
            + "async function saveKuwoCookie(){const c=document.getElementById('kwck').value.trim();if(!c)return;"
            + "await fetch('/api/kuwo-cookie',{method:'POST',body:JSON.stringify({cookie:c})});tip('已发送酷我凭证到投影仪，请看电视屏幕');}"
            + "async function saveKugouToken(){const t=document.getElementById('kgtk').value.trim();if(!t)return;"
            + "await fetch('/api/kugou-token',{method:'POST',body:JSON.stringify({token:t})});tip('已发送酷狗凭证到投影仪，请看电视屏幕');}"
            + "async function uploadFile(){const f=document.getElementById('file').files[0];if(!f){tip('请先选择音频文件');return;}"
            + "tip('正在上传 '+f.name+' ...');const r=await fetch('/api/upload?name='+encodeURIComponent(f.name),{method:'POST',body:f});"
            + "if(r.ok)tip('上传成功，已加入本地音乐库并播放！');else tip('上传失败');}"
            + "</script></body></html>";
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        int prev = -1;
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') {
                byte[] b = bos.toByteArray();
                int len = b.length;
                if (len > 0 && b[len - 1] == '\r') len--;
                return new String(b, 0, len, StandardCharsets.UTF_8);
            }
            bos.write(c);
            prev = c;
            if (bos.size() > 8192) break;
        }
        return bos.size() == 0 && prev == -1 ? null : bos.toString("UTF-8");
    }

    private static byte[] readFixed(InputStream in, int length) throws IOException {
        if (length <= 0) return new byte[0];
        byte[] data = new byte[length];
        int offset = 0;
        while (offset < length) {
            int n = in.read(data, offset, length - offset);
            if (n <= 0) break;
            offset += n;
        }
        return data;
    }

    private static void writeResponse(OutputStream out, int code, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String header = "HTTP/1.1 " + code + " OK\r\n"
            + "Content-Type: " + contentType + "\r\n"
            + "Content-Length: " + bytes.length + "\r\n"
            + "Access-Control-Allow-Origin: *\r\n"
            + "Connection: close\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.UTF_8));
        out.write(bytes);
        out.flush();
    }

    private static Map<String, String> parseQuery(String q) {
        Map<String, String> map = new HashMap<>();
        if (q == null || q.isEmpty()) return map;
        for (String pair : q.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                try {
                    map.put(
                        URLDecoder.decode(pair.substring(0, idx), "UTF-8"),
                        URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                    );
                } catch (Exception ignored) {
                }
            }
        }
        return map;
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "&#39;");
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
