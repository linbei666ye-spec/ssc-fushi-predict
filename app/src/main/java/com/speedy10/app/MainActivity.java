
package com.speedy10.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {

    private static final String TAG = "MainActivity";

    private WebView webView;
    private LinearLayout errorLayout;
    private TextView errorText;

    private static final int NOTIFICATION_REQUEST_CODE = 1001;

    private static final String PAGE_URL =
        "https://linbei666ye-spec.github.io/ssc-fushi-predict/";

    // Android 与网页之间的数据桥接
    public class AndroidBridge {

        @JavascriptInterface
        public String getBridgeStatus() {
            return "CONNECTED";
        }

        @JavascriptInterface
        public String ping() {
            return "ANDROID_BRIDGE_OK";
        }

        @JavascriptInterface
        public String getBackgroundData() {

            try {
                SharedPreferences prefs =
                    getSharedPreferences(
                        "speedy10_data",
                        MODE_PRIVATE
                    );

                String drawsText =
                    prefs.getString("draws", "[]");

                String recordsText =
                    prefs.getString("records", "[]");

                JSONArray draws =
                    new JSONArray(drawsText);

                JSONArray records =
                    new JSONArray(recordsText);

                int v4Count = 0;

                for (int i = 0; i < records.length(); i++) {

                    JSONObject record =
                        records.optJSONObject(i);

                    if (record == null) {
                        continue;
                    }

                    JSONObject systemsV4 =
                        record.optJSONObject("systemsV4");

                    if (systemsV4 != null) {
                        v4Count++;
                    }
                }

                JSONObject data = new JSONObject();

                data.put("bridge_connected", true);
                data.put("bridge_status", "CONNECTED");

                data.put("draws", draws);
                data.put("records", records);

                data.put("draws_count", draws.length());
                data.put("records_count", records.length());
                data.put("v4_records_count", v4Count);

                data.put(
                    "last_issue",
                    prefs.getString("last_issue", "")
                );

                data.put(
                    "last_numbers",
                    prefs.getString("last_numbers", "")
                );

                data.put(
                    "next_issue",
                    prefs.getString("next_issue", "")
                );

                data.put(
                    "last_update",
                    prefs.getLong("last_update", 0)
                );

                data.put(
                    "service_last_result",
                    prefs.getString("service_last_result", "")
                );

                data.put(
                    "worker_last_result",
                    prefs.getString("worker_last_result", "")
                );

                Log.i(
                    TAG,
                    "后台数据读取成功：记录 "
                    + records.length()
                    + " 条，V4 "
                    + v4Count
                    + " 条"
                );

                return data.toString();

            } catch (Exception e) {

                Log.e(
                    TAG,
                    "读取后台数据失败",
                    e
                );

                try {
                    JSONObject error = new JSONObject();

                    error.put("bridge_connected", true);
                    error.put("bridge_status", "ERROR");
                    error.put("error", e.toString());

                    return error.toString();

                } catch (Exception ignored) {
                    return "{}";
                }
            }
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        requestNotificationPermission();

        scheduleBackgroundWork();

        startPredictionService();

        createErrorLayout();
        createWebView();

        setContentView(webView);

        webView.loadUrl(PAGE_URL);
    }

    // 启动后台预测服务
    private void startPredictionService() {

        Intent serviceIntent =
            new Intent(this, PredictionService.class);

        try {

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent);
            } else {
                startService(serviceIntent);
            }

        } catch (Exception e) {

            Log.e(
                TAG,
                "启动后台服务失败",
                e
            );
        }
    }

    // WorkManager 定时任务
    private void scheduleBackgroundWork() {

        Constraints constraints =
            new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();

        PeriodicWorkRequest workRequest =
            new PeriodicWorkRequest.Builder(
                PredictionWorker.class,
                15,
                TimeUnit.MINUTES
            )
            .setConstraints(constraints)
            .build();

        WorkManager.getInstance(getApplicationContext())
            .enqueueUniquePeriodicWork(
                "speedy10_background_check",
                ExistingPeriodicWorkPolicy.UPDATE,
                workRequest
            );
    }

    // 创建 WebView
    private void createWebView() {

        webView = new WebView(this);

        webView.setLayoutParams(
            new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        );

        WebSettings settings = webView.getSettings();

        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setLoadsImagesAutomatically(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);

        // 注册 Android 数据接口
        webView.addJavascriptInterface(
            new AndroidBridge(),
            "AndroidBridge"
        );

        webView.setWebChromeClient(
            new WebChromeClient()
        );

        webView.setWebViewClient(new WebViewClient() {

            @Override
            public void onPageStarted(
                WebView view,
                String url,
                android.graphics.Bitmap favicon
            ) {

                errorLayout.setVisibility(View.GONE);
                webView.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(
                WebView view,
                String url
            ) {

                errorLayout.setVisibility(View.GONE);
                webView.setVisibility(View.VISIBLE);

                // 检查 Android 桥接接口是否可以调用
                view.evaluateJavascript(
                    "(function(){"
                    + "if(window.AndroidBridge"
                    + "&&typeof window.AndroidBridge.getBackgroundData==='function'){"
                    + "return window.AndroidBridge.ping();"
                    + "}return 'BRIDGE_NOT_FOUND';"
                    + "})()",
                    value -> Log.i(
                        TAG,
                        "网页桥接检查结果：" + value
                    )
                );
            }

            @Override
            public void onReceivedError(
                WebView view,
                WebResourceRequest request,
                WebResourceError error
            ) {

                if (request.isForMainFrame()) {

                    showError(
                        "网页加载失败："
                        + error.getDescription()
                        + "\n错误代码："
                        + error.getErrorCode()
                    );
                }
            }
        });
    }

    // 错误页面
    private void createErrorLayout() {

        errorLayout = new LinearLayout(this);
        errorLayout.setOrientation(LinearLayout.VERTICAL);
        errorLayout.setGravity(Gravity.CENTER);
        errorLayout.setPadding(40, 40, 40, 40);
        errorLayout.setBackgroundColor(Color.WHITE);

        errorText = new TextView(this);
        errorText.setTextColor(Color.BLACK);
        errorText.setTextSize(16);
        errorText.setGravity(Gravity.CENTER);
        errorText.setText("网页加载失败");

        Button retryButton = new Button(this);
        retryButton.setText("重新加载");

        retryButton.setOnClickListener(v -> {

            errorLayout.setVisibility(View.GONE);
            webView.setVisibility(View.VISIBLE);

            webView.clearCache(true);
            webView.loadUrl(PAGE_URL);
        });

        errorLayout.addView(errorText);
        errorLayout.addView(retryButton);
    }

    private void showError(String message) {

        errorText.setText(message);
        webView.setVisibility(View.GONE);

        if (errorLayout.getParent() == null) {
            setContentView(errorLayout);
        } else {
            errorLayout.setVisibility(View.VISIBLE);
        }
    }

    // 通知权限
    private void requestNotificationPermission() {

        if (Build.VERSION.SDK_INT >= 33) {

            if (checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED) {

                requestPermissions(
                    new String[]{
                        Manifest.permission.POST_NOTIFICATIONS
                    },
                    NOTIFICATION_REQUEST_CODE
                );
            }
        }
    }

    @Override
    public void onBackPressed() {

        if (webView != null
            && webView.getVisibility() == View.VISIBLE
            && webView.canGoBack()) {

            webView.goBack();

        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {

        if (webView != null) {
            webView.destroy();
            webView = null;
        }

        super.onDestroy();
    }
}
