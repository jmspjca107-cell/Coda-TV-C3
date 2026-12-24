package com.coda.tv;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.ConsoleMessage;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.InputStream;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Isolated Android WebView Passport session for Qishui Music (汽水音乐),
 * mirroring Coda's QishuiPassportSession + official 2046 secondary verification:
 *  - Loads local React 17 UMD + official ByteDance bdms.js 1.0.0.41 on https://api.qishui.com/
 *  - Uses a realistic desktop viewport (980x700) even while invisible so bdms fingerprint is authentic
 *  - Seeds 120-char msToken + XOR-5 browser fingerprint (account_sdk_source_info)
 *  - Calls /passport/web/get_qrcode/ & /passport/web/check_qrconnect/ with live a_bogus signing
 *  - Builds official PC scan URL https://bff-pc.qishui.com/light/invoke/scan_login?token=...
 *  - When error_code == 2046 arrives: expands verify_center decision if needed, displays the
 *    visible official ucWebSecondVerify UI with a TV D-pad Virtual Mouse Cursor (click + slider drag
 *    + physical mouse/touch support), and upon user completion resends check_qrconnect with
 *    isResend=true & biz_params!
 *  - Harvests HttpOnly sessionid_ss/sessionid/sid_guard cookies from Android CookieManager
 */
final class QishuiPassportSession {
    interface QrCallback {
        void onQrReady(Models.QrLogin qr, boolean bdmsSigned);
        void onError(String message);
    }

    interface PollCallback {
        void onPollResult(int code, String statusMessage, String harvestedCookie);
        void onError(String message);
    }

    interface HostHooks {
        void onVerifyOverlayChanged(boolean visible);
    }

    private static final String TAG = "CodaQishui";
    private static final String API_BASE = "https://api.qishui.com";
    private static final String BDMS_URL = "https://lf-headquarters-speed.yhgfb-cn-static.com/obj/rc-client-security/web/stable/1.0.0.41/bdms.js";
    private static final String QISHUI_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) SodaMusic/3.2.1 Chrome/136.0.7103.59 Electron/36.4.0 Safari/537.36";

    private final Context context;
    private final ViewGroup hostContainer;
    private final MultiPlatformClient client;
    private final HostHooks hostHooks;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SecureRandom rng = new SecureRandom();
    private final AtomicInteger reqSeq = new AtomicInteger(1);
    private final Map<String, JsCallback> pendingXhr = new ConcurrentHashMap<>();
    private final Map<String, JsCallback> pendingVerify = new ConcurrentHashMap<>();

    private FrameLayout verifyOverlay;
    private FrameLayout webHostFrame;
    private CursorOverlayView cursorOverlay;
    private TextView verifyHintText;
    private WebView webView;

    private boolean pageLoaded = false;
    private boolean bdmsReady = false;
    private boolean verifyModalVisible = false;
    private boolean inSecondVerify = false;
    private int sessionGeneration = 0;

    private String msToken = "";
    private String browserInfoHex = "";
    private int consecutive1049AfterScan = 0;
    private boolean observedScanned = false;

    // Virtual TV remote mouse pointer state inside WebView
    private float cursorX = 480f;
    private float cursorY = 340f;
    private boolean cursorDragging = false;
    private long dragDownTime = 0L;

    private interface JsCallback {
        void onResult(String jsonResult);
    }

    QishuiPassportSession(Context context, ViewGroup hostContainer, MultiPlatformClient client, HostHooks hostHooks) {
        this.context = context;
        this.hostContainer = hostContainer;
        this.client = client;
        this.hostHooks = hostHooks;
    }

    boolean isVerifyModalVisible() {
        return verifyModalVisible;
    }

    @SuppressLint({"SetJavaScriptEnabled", "JavascriptInterface"})
    void startFreshQr(QrCallback callback) {
        main.post(() -> {
            sessionGeneration++;
            final int gen = sessionGeneration;
            consecutive1049AfterScan = 0;
            observedScanned = false;
            inSecondVerify = false;
            msToken = generateMsToken();
            try {
                resetWebViewOnMain();
                waitForBootstrapThenCreateQr(callback, gen, 0);
            } catch (Throwable t) {
                Log.w(TAG, "WebView init failed, falling back to direct HTTP", t);
                client.createQishuiQrDirectFallback(msToken, new MultiPlatformClient.Callback<Models.QrLogin>() {
                    @Override
                    public void onSuccess(Models.QrLogin value) {
                        callback.onQrReady(value, false);
                    }

                    @Override
                    public void onError(String message) {
                        callback.onError(message);
                    }
                });
            }
        });
    }

    private void resetWebViewOnMain() {
        destroyOnMain();
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setCookie(API_BASE, "sessionid=; Max-Age=0; Path=/");
        cm.setCookie(API_BASE, "sessionid_ss=; Max-Age=0; Path=/");
        cm.setCookie(API_BASE, "sid_guard=; Max-Age=0; Path=/");
        cm.setCookie(API_BASE, "sid_tt=; Max-Age=0; Path=/");
        cm.flush();

        // Full-screen dim backdrop (INVISIBLE during normal QR scan, VISIBLE on 2046 challenge)
        verifyOverlay = new FrameLayout(context);
        verifyOverlay.setBackgroundColor(Color.argb(215, 6, 9, 16));
        verifyOverlay.setVisibility(View.INVISIBLE);
        verifyOverlay.setClickable(false);
        verifyOverlay.setFocusable(false);
        verifyOverlay.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);

        int hostW = hostContainer.getWidth() > 0 ? hostContainer.getWidth() : 1920;
        int hostH = hostContainer.getHeight() > 0 ? hostContainer.getHeight() : 1080;
        int cardW = Math.max(760, Math.min(1060, (int) (hostW * 0.58f)));
        int cardH = Math.max(560, Math.min(820, (int) (hostH * 0.78f)));

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.rgb(20, 27, 42));
        cardBg.setCornerRadius(24f);
        cardBg.setStroke(2, Color.argb(120, 96, 174, 255));
        card.setBackground(cardBg);
        card.setPadding(16, 14, 16, 14);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(10, 4, 10, 10);

        TextView title = new TextView(context);
        title.setText("汽水音乐官方安全验证（完成后自动继续登录）");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, 24f);
        header.addView(title);

        verifyHintText = new TextView(context);
        verifyHintText.setText("遥控操作：方向键移动蓝点 · OK 点击 · 菜单键按住拖滑块 · 返回键取消（亦支持鼠标直点）");
        verifyHintText.setTextColor(Color.rgb(154, 214, 255));
        verifyHintText.setTextSize(TypedValue.COMPLEX_UNIT_PX, 16f);
        verifyHintText.setPadding(0, 6, 0, 0);
        header.addView(verifyHintText);

        card.addView(header, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        webHostFrame = new FrameLayout(context);
        webHostFrame.setBackgroundColor(Color.WHITE);

        webView = new WebView(context);
        webView.setBackgroundColor(Color.WHITE);
        webView.setFocusable(false);
        webView.setFocusableInTouchMode(false);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setUserAgentString(QISHUI_UA);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        cm.setAcceptThirdPartyCookies(webView, true);

        webView.addJavascriptInterface(new Bridge(), "CodaQishuiBridge");
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage msg) {
                if (msg != null && msg.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    Log.w(TAG, "JS Error: " + msg.message() + " @" + msg.lineNumber());
                }
                return super.onConsoleMessage(msg);
            }
        });
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (request != null && request.getUrl() != null) {
                    String path = request.getUrl().getPath();
                    if ("/__coda_assets__/react.js".equals(path)) {
                        return openAssetJs("qishui/react.production.min.js");
                    }
                    if ("/__coda_assets__/react-dom.js".equals(path)) {
                        return openAssetJs("qishui/react-dom.production.min.js");
                    }
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                pageLoaded = true;
            }
        });

        webHostFrame.addView(webView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));

        cursorOverlay = new CursorOverlayView(context);
        webHostFrame.addView(cursorOverlay, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));

        card.addView(webHostFrame, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ));

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(cardW, cardH, Gravity.CENTER);
        verifyOverlay.addView(card, cardLp);

        hostContainer.addView(verifyOverlay, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));

        webView.loadDataWithBaseURL(API_BASE + "/", buildBootstrapHtml(msToken), "text/html", "utf-8", null);
    }

    private WebResourceResponse openAssetJs(String assetPath) {
        try {
            InputStream is = context.getAssets().open(assetPath);
            Map<String, String> headers = new HashMap<>();
            headers.put("Cache-Control", "no-store");
            headers.put("Access-Control-Allow-Origin", "*");
            return new WebResourceResponse("application/javascript", "utf-8", 200, "OK", headers, is);
        } catch (Exception e) {
            Log.e(TAG, "Failed to open asset " + assetPath, e);
            return null;
        }
    }

    private void setVerifyModalVisibleOnMain(boolean visible) {
        verifyModalVisible = visible;
        cursorDragging = false;
        if (verifyOverlay != null && webView != null) {
            if (visible) {
                verifyOverlay.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
                verifyOverlay.setClickable(true);
                verifyOverlay.setVisibility(View.VISIBLE);
                verifyOverlay.bringToFront();
                webView.setFocusable(true);
                webView.setFocusableInTouchMode(true);
                webView.requestFocus();
                int w = webHostFrame != null && webHostFrame.getWidth() > 0 ? webHostFrame.getWidth() : 960;
                int h = webHostFrame != null && webHostFrame.getHeight() > 0 ? webHostFrame.getHeight() : 660;
                cursorX = w * 0.5f;
                cursorY = h * 0.52f;
                updateVerifyHint();
                if (cursorOverlay != null) cursorOverlay.invalidate();
            } else {
                verifyOverlay.setVisibility(View.INVISIBLE);
                verifyOverlay.setClickable(false);
                verifyOverlay.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                webView.setFocusable(false);
                webView.setFocusableInTouchMode(false);
            }
        }
        if (hostHooks != null) hostHooks.onVerifyOverlayChanged(visible);
    }

    private void updateVerifyHint() {
        if (verifyHintText == null) return;
        if (cursorDragging) {
            verifyHintText.setText("拖动模式已开启：按 ← → 拖动滑块到缺口，再按 OK 键松手完成！（返回键取消）");
            verifyHintText.setTextColor(Color.rgb(94, 238, 162));
        } else {
            verifyHintText.setText("遥控操作：方向键移动蓝点 · OK 点击 · 菜单键按住拖滑块 · 返回键取消（亦支持鼠标直点）");
            verifyHintText.setTextColor(Color.rgb(154, 214, 255));
        }
    }

    /**
     * Handles TV remote keys while the official 2046 secondary verification modal is visible.
     * Lets users control a virtual mouse pointer with D-pad + OK click + MENU drag mode,
     * while digits / DEL pass directly through to focused SMS <input> elements.
     */
    boolean handleVerifyKeyEvent(KeyEvent event) {
        if (!verifyModalVisible || webView == null) return false;
        int code = event.getKeyCode();
        int action = event.getAction();

        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
            if (action == KeyEvent.ACTION_DOWN) {
                cancelSecondVerify();
            }
            return true;
        }

        boolean isDpadDir = (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
            || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT);
        boolean isConfirm = (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
            || code == KeyEvent.KEYCODE_NUMPAD_ENTER);
        boolean isMenu = (code == KeyEvent.KEYCODE_MENU);

        if (!isDpadDir && !isConfirm && !isMenu) {
            // Allow digits, backspace, hardware keyboard etc. straight into WebView inputs!
            return false;
        }

        if (action != KeyEvent.ACTION_DOWN) return true;

        int maxW = Math.max(200, webView.getWidth());
        int maxH = Math.max(200, webView.getHeight());
        float step = cursorDragging ? 14f : 28f;

        if (isDpadDir) {
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) cursorX = Math.max(8f, cursorX - step);
            else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) cursorX = Math.min(maxW - 8f, cursorX + step);
            else if (code == KeyEvent.KEYCODE_DPAD_UP) cursorY = Math.max(8f, cursorY - step);
            else if (code == KeyEvent.KEYCODE_DPAD_DOWN) cursorY = Math.min(maxH - 8f, cursorY + step);

            if (cursorDragging) {
                long now = SystemClock.uptimeMillis();
                MotionEvent move = MotionEvent.obtain(dragDownTime, now, MotionEvent.ACTION_MOVE, cursorX, cursorY, 0);
                webView.dispatchTouchEvent(move);
                move.recycle();
            }
            if (cursorOverlay != null) cursorOverlay.invalidate();
            return true;
        }

        if (isMenu) {
            long now = SystemClock.uptimeMillis();
            if (!cursorDragging) {
                cursorDragging = true;
                dragDownTime = now;
                MotionEvent down = MotionEvent.obtain(dragDownTime, now, MotionEvent.ACTION_DOWN, cursorX, cursorY, 0);
                webView.dispatchTouchEvent(down);
                down.recycle();
            } else {
                cursorDragging = false;
                MotionEvent up = MotionEvent.obtain(dragDownTime, now, MotionEvent.ACTION_UP, cursorX, cursorY, 0);
                webView.dispatchTouchEvent(up);
                up.recycle();
            }
            updateVerifyHint();
            if (cursorOverlay != null) cursorOverlay.invalidate();
            return true;
        }

        if (isConfirm) {
            long now = SystemClock.uptimeMillis();
            if (cursorDragging) {
                cursorDragging = false;
                MotionEvent up = MotionEvent.obtain(dragDownTime, now, MotionEvent.ACTION_UP, cursorX, cursorY, 0);
                webView.dispatchTouchEvent(up);
                up.recycle();
                updateVerifyHint();
                if (cursorOverlay != null) cursorOverlay.invalidate();
            } else {
                final float tapX = cursorX;
                final float tapY = cursorY;
                MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, tapX, tapY, 0);
                webView.dispatchTouchEvent(down);
                down.recycle();
                main.postDelayed(() -> {
                    if (webView == null || !verifyModalVisible) return;
                    long upTime = SystemClock.uptimeMillis();
                    MotionEvent up = MotionEvent.obtain(now, upTime, MotionEvent.ACTION_UP, tapX, tapY, 0);
                    webView.dispatchTouchEvent(up);
                    up.recycle();
                }, 45L);
            }
            return true;
        }
        return false;
    }

    void cancelSecondVerify() {
        main.post(() -> {
            if (webView != null && verifyModalVisible) {
                try {
                    webView.evaluateJavascript("window.__codaCancelSecondVerify && window.__codaCancelSecondVerify();", null);
                } catch (Throwable ignored) {
                }
            }
            setVerifyModalVisibleOnMain(false);
        });
    }

    private void waitForBootstrapThenCreateQr(QrCallback callback, int gen, int attempt) {
        if (gen != sessionGeneration || webView == null) {
            return;
        }
        if (attempt > 38) {
            fetchBrowserInfoAndCreateQr(callback, gen);
            return;
        }
        if (!pageLoaded) {
            main.postDelayed(() -> waitForBootstrapThenCreateQr(callback, gen, attempt + 1), 200L);
            return;
        }
        webView.evaluateJavascript("window.__codaBdmsState()", value -> {
            if (gen != sessionGeneration) return;
            if (value != null && value.contains("READY")) {
                bdmsReady = true;
                Log.i(TAG, "bdms.js 1.0.0.41 READY on attempt " + attempt);
                fetchBrowserInfoAndCreateQr(callback, gen);
            } else if (value != null && value.contains("FAIL")) {
                bdmsReady = false;
                Log.w(TAG, "bdms.js failed/unsupported in WebView, continuing unsigned on attempt " + attempt);
                fetchBrowserInfoAndCreateQr(callback, gen);
            } else {
                main.postDelayed(() -> waitForBootstrapThenCreateQr(callback, gen, attempt + 1), 200L);
            }
        });
    }

    private void fetchBrowserInfoAndCreateQr(QrCallback callback, int gen) {
        if (gen != sessionGeneration || webView == null) return;
        webView.evaluateJavascript("JSON.stringify({react:typeof window.ucSecondVerifyReact,rdom:typeof window.ucSecondVerifyReactDom,w:window.innerWidth,h:window.innerHeight,hex:window.__codaBrowserInfoHex()})", value -> {
            if (gen != sessionGeneration) return;
            String raw = unquoteJs(value);
            try {
                JSONObject infoObj = new JSONObject(raw.replace("\\\"", "\""));
                Log.i(TAG, "WebView env: react=" + infoObj.optString("react")
                    + " rdom=" + infoObj.optString("rdom")
                    + " viewport=" + infoObj.optInt("w") + "x" + infoObj.optInt("h"));
                browserInfoHex = infoObj.optString("hex", "");
            } catch (Exception e) {
                browserInfoHex = "";
            }
            if (browserInfoHex.isEmpty()) browserInfoHex = buildFallbackBrowserInfoHex();

            Map<String, String> params = buildCommonParams();
            params.put("next", API_BASE);
            params.put("need_logo", "false");
            params.put("need_short_url", "false");
            String url = API_BASE + "/passport/web/get_qrcode/?" + encodeQuery(params);
            JSONObject headers = buildRequestHeaders(params.get("biz_trace_id"), null);

            execXhr("GET", url, headers, null, jsonStr -> {
                if (gen != sessionGeneration) return;
                try {
                    JSONObject wrap = new JSONObject(jsonStr);
                    if (!wrap.optBoolean("ok", false)) {
                        throw new Exception(wrap.optString("error", "网络请求失败"));
                    }
                    JSONObject env = new JSONObject(wrap.optString("body", "{}"));
                    JSONObject data = env.optJSONObject("data");
                    if (data == null || data.optInt("error_code", -1) != 0) {
                        String desc = data == null ? env.optString("message", "取码失败")
                            : data.optString("description", "错误码 " + data.optInt("error_code", -1));
                        throw new Exception(desc);
                    }
                    String pollToken = data.optString("token", "").trim();
                    String indexUrl = data.optString("qrcode_index_url", "").trim();
                    String scanUrl = buildOfficialScanUrl(indexUrl, pollToken);
                    Log.i(TAG, "get_qrcode OK bdmsReady=" + bdmsReady + " tokenLen=" + pollToken.length() + " scanUrl=" + scanUrl);
                    Bitmap qrBmp = MultiPlatformClient.createQrBitmap(scanUrl, 420);
                    Models.QrLogin qr = new Models.QrLogin(Models.LoginChannel.QISHUI, pollToken, scanUrl, msToken, qrBmp);
                    callback.onQrReady(qr, bdmsReady);
                } catch (Exception e) {
                    callback.onError(e.getMessage() == null ? "汽水二维码获取失败" : e.getMessage());
                }
            });
        });
    }

    void pollQr(Models.QrLogin qr, PollCallback callback) {
        main.post(() -> {
            if (inSecondVerify) {
                // Pause duplicate polling while user completes interactive 2046 challenge
                return;
            }
            if (qr == null || qr.key.isEmpty()) {
                callback.onError("无效汽水二维码");
                return;
            }
            if (webView == null) {
                client.pollQishuiQrDirectFallback(qr, callback);
                return;
            }
            final int gen = sessionGeneration;
            sendCheckQrConnect(qr, gen, false, null, callback);
        });
    }

    private void sendCheckQrConnect(
        Models.QrLogin qr, int gen, boolean isResend, Map<String, String> extraBizParams, PollCallback callback
    ) {
        if (gen != sessionGeneration || webView == null) return;

        Map<String, String> params = buildCommonParams();
        if (isResend) params.put("isResend", "true");
        String url = API_BASE + "/passport/web/check_qrconnect/?" + encodeQuery(params);

        Map<String, String> form = new LinkedHashMap<>();
        form.put("need_logo", "false");
        form.put("need_short_url", "false");
        form.put("is_frontier", "true");
        form.put("token", qr.key);
        form.put("is_new_login", "1");
        form.put("next", API_BASE);
        if (extraBizParams != null) {
            for (Map.Entry<String, String> e : extraBizParams.entrySet()) {
                String k = e.getKey();
                if (k == null || k.isEmpty() || "token".equals(k)) continue;
                form.put(k, e.getValue());
            }
        }
        String bodyStr = encodeQuery(form);
        JSONObject headers = buildRequestHeaders(params.get("biz_trace_id"), bodyStr);

        execXhr("POST", url, headers, bodyStr, jsonStr -> {
            if (gen != sessionGeneration) return;
            try {
                JSONObject wrap = new JSONObject(jsonStr);
                if (!wrap.optBoolean("ok", false)) {
                    callback.onPollResult(801, "正在等待汽水音乐 App 扫码...", "");
                    return;
                }
                JSONObject env = new JSONObject(wrap.optString("body", "{}"));
                JSONObject data = env.optJSONObject("data");
                if (data == null) {
                    callback.onPollResult(801, "请使用手机汽水音乐 App 扫码", "");
                    return;
                }
                int errCode = data.optInt("error_code", 0);
                if (errCode == 2046) {
                    if (isResend) {
                        Log.w(TAG, "check_qrconnect still returned 2046 after second verify resend");
                        callback.onPollResult(800, "二次验证已提交但服务端仍需验证，请按确认刷新二维码重试", "");
                        return;
                    }
                    Log.i(TAG, "check_qrconnect triggered 2046 -> launching official visible ucWebSecondVerify");
                    launchSecondVerify(qr, gen, env, callback);
                    return;
                }
                if (errCode == 1049) {
                    if (observedScanned && consecutive1049AfterScan < 3) {
                        consecutive1049AfterScan++;
                        callback.onPollResult(802, "汽水确认同步中，请稍候...", "");
                        return;
                    }
                    callback.onPollResult(800, "汽水安全校验未通过(1049)，请按确认刷新二维码重试", "");
                    return;
                }
                if (errCode == 7) {
                    callback.onPollResult(801, "汽水访问较频繁，自动放缓检测...", "");
                    return;
                }
                if (errCode != 0) {
                    String desc = data.optString("description", "错误码 " + errCode);
                    callback.onPollResult(800, "汽水登录提示：" + desc, "");
                    return;
                }

                String status = data.optString("status", "").toLowerCase(Locale.US);
                String sessionCookie = data.optString("session_cookie", "").trim();
                if ("null".equalsIgnoreCase(sessionCookie)) sessionCookie = "";

                if ("expired".equals(status) || "refused".equals(status) || "5".equals(status)) {
                    callback.onPollResult(800, "汽水二维码已过期或被取消，按确认键刷新", "");
                    return;
                }
                if ("scanned".equals(status) || "2".equals(status)) {
                    observedScanned = true;
                    callback.onPollResult(802, "汽水音乐已扫码！请在手机上点击「确认登录」", "");
                    return;
                }
                if ("confirmed".equals(status) || "3".equals(status) || "success".equals(status) || !sessionCookie.isEmpty()) {
                    CookieManager.getInstance().flush();
                    String jarCookie = mergeCookies(
                        CookieManager.getInstance().getCookie(API_BASE),
                        CookieManager.getInstance().getCookie("https://qishui.com")
                    );
                    String combined = mergeCookies(jarCookie, sessionCookie);
                    Log.i(TAG, "check_qrconnect confirmed hasSession=" + hasQishuiSessionToken(combined));
                    if (hasQishuiSessionToken(combined)) {
                        callback.onPollResult(803, "汽水音乐扫码确认成功！正在同步歌单...", combined);
                    } else {
                        observedScanned = true;
                        callback.onPollResult(802, "手机已确认，正在获取汽水会话凭证...", "");
                    }
                    return;
                }
                Log.d(TAG, "check_qrconnect err=" + errCode + " status=" + status);
                callback.onPollResult(801, "请使用手机汽水音乐 App 扫码登录", "");
            } catch (Exception e) {
                callback.onPollResult(801, "等待汽水扫码...", "");
            }
        });
    }

    private void launchSecondVerify(Models.QrLogin qr, int gen, JSONObject envelope, PollCallback callback) {
        if (gen != sessionGeneration || webView == null) return;
        inSecondVerify = true;
        try {
            JSONObject decision = mergeDecision(envelope);
            if (decision.optString("verify_portrait_id", "").trim().isEmpty()) {
                decision.put("verify_portrait_id", client.getOrCreateQishuiPortraitId());
            }
            Map<String, String> bizParams = normalizeBizParams(decision.opt("biz_params"));

            JSONObject generalParams = new JSONObject();
            String did = client.getOrCreateQishuiDeviceId();
            String iid = client.getOrCreateQishuiInstallId();
            generalParams.put("device_id", did);
            generalParams.put("install_id", iid);
            generalParams.put("did", did);
            generalParams.put("iid", iid);
            generalParams.put("device_platform", "PC");
            generalParams.put("version_code", "3.5.2");
            JSONObject options = new JSONObject();
            options.put("generalParams", generalParams);

            setVerifyModalVisibleOnMain(true);

            String verifyId = "v" + reqSeq.getAndIncrement();
            pendingVerify.put(verifyId, resultJson -> {
                inSecondVerify = false;
                setVerifyModalVisibleOnMain(false);
                if (gen != sessionGeneration) return;
                try {
                    JSONObject res = new JSONObject(resultJson == null ? "{}" : resultJson);
                    boolean ok = res.optBoolean("status", false);
                    Log.i(TAG, "ucWebSecondVerify finished ok=" + ok + " msg=" + res.optString("message", ""));
                    if (ok) {
                        sendCheckQrConnect(qr, gen, true, bizParams, callback);
                    } else {
                        String msg = res.optString("message", "").trim();
                        if (msg.isEmpty()) msg = "二次验证未完成";
                        callback.onPollResult(800, msg + "，按确认键刷新二维码重试", "");
                    }
                } catch (Exception e) {
                    callback.onPollResult(800, "二次验证异常，按确认键刷新二维码重试", "");
                }
            });

            String js = "window.__codaRunSecondVerify("
                + JSONObject.quote(verifyId) + ","
                + JSONObject.quote(decision.toString()) + ","
                + JSONObject.quote(options.toString()) + ");";
            webView.evaluateJavascript(js, null);
        } catch (Exception e) {
            inSecondVerify = false;
            setVerifyModalVisibleOnMain(false);
            callback.onPollResult(800, "安全验证初始化失败：" + e.getMessage(), "");
        }
    }

    void destroy() {
        main.post(() -> {
            sessionGeneration++;
            destroyOnMain();
        });
    }

    private void destroyOnMain() {
        pendingXhr.clear();
        pendingVerify.clear();
        pageLoaded = false;
        bdmsReady = false;
        inSecondVerify = false;
        cursorDragging = false;
        boolean wasVisible = verifyModalVisible;
        verifyModalVisible = false;
        if (verifyOverlay != null) {
            try {
                hostContainer.removeView(verifyOverlay);
            } catch (Throwable ignored) {
            }
            verifyOverlay = null;
            webHostFrame = null;
            cursorOverlay = null;
            verifyHintText = null;
        }
        if (webView != null) {
            try {
                webView.stopLoading();
                webView.destroy();
            } catch (Throwable ignored) {
            }
            webView = null;
        }
        if (wasVisible && hostHooks != null) {
            hostHooks.onVerifyOverlayChanged(false);
        }
    }

    private void execXhr(String method, String url, JSONObject headers, String body, JsCallback cb) {
        if (webView == null) {
            cb.onResult("{\"ok\":false,\"error\":\"WebView closed\"}");
            return;
        }
        String reqId = "q" + reqSeq.getAndIncrement();
        pendingXhr.put(reqId, cb);
        try {
            JSONObject payload = new JSONObject();
            payload.put("id", reqId);
            payload.put("method", method);
            payload.put("url", url);
            payload.put("headers", headers);
            if (body != null) payload.put("body", body);
            String js = "window.__codaExecXhr(" + JSONObject.quote(payload.toString()) + ");";
            webView.evaluateJavascript(js, null);
        } catch (Exception e) {
            pendingXhr.remove(reqId);
            cb.onResult("{\"ok\":false,\"error\":\"JS dispatch error\"}");
        }
    }

    private final class Bridge {
        @JavascriptInterface
        public void onXhrDone(String reqId, String resultJson) {
            JsCallback cb = pendingXhr.remove(reqId);
            if (cb != null) {
                main.post(() -> cb.onResult(resultJson));
            }
        }

        @JavascriptInterface
        public void onVerifyDone(String verifyId, String resultJson) {
            JsCallback cb = pendingVerify.remove(verifyId);
            if (cb != null) {
                main.post(() -> cb.onResult(resultJson));
            }
        }
    }

    private Map<String, String> buildCommonParams() {
        String did = client.getOrCreateQishuiDeviceId();
        String iid = client.getOrCreateQishuiInstallId();
        Map<String, String> p = new LinkedHashMap<>();
        p.put("passport_jssdk_version", "2.4.13");
        p.put("passport_jssdk_type", "normal");
        p.put("is_from_ttaccountsdk", "1");
        p.put("aid", "386088");
        p.put("language", "zh");
        p.put("account_sdk_source", "web");
        p.put("p_js_v", "2.4.13");
        p.put("p_js_t", "pro");
        p.put("p_zt", "3.3.5");
        p.put("p_ver", "1.0.29");
        p.put("request_host", "app://resources");
        p.put("p_bd", "1.0.0.41");
        p.put("biz_trace_id", randomHex(4));
        p.put("is_new_login", "1");
        p.put("is_from_iesaccountsaas", "1");
        p.put("device_id", did);
        p.put("install_id", iid);
        p.put("did", did);
        p.put("iid", iid);
        p.put("device_platform", "PC");
        p.put("version_code", "3.5.2");
        if (!browserInfoHex.isEmpty()) p.put("account_sdk_source_info", browserInfoHex);
        p.put("msToken", msToken);
        return p;
    }

    private JSONObject buildRequestHeaders(String bizTraceId, String postBody) {
        JSONObject h = new JSONObject();
        try {
            String traceId = randomHex(16);
            h.put("Accept", "application/json, text/javascript");
            h.put("x-tt-passport-verify-portrait", client.getOrCreateQishuiPortraitId());
            if (bizTraceId != null) h.put("x-tt-passport-trace-id", bizTraceId);
            h.put("x-tt-trace-id", "00-" + traceId + "-" + traceId.substring(0, 16) + "-01");
            if (postBody != null) {
                h.put("Content-Type", "application/x-www-form-urlencoded");
                h.put("x-ss-stub", md5Upper(postBody));
            }
        } catch (Exception ignored) {
        }
        return h;
    }

    private String buildBootstrapHtml(String token) {
        String safeTok = JSONObject.quote(token);
        return "<!doctype html><html><head><meta charset='utf-8'>"
            + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
            + "<style>"
            + "html,body{width:100%;height:100%;margin:0;padding:0;background:#ffffff;font-family:sans-serif;overflow:auto;}"
            + "#mfa-status{position:fixed;top:14px;left:50%;transform:translateX(-50%);z-index:2147483640;"
            + "padding:10px 18px;border-radius:10px;background:#f0f6ff;color:#16305a;font-size:15px;"
            + "box-shadow:0 2px 10px rgba(0,0,0,.12);display:none;}"
            + "#tv-numpad{position:fixed;left:0;right:0;bottom:0;z-index:2147483645;display:none;"
            + "justify-content:center;align-items:center;gap:6px;padding:8px 10px;"
            + "background:rgba(16,22,36,.94);border-top:1px solid rgba(110,178,255,.35);}"
            + "#tv-numpad button{min-width:48px;height:38px;border:none;border-radius:8px;background:#263554;"
            + "color:#fff;font-size:17px;font-weight:700;padding:0 10px;cursor:pointer;}"
            + "#tv-numpad button.act{background:#2374f5;}"
            + "</style>"
            + "<script src='/__coda_assets__/react.js'></script>"
            + "<script src='/__coda_assets__/react-dom.js'></script>"
            + "<script>"
            + "window.ucSecondVerifyReact=window.React;window.ucSecondVerifyReactDom=window.ReactDOM;"
            + "try{localStorage.setItem('xmst'," + safeTok + ");localStorage.setItem('xmsty'," + safeTok + ");}catch(e){}"
            + "window.__bdmsState='WAIT';"
            + "window.addEventListener('error',function(){if(window.__bdmsState==='WAIT')window.__bdmsState='FAIL';});"
            + "window.__codaBdmsState=function(){return window.__bdmsState;};"
            + "function xor5Hex(s){var b=new TextEncoder().encode(String(s)),r='';for(var i=0;i<b.length;i++){var h=(b[i]^5).toString(16);r+=(h.length<2?'0':'')+h;}return r;}"
            + "window.__codaBrowserInfoHex=function(){try{"
            + "var info={hardwareConcurrency:navigator.hardwareConcurrency||4,webdriver:false,chromedriver:false,shelldriver:false,"
            + "plugins:0,permissions:[],innerHeight:window.innerHeight||700,innerWidth:window.innerWidth||980,"
            + "outerHeight:window.outerHeight||700,outerWidth:window.outerWidth||980,"
            + "stoargeStatus:{indexedDB:{idb:typeof indexedDB,isSafari:false,hasFetch:true},localStorage:{isSupportLStorage:true,size:240,write:true},storageQuotaStatus:{isPrivate:false}},"
            + "webgl:{},notificationPermission:'default',performance:{timeOrigin:Date.now(),usedJSHeapSize:'unsupport',navigationTiming:{guleStart:'none',guleDuration:'none'}},"
            + "request_host:'resources',request_pathname:'/main.asar/main.html',"
            + "browser:{t:String(Date.now()).split('').reverse().join(''),bit_protocol:'false',bit_helper:false}};"
            + "return xor5Hex(JSON.stringify(info));"
            + "}catch(e){return '';}};"
            + "function xhrPromise(req){return new Promise(function(resolve,reject){var xhr=new XMLHttpRequest();"
            + "xhr.withCredentials=true;xhr.open(req.method||'GET',req.url,true);"
            + "if(req.headers){for(var k in req.headers){if(Object.prototype.hasOwnProperty.call(req.headers,k)){try{xhr.setRequestHeader(k,String(req.headers[k]));}catch(e){}}}}"
            + "xhr.timeout=req.timeout||22000;"
            + "xhr.onload=function(){resolve({ok:xhr.status>=200&&xhr.status<400,status:xhr.status,body:xhr.responseText||''});};"
            + "xhr.onerror=function(){resolve({ok:false,status:0,error:'XHR network error'});};"
            + "xhr.ontimeout=function(){resolve({ok:false,status:0,error:'XHR timeout'});};"
            + "xhr.send(req.body==null?null:req.body);});}"
            + "window.__codaExecXhr=function(raw){var req=JSON.parse(raw);xhrPromise(req).then(function(r){CodaQishuiBridge.onXhrDone(req.id,JSON.stringify(r));});};"
            + "function setMfaTip(msg,isErr){var el=document.getElementById('mfa-status');if(!el)return;el.textContent=msg||'';el.style.color=isErr?'#c62828':'#16305a';el.style.display=msg?'block':'none';}"
            + "function normObj(v){if(!v)return {};if(typeof v==='object')return v;try{return JSON.parse(String(v));}catch(e){return {};}}"
            + "function formEnc(obj){var sp=new URLSearchParams();for(var k in obj){if(!Object.prototype.hasOwnProperty.call(obj,k))continue;var v=obj[k];if(v==null)continue;sp.set(k,typeof v==='object'?JSON.stringify(v):String(v));}return sp.toString();}"
            + "function loadScriptOnce(url){return new Promise(function(resolve,reject){var s=document.createElement('script');s.type='text/javascript';s.crossOrigin='anonymous';s.src=url;s.onload=resolve;s.onerror=function(){reject(new Error('官方验证脚本加载失败'));};document.head.appendChild(s);});}"
            + "window.__codaMfaFinish=null;"
            + "window.__codaLastInput=null;"
            + "document.addEventListener('focusin',function(e){if(e&&e.target&&(e.target.tagName==='INPUT'||e.target.tagName==='TEXTAREA'))window.__codaLastInput=e.target;},true);"
            + "window.__codaPadKey=function(ch){var el=document.activeElement;"
            + "if(!el||(el.tagName!=='INPUT'&&el.tagName!=='TEXTAREA'))el=window.__codaLastInput||document.querySelector('input:not([type=hidden]):not([type=checkbox]):not([type=radio])');"
            + "if(!el)return;try{el.focus();}catch(e){}"
            + "var cur=String(el.value||'');var next=(ch==='DEL')?(cur.length>0?cur.slice(0,-1):''):(cur+ch);"
            + "var setter=Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype,'value');"
            + "if(setter&&setter.set)setter.set.call(el,next);else el.value=next;"
            + "el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));};"
            + "function showNumpad(on){var p=document.getElementById('tv-numpad');if(p)p.style.display=on?'flex':'none';}"
            + "window.__codaCancelSecondVerify=function(){showNumpad(false);if(window.__codaMfaFinish){window.__codaMfaFinish({status:false,message:'已取消安全验证'});}};"
            + "window.__codaRunSecondVerify=function(verifyId,decRaw,optRaw){"
            + "var originDec=JSON.parse(decRaw||'{}');var opts=JSON.parse(optRaw||'{}');"
            + "var done=false;"
            + "function finish(res){if(done)return;done=true;window.__codaMfaFinish=null;showNumpad(false);setMfaTip('',false);"
            + "var out={status:false,message:'验证未完成'};try{if(res&&typeof res==='object'){out=JSON.parse(JSON.stringify(res));}}catch(e){}"
            + "CodaQishuiBridge.onVerifyDone(verifyId,JSON.stringify(out));}"
            + "window.__codaMfaFinish=finish;showNumpad(true);"
            + "setMfaTip('正在加载汽水官方安全验证组件...',false);"
            + "var pExpand;"
            + "if(originDec.verify_from==='verify_center'){"
            + "var pay=Object.assign({aid:386088},originDec,opts.generalParams||{});delete pay.is_login;"
            + "pExpand=xhrPromise({method:'POST',url:'https://api.qishui.com/passport/safe/pack_verify_ways_data/?aid=386088',"
            + "headers:{'Content-Type':'application/x-www-form-urlencoded','x-tt-passport-verify-portrait':originDec.verify_portrait_id||''},"
            + "body:formEnc(pay),timeout:25000}).then(function(resp){"
            + "if(!resp.ok)throw new Error('获取验证方案失败 HTTP '+resp.status);"
            + "var env=JSON.parse(resp.body||'{}');var exp=env.data||env;return Object.assign({},originDec,exp);});"
            + "}else{pExpand=Promise.resolve(originDec);}"
            + "pExpand.then(function(dec){"
            + "if(!dec.url)throw new Error('缺少验证组件地址');"
            + "var evp=normObj(dec.event_params);"
            + "var u=new URL(String(dec.url),'https://api.qishui.com/');"
            + "u.searchParams.set('aid','386088');"
            + "u.searchParams.set('verify_reason',String(evp.verify_reason||''));"
            + "u.searchParams.set('verify_scene',String(evp.verify_scene||''));"
            + "window.$$account_verify_portrait_id=dec.verify_portrait_id||'';"
            + "var pScript=(typeof window.ucWebSecondVerify==='function')?Promise.resolve():loadScriptOnce(u.toString());"
            + "return pScript.then(function(){return {dec:dec,evp:evp};});"
            + "}).then(function(ctx){"
            + "if(typeof window.ucWebSecondVerify!=='function')throw new Error('验证组件未导出 ucWebSecondVerify');"
            + "setMfaTip('',false);"
            + "var data=Object.assign({},ctx.dec,{"
            + "verifyFinishCallback:finish,aid:386088,isNewVerifyUI:true,generalParams:opts.generalParams||{},"
            + "newSecondVerifyWebOptions:{host:'https://api.qishui.com',verifyAppName:'汽水音乐移动端'},"
            + "newSecondVerificationCall:{reportAppLog:function(){}},"
            + "event_params:ctx.evp,"
            + "monitorTime:{startTime:Date.now(),fetchEndTime:Date.now(),scriptLoadStartTime:0,scriptLoadEndTime:Date.now(),renderStartTime:Date.now()},"
            + "fun:ctx.dec.verify_from==='verify_center'?'verify_center':'verify',"
            + "uc_account_verify_version:'1.0.29'});"
            + "window.ucWebSecondVerify(data);"
            + "}).catch(function(err){setMfaTip(String(err&&err.message?err.message:err),true);setTimeout(function(){finish({status:false,message:String(err&&err.message?err.message:err)});},1800);});"
            + "};"
            + "</script>"
            + "<script src='" + BDMS_URL + "' onload=\"try{if(window.bdms&&window.bdms.init){window.bdms.init({aid:386088,paths:['/passport']});window.__bdmsState='READY';}else{window.__bdmsState='FAIL';}}catch(e){window.__bdmsState='FAIL';}\" onerror=\"window.__bdmsState='FAIL';\"></script>"
            + "</head><body><div id='mfa-status'></div>"
            + "<div id='tv-numpad'>"
            + "<span style='color:#9ec5ff;font-size:13px;margin-right:4px'>验证码数字:</span>"
            + "<button type='button' onmousedown='event.preventDefault()' onclick=\"__codaPadKey('1')\">1</button>"
            + "<button type='button' onmousedown='event.preventDefault()' onclick=\"__codaPadKey('2')\">2</button>"
            + "<button type='button' onmousedown='event.preventDefault()' onclick=\"__codaPadKey('3')\">3</button>"
            + "<button type='button' onmousedown='event.preventDefault()' onclick=\"__codaPadKey('4')\">4</button>"
            + "<button type='button' onmousedown='event.preventDefault()' onclick=\"__codaPadKey('5')\">5</button>"
            + "<button type='button' onmousedown='event.preventDefault()' onclick=\"__codaPadKey('6')\">6</button>"
            + "<button type='button' onmousedown='event.preventDefault()' onclick=\"__codaPadKey('7')\">7</button>"
            + "<button type='button' onmousedown='event.preventDefault()' onclick=\"__codaPadKey('8')\">8</button>"
            + "<button type='button' onmousedown='event.preventDefault()' onclick=\"__codaPadKey('9')\">9</button>"
            + "<button type='button' onmousedown='event.preventDefault()' onclick=\"__codaPadKey('0')\">0</button>"
            + "<button type='button' class='act' onmousedown='event.preventDefault()' onclick=\"__codaPadKey('DEL')\">退格</button>"
            + "</div></body></html>";
    }

    private final class CursorOverlayView extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);

        CursorOverlayView(Context context) {
            super(context);
            stroke.setStyle(Paint.Style.STROKE);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (!verifyModalVisible) return;
            float r = cursorDragging ? 18f : 14f;
            fill.setColor(cursorDragging ? Color.argb(170, 22, 214, 134) : Color.argb(170, 38, 130, 255));
            canvas.drawCircle(cursorX, cursorY, r, fill);
            stroke.setColor(Color.WHITE);
            stroke.setStrokeWidth(3.5f);
            canvas.drawCircle(cursorX, cursorY, r, stroke);
            fill.setColor(Color.WHITE);
            canvas.drawCircle(cursorX, cursorY, 3.5f, fill);
        }
    }

    private static JSONObject mergeDecision(JSONObject envelope) {
        JSONObject out = new JSONObject();
        if (envelope == null) return out;
        try {
            Iterator<String> it = envelope.keys();
            while (it.hasNext()) {
                String k = it.next();
                if ("data".equals(k)) continue;
                out.put(k, envelope.opt(k));
            }
            JSONObject data = envelope.optJSONObject("data");
            if (data != null) {
                Iterator<String> dit = data.keys();
                while (dit.hasNext()) {
                    String k = dit.next();
                    out.put(k, data.opt(k));
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static Map<String, String> normalizeBizParams(Object raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null || raw == JSONObject.NULL) return out;
        try {
            if (raw instanceof JSONObject) {
                JSONObject obj = (JSONObject) raw;
                Iterator<String> it = obj.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    Object v = obj.opt(k);
                    if (v != null && v != JSONObject.NULL) out.put(k, String.valueOf(v));
                }
                return out;
            }
            String s = String.valueOf(raw).trim();
            if (s.isEmpty() || "null".equalsIgnoreCase(s)) return out;
            if (s.startsWith("{")) {
                return normalizeBizParams(new JSONObject(s));
            }
            for (String pair : s.split("&")) {
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    String k = URLDecoder.decode(pair.substring(0, eq), "UTF-8");
                    String v = URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                    out.put(k, v);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    static String buildOfficialScanUrl(String qrcodeIndexUrl, String fallbackToken) {
        String scanToken = "";
        if (qrcodeIndexUrl != null && !qrcodeIndexUrl.isEmpty()) {
            try {
                Uri u = Uri.parse(qrcodeIndexUrl);
                String t = u.getQueryParameter("token");
                if (t != null && !t.trim().isEmpty()) scanToken = t.trim();
            } catch (Exception ignored) {
            }
        }
        if (scanToken.isEmpty()) scanToken = fallbackToken == null ? "" : fallbackToken.trim();
        try {
            return "https://bff-pc.qishui.com/light/invoke/scan_login?token="
                + URLEncoder.encode(scanToken, "UTF-8")
                + "&os=Windows&computer_name=Coda-TV-C3";
        } catch (Exception e) {
            return "https://bff-pc.qishui.com/light/invoke/scan_login?token=" + scanToken + "&os=Windows&computer_name=Coda-TV-C3";
        }
    }

    static boolean hasQishuiSessionToken(String cookie) {
        if (cookie == null || cookie.isEmpty()) return false;
        return cookie.contains("sessionid_ss=")
            || cookie.contains("sessionid=")
            || cookie.contains("sid_guard=")
            || cookie.contains("sid_tt=");
    }

    private static String mergeCookies(String c1, String c2) {
        Map<String, String> map = new LinkedHashMap<>();
        parseInto(map, c1);
        parseInto(map, c2);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : map.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append("=").append(e.getValue());
        }
        return sb.toString();
    }

    private static void parseInto(Map<String, String> map, String raw) {
        if (raw == null || raw.isEmpty()) return;
        for (String part : raw.split(";")) {
            String t = part.trim();
            int eq = t.indexOf('=');
            if (eq <= 0) continue;
            String k = t.substring(0, eq).trim();
            String v = t.substring(eq + 1).trim();
            if (k.isEmpty() || v.isEmpty()) continue;
            String kl = k.toLowerCase(Locale.US);
            if ("path".equals(kl) || "domain".equals(kl) || "expires".equals(kl)
                || "max-age".equals(kl) || "samesite".equals(kl) || "httponly".equals(kl) || "secure".equals(kl)) {
                continue;
            }
            map.put(k, v);
        }
    }

    private String generateMsToken() {
        byte[] bytes = new byte[88];
        rng.nextBytes(bytes);
        String b64 = Base64.encodeToString(bytes, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        return b64 + "==";
    }

    private String randomHex(int byteCount) {
        byte[] b = new byte[byteCount];
        rng.nextBytes(b);
        StringBuilder sb = new StringBuilder(byteCount * 2);
        for (byte x : b) sb.append(String.format(Locale.US, "%02x", x & 0xff));
        return sb.toString();
    }

    private static String md5Upper(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] dig = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(32);
            for (byte x : dig) sb.append(String.format(Locale.US, "%02X", x & 0xff));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String encodeQuery(Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (e.getValue() == null) continue;
            if (sb.length() > 0) sb.append('&');
            try {
                sb.append(URLEncoder.encode(e.getKey(), "UTF-8")).append('=').append(URLEncoder.encode(e.getValue(), "UTF-8"));
            } catch (Exception ignored) {
            }
        }
        return sb.toString();
    }

    private static String buildFallbackBrowserInfoHex() {
        String json = "{\"hardwareConcurrency\":4,\"webdriver\":false,\"request_host\":\"resources\",\"request_pathname\":\"/main.asar/main.html\"}";
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format(Locale.US, "%02x", (b & 0xff) ^ 5));
        return sb.toString();
    }

    private static String unquoteJs(String s) {
        if (s == null) return "";
        String t = s.trim();
        if ("null".equals(t)) return "";
        if (t.length() >= 2 && t.startsWith("\"") && t.endsWith("\"")) {
            return t.substring(1, t.length() - 1).replace("\\\"", "\"");
        }
        return t;
    }
}
