package com.bybitbot.studio;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public class MainActivity extends Activity {
    private WebView webView;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.parseColor("#0b0f19"));
        prefs = getSharedPreferences("BybitBotStudioPrefs", Context.MODE_PRIVATE);

        webView = new WebView(this);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setAllowFileAccess(true);

        webView.setBackgroundColor(Color.parseColor("#0b0f19"));
        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");

        setContentView(webView);
        webView.loadUrl("file:///android_asset/index.html");
    }

    @Override
    public void onBackPressed() {
        webView.evaluateJavascript("if(window.__handleBack && window.__handleBack()) { 'handled'; } else { 'exit'; }", value -> {
            if (value == null || !value.contains("handled")) {
                finish();
            }
        });
    }

    public class AndroidBridge {
        @JavascriptInterface
        public void saveData(String key, String value) {
            prefs.edit().putString(key, value).apply();
        }

        @JavascriptInterface
        public String loadData(String key) {
            return prefs.getString(key, "");
        }

        @JavascriptInterface
        public void setKeepScreenOn(final boolean enable) {
            runOnUiThread(() -> {
                if (enable) {
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                } else {
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                }
            });
        }

        @JavascriptInterface
        public String hmacSha256(String secret, String message) {
            try {
                Mac sha256 = Mac.getInstance("HmacSHA256");
                SecretKeySpec keySpec = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
                sha256.init(keySpec);
                byte[] hash = sha256.doFinal(message.getBytes(StandardCharsets.UTF_8));
                StringBuilder hex = new StringBuilder();
                for (byte b : hash) {
                    String h = Integer.toHexString(0xff & b);
                    if (h.length() == 1) hex.append('0');
                    hex.append(h);
                }
                return hex.toString();
            } catch (Exception e) {
                return "";
            }
        }

        @JavascriptInterface
        public void request(final String reqId, final String urlStr, final String method, final String headersJson, final String body) {
            new Thread(() -> {
                int status = 0;
                String respText = "";
                HttpURLConnection conn = null;
                try {
                    URL url = new URL(urlStr);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod(method);
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(15000);

                    if (headersJson != null && !headersJson.isEmpty()) {
                        JSONObject hdrs = new JSONObject(headersJson);
                        Iterator<String> keys = hdrs.keys();
                        while (keys.hasNext()) {
                            String k = keys.next();
                            conn.setRequestProperty(k, hdrs.getString(k));
                        }
                    }

                    if ("POST".equalsIgnoreCase(method) && body != null) {
                        conn.setDoOutput(true);
                        try (OutputStream os = conn.getOutputStream()) {
                            os.write(body.getBytes(StandardCharsets.UTF_8));
                        }
                    }

                    status = conn.getResponseCode();
                    InputStream is = (status >= 200 && status < 400) ? conn.getInputStream() : conn.getErrorStream();
                    if (is != null) {
                        BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = br.readLine()) != null) {
                            sb.append(line);
                        }
                        br.close();
                        respText = sb.toString();
                    }
                } catch (Exception e) {
                    status = -1;
                    respText = "{\"retCode\":-1,\"retMsg\":" + JSONObject.quote(e.getMessage() != null ? e.getMessage() : "Network error") + "}";
                } finally {
                    if (conn != null) conn.disconnect();
                }

                final int finalStatus = status;
                final String finalResp = respText;
                webView.post(() -> webView.evaluateJavascript(
                        "if(window.__onAndroidHttpResponse) window.__onAndroidHttpResponse("
                                + JSONObject.quote(reqId) + ","
                                + finalStatus + ","
                                + JSONObject.quote(finalResp) + ");",
                        null
                ));
            }).start();
        }
    }
      }
