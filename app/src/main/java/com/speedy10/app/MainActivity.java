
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

    // Android与网页数据桥接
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

                JSONArray draws = new JSONArray(
                        prefs.getString("draws", "[]")
                );

                JSONArray records = new JSONArray(
                        prefs.getString("records", "[]")
                );

                int v4Count = 0;
                int v5Count = 0;
                int v5CompleteCount = 0;

                for (int i = 0; i < records.length(); i++) {

                    JSONObject record = records.optJSONObject(i);

                    if (record == null) {
                        continue;
                    }

                    JSONObject systemsV4 =
                            record.optJSONObject("systemsV4");

                    JSONObject systemsV5 =
                            record.optJSONObject("systemsV5");

                    if (systemsV4 != null) {
                        v4Count++;
                    }

                    if (systemsV5 != null) {
                        v5Count++;

                        if (isComplete(systemsV5)) {
                            v5CompleteCount++;
                        }
                    }
                }

                JSONObject data = new JSONObject();

                // 桥接状态
                data.put("bridge_connected", true);
                data.put("bridge_status", "CONNECTED");

                // 开奖和预测记录
                data.put("draws", draws);
                data.put("records", records);

                data.put("draws_count", draws.length());
                data.put("records_count", records.length());

                // V4和V5记录数量
                data.put("v4_records_count", v4Count);
                data.put("v5_records_count", v5Count);
                data.put("v5_complete_count", v5CompleteCount);

                // 最新开奖信息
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

                // V5算法版本
                data.put(
                        "v5_model",
                        PredictionEngine.V5_MODEL
                );

                // 前台服务状态
                data.put(
                        "service_last_result",
                        prefs.getString("service_last_result", "")
                );

                data.put(
                        "service_last_seen_issue",
                        prefs.getString("service_last_seen_issue", "")
                );

                data.put(
                        "service_last_check_time",
                        prefs.getString("service_last_check_time", "")
                );

                data.put(
                        "service_v4_status",
                        prefs.getString("service_v4_status", "")
                );

                data.put(
                        "service_v5_status",
                        prefs.getString("service_v5_status", "")
                );

                data.put(
                        "service_v4_issue",
                        prefs.getString("service_v4_issue", "")
                );

                data.put(
                        "service_v5_issue",
                        prefs.getString("service_v5_issue", "")
                );

                // WorkManager后台状态
                data.put(
                        "worker_status",
                        prefs.getString("worker_status", "")
                );

                data.put(
                        "worker_last_run",
                        prefs.getLong("worker_last_run", 0)
                );

                data.put(
                        "worker_last_success",
                        prefs.getLong("worker_last_success", 0)
                );

                data.put(
                        "worker_last_issue",
                        prefs.getString("worker_last_issue", "")
                );

                data.put(
                        "worker_last_error",
                        prefs.getString("worker_last_error", "")
                );

                data.put(
                        "worker_last_error_time",
                        prefs.getLong("worker_last_error_time", 0)
                );

                data.put(
                        "worker_engine_result",
                        prefs.getString("worker_engine_result", "")
                );

                data.put(
                        "worker_v4_status",
                        prefs.getString("worker_v4_status", "")
                );

                data.put(
                        "worker_v4_issue",
                        prefs.getString("worker_v4_issue", "")
                );

                data.put(
                        "worker_v5_status",
                        prefs.getString("worker_v5_status", "")
                );

                data.put(
                        "worker_v5_issue",
                        prefs.getString("worker_v5_issue", "")
                );

                data.put(
                        "worker_notification_issue",
                        prefs.getString("worker_notification_issue", "")
                );

                data.put(
                        "worker_notification_time",
                        prefs.getLong("worker_notification_time", 0)
                );

                data.put(
                        "worker_run_count",
                        prefs.getInt("worker_run_count", 0)
                );

                Log.i(
                        TAG,
                        "后台数据读取成功：开奖 " +
                                draws.length() +
                                " 条，预测 " +
                                records.length() +
                                " 条，V4 " +
                                v4Count +
                                " 条，V5 " +
                                v5Count +
                                " 条，完整V5 " +
                                v5CompleteCount +
                                " 条"
                );

                return data.toString();

            } catch (Exception e) {

                Log.e(TAG, "读取后台数据失败", e);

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

        private boolean isComplete(JSONObject systems) {

            if (systems == null) {
                return false;
            }

            String[] names = {
                    "first",
                    "middle",
                    "last"
            };

            for (String name : names) {

                JSONObject group = systems.optJSONObject(name);

                if (group == null) {
                    return false;
                }

                JSONArray positions = group.optJSONArray("numbers");

                if (positions == null || positions.length() != 3) {
                    return false;
                }

                for (int p = 0; p < 3; p++) {

                    JSONArray selected = positions.optJSONArray(p);

                    if (selected == null || selected.length() != 7) {
                        return false;
                    }

                    boolean[] seen = new boolean[10];

                    for (int i = 0; i < selected.length(); i++) {

                        int number = selected.optInt(i, -1);

                        if (number < 0 || number > 9 ||
                                seen[number]) {
                            return false;
                        }

                        seen[number] = true;
                    }
                }
            }

            return true;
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

            Log.e(TAG, "启动后台服务失败", e);
        }
    }

    // WorkManager定时任务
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

    // 创建WebView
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

        webView.addJavascriptInterface(
                new AndroidBridge(),
                "AndroidBridge"
        );

        webView.setWebChromeClient(new WebChromeClient());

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

                view.evaluateJavascript(
                        "(function(){" +
                                "if(window.AndroidBridge&&" +
                                "typeof window.AndroidBridge.getBackgroundData==='function'){" +
                                "return window.AndroidBridge.ping();" +
                                "}return 'BRIDGE_NOT_FOUND';" +
                                "})()",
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
                            "网页加载失败：" +
                                    error.getDescription() +
                                    "\n错误代码：" +
                                    error.getErrorCode()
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

    // 返回键
    @Override
    public void onBackPressed() {

        if (webView != null &&
                webView.getVisibility() == View.VISIBLE &&
                webView.canGoBack()) {

            webView.goBack();

        } else {

            super.onBackPressed();
        }
    }

    // Activity销毁
    @Override
    protected void onDestroy() {

        if (webView != null) {

            webView.destroy();
            webView = null;
        }

        super.onDestroy();
    }
}
