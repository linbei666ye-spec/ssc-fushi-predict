
package com.speedy10.app;

import android.Manifest;
import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.view.ViewGroup;

import org.json.JSONObject;

import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {

    private WebView webView;

    private static final int NOTIFICATION_REQUEST_CODE = 1001;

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

        // Android 13及以上申请通知权限。
        requestNotificationPermission();

        // 安排每15分钟一次的后台补漏任务。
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

        // 创建网页窗口。
        webView = new WebView(this);

        webView.setLayoutParams(new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);

        webView.addJavascriptInterface(
            new AndroidBridge(),
            "AndroidBridge"
        );

        webView.setWebViewClient(new WebViewClient());

        setContentView(webView);

        webView.loadUrl(
            "https://linbei666ye-spec.github.io/ssc-fushi-predict/"
        );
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
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
