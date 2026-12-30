package com.ariful.tracker;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.JsResult;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.webkit.WebViewAssetLoader;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private static final String START = "https://" + HOST + "/assets/www/index.html";
    private static final int PICK_FILE = 1;
    private static final int CREATE_FILE = 2;

    // ওয়েব অ্যাপের blob ডাউনলোড ধরে native-এ পাঠায়; মূল কোড অপরিবর্তিত থাকে
    private static final String DOWNLOAD_HOOK =
        "if(!window.__dlHook){window.__dlHook=true;document.addEventListener('click',function(e){"
        + "var a=e.target.closest&&e.target.closest('a[download]');"
        + "if(!a||a.href.indexOf('blob:')!==0)return;e.preventDefault();"
        + "var n=a.download;fetch(a.href).then(function(r){return r.text()})"
        + ".then(function(t){AndroidFiles.save(n,t)});},true);}";

    // ফোনের Back বাটন: আগে popup বন্ধ, তারপর আগের পাতা
    private static final String BACK_SCRIPT =
        "(function(){var m=document.querySelector('.ttt-modal:not([hidden])');"
        + "if(m){m.querySelector('.ttt-btn-ghost').click();return true;}"
        + "var v=document.querySelector('.ttt-view.ttt-active').id;"
        + "if(v==='ttt-view-detail'){document.getElementById('ttt-back-btn').click();return true;}"
        + "if(v==='ttt-view-admin'){var p=document.getElementById('ttt-admin-task-page');"
        + "document.getElementById(p.hidden?'ttt-admin-back':'ttt-admin-task-back').click();return true;}"
        + "return false;})()";

    WebView web;
    private ValueCallback<Uri[]> fileCallback;
    private String pendingContent;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FrameLayout root = new FrameLayout(this);
        web = new WebView(this);
        web.setBackgroundColor(getColor(R.color.bg));
        root.addView(web);
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((View v, WindowInsets insets) -> {
                android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            });
        }

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);

        final WebViewAssetLoader assets = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web.addJavascriptInterface(new Files(), "AndroidFiles");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri url = request.getUrl();
                if ("fonts.googleapis.com".equals(url.getHost())) return font("gfonts/fonts.css", "text/css");
                if ("fonts.gstatic.com".equals(url.getHost())) return font("gfonts" + url.getPath(), "font/woff2");
                return assets.shouldInterceptRequest(url);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !HOST.equals(request.getUrl().getHost());
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                view.evaluateJavascript(DOWNLOAD_HOOK, null);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setPositiveButton(android.R.string.ok, (d, w) -> result.confirm())
                        .setNegativeButton(android.R.string.cancel, (d, w) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                // কিছু ফোনে .json ফাইল ঝাপসা থাকে, তাই সব ফাইল দেখানো হয়; অ্যাপ নিজেই যাচাই করে
                Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                try {
                    startActivityForResult(pick, PICK_FILE);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });
        web.loadUrl(START);
    }

    private WebResourceResponse font(String path, String type) {
        try {
            WebResourceResponse r = new WebResourceResponse(type, "UTF-8", getAssets().open(path));
            r.setResponseHeaders(Collections.singletonMap("Access-Control-Allow-Origin", "*"));
            return r;
        } catch (IOException e) {
            return null;
        }
    }

    private class Files {
        @JavascriptInterface
        public void save(String name, String content) {
            runOnUiThread(() -> saveFile(name, content));
        }
    }

    private void saveFile(String name, String content) {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, name);
            values.put(MediaStore.Downloads.MIME_TYPE, "application/json");
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            ContentResolver resolver = getContentResolver();
            write(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values), content);
        } else {
            pendingContent = content;
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/json")
                    .putExtra(Intent.EXTRA_TITLE, name), CREATE_FILE);
        }
    }

    private void write(Uri uri, String content) {
        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
            Toast.makeText(this, "Backup সেভ হয়েছে", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Backup সেভ হয়নি", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        Uri uri = result == RESULT_OK && data != null ? data.getData() : null;
        if (request == PICK_FILE && fileCallback != null) {
            fileCallback.onReceiveValue(uri == null ? null : new Uri[]{uri});
            fileCallback = null;
        } else if (request == CREATE_FILE) {
            if (uri != null && pendingContent != null) write(uri, pendingContent);
            pendingContent = null;
        }
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript(BACK_SCRIPT, handled -> {
            if (!"true".equals(handled)) finish();
        });
    }
}
