
package com.speedy10.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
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

import org.json.JSONObject;

import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {

    private WebView webView;
    private LinearLayout errorLayout;
    private TextView errorText;

    private static final int NOTIFICATION_REQUEST_CODE = 1001;

    private static final String PAGE_URL =
        "https://linbei666ye-spec.github.io/ssc-fushi-predict/";

    public class AndroidBridge {

        @JavascriptInterface
        public String getBackgroundData() {
            try {
                SharedPreferences prefs = getSharedPreferences(
                    "speedy10_data",
                    MODE_PRIVATE
                );

                JSONObject data = new JSONObject();

                data.put("draws", new org.json.JSONArray(
                    prefs.getString("draws", "[]")
                ));

                data.put("records", new org.json.JSONArray(
                    prefs.getString("records", "[]")
                ));

                data.put("last_issue",
                    prefs.getString("last_issue", ""));

                data.put("last_numbers",
                    prefs.getString("last_numbers", ""));

                data.put("next_issue",
                    prefs.getString("next_issue", ""));

                data.put("last_update",
                    prefs.getLong("last_update", 0));

                return data.toString();

            } catch (Exception e) {
                return "{}";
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
            android.util.Log.e(
                "MainActivity",
                "启动后台服务失败",
                e
            );
        }
    }

    // 保留原来的 WorkManager 定时任务
    private void scheduleBackgroundWork() {

        Constraints constraints = new Constraints.Builder()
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

    private void createWebView() {

        webView = new WebView(this);

        webView.setLayoutParams(new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        WebSettings settings = webView.getSettings();

        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setLoadsImagesAutomatically(true);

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
            webView.clearCache(false);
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
