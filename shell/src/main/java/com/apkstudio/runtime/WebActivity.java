package com.apkstudio.runtime;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.IOException;
import java.net.URLConnection;
import java.util.Objects;

public final class WebActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private WebView web;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !isLocal(request);
            }

            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String path = request.getUrl().getPath();
                if (isLocal(request) && path != null && path.length() > 1 && !java.util.Arrays.asList(path.split("/")).contains("..")) {
                    try {
                        String mime = URLConnection.guessContentTypeFromName(path);
                        if (path.endsWith(".js") || path.endsWith(".mjs")) mime = "application/javascript";
                        if (path.endsWith(".css")) mime = "text/css";
                        if (path.endsWith(".svg")) mime = "image/svg+xml";
                        if (path.endsWith(".wasm")) mime = "application/wasm";
                        return new WebResourceResponse(mime != null ? mime : "application/octet-stream",
                            null, getAssets().open("site" + path));
                    } catch (IOException ignored) {
                        // Return an HTTP error for missing local resources.
                    }
                }
                return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", null, null);
            }

            private boolean isLocal(WebResourceRequest request) {
                return Objects.equals("https", request.getUrl().getScheme())
                    && Objects.equals(HOST, request.getUrl().getHost());
            }
        });
        setContentView(web);
        try (java.io.InputStream input = getAssets().open("start-url")) {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            for (int count; (count = input.read(buffer)) != -1; ) bytes.write(buffer, 0, count);
            web.loadUrl("https://" + HOST + "/" + bytes.toString("UTF-8"));
        } catch (IOException e) {
            web.loadData("Missing project start page.", "text/plain", "UTF-8");
        }
    }

    @Override protected void onDestroy() {
        web.destroy();
        super.onDestroy();
    }
}
