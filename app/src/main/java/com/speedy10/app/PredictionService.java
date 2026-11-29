
package com.speedy10.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PredictionService extends Service {

    private static final String TAG = "PredictionService";

    private static final String CURRENT_URL =
            "https://speedy10-proxy.lin-bei666ye.workers.dev/api?type=current";

    private static final String CHANNEL_ID = "speedy10_service_channel";
    private static final int NOTIFICATION_ID = 1001;

    private static final long CHECK_INTERVAL = 10_000;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private ExecutorService executor;

    private volatile boolean running = false;
    private volatile boolean checking = false;

    private final Runnable checkRunnable = new Runnable() {
        @Override
        public void run() {
            if (!running) {
                return;
            }

            if (executor != null && !executor.isShutdown() && !checking) {
                checking = true;

                executor.execute(() -> {
                    try {
                        checkLatestDraw();
                    } finally {
                        checking = false;
                    }
                });
            }

            handler.postDelayed(this, CHECK_INTERVAL);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();

        createNotificationChannel();

        executor = Executors.newSingleThreadExecutor();

        startServiceNotification();

        Log.d(TAG, "预测后台服务已启动");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {

        if (!running) {
            running = true;
            handler.post(checkRunnable);
        }

        return START_STICKY;
    }

    private void startServiceNotification() {

        Notification notification;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notification = new Notification.Builder(this, CHANNEL_ID)
                    .setContentTitle("极速复式预测Pro")
                    .setContentText("后台监控运行中，正在检查预测记录")
                    .setSmallIcon(android.R.drawable.ic_popup_sync)
                    .setOngoing(true)
                    .build();
        } else {
            notification = new Notification.Builder(this)
                    .setContentTitle("极速复式预测Pro")
                    .setContentText("后台监控运行中")
                    .setSmallIcon(android.R.drawable.ic_popup_sync)
                    .setOngoing(true)
                    .build();
        }

        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            );
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void createNotificationChannel() {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "后台预测监控",
                    NotificationManager.IMPORTANCE_LOW
            );

            channel.setDescription("极速复式预测Pro后台开奖监控");

            NotificationManager manager =
                    getSystemService(NotificationManager.class);

            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private void checkLatestDraw() {

        HttpURLConnection connection = null;

        try {
            URL url = new URL(CURRENT_URL);

            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            connection.setUseCaches(false);

            int responseCode = connection.getResponseCode();

            if (responseCode != HttpURLConnection.HTTP_OK) {
                Log.e(TAG, "开奖接口请求失败：" + responseCode);
                return;
            }

            InputStream inputStream = connection.getInputStream();

            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(inputStream, "UTF-8")
            );

            StringBuilder result = new StringBuilder();
            String line;

            while ((line = reader.readLine()) != null) {
                result.append(line);
            }

            reader.close();
            inputStream.close();

            JSONObject root = new JSONObject(result.toString());

            JSONObject data = root
                    .getJSONObject("result")
                    .getJSONObject("data");

            String currentIssue = data.optString("preDrawIssue", "");

            if (currentIssue.isEmpty()) {
                Log.e(TAG, "没有读取到最新期号");
                return;
            }

            SharedPreferences preferences =
                    getSharedPreferences("speedy10_data", MODE_PRIVATE);

            String savedIssue =
                    preferences.getString("service_last_seen_issue", "");

            Log.d(TAG, "当前开奖期号：" + currentIssue);
            Log.d(TAG, "上次处理期号：" + savedIssue);

            // 每次检查都运行引擎。
            // 引擎内部会判断目标期是否已经存在，避免重复创建。
            Log.d(TAG, "开始检查并更新预测记录");

            boolean success = PredictionEngine.run(this);

            if (success) {

                preferences.edit()
                        .putString("service_last_seen_issue", currentIssue)
                        .putString("service_last_check_time",
                                String.valueOf(System.currentTimeMillis()))
                        .apply();

                Log.d(TAG, "预测记录检查完成，当前开奖：" + currentIssue);

            } else {
                Log.e(TAG, "预测引擎执行失败，稍后重新检查");
            }

        } catch (Exception e) {
            Log.e(TAG, "后台检查开奖失败：" + e.getMessage(), e);

        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    @Override
    public void onTimeout(int startId, int foregroundServiceType) {
        Log.w(TAG, "系统限制了后台服务运行时间，正在停止服务");

        running = false;
        handler.removeCallbacks(checkRunnable);

        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {

        running = false;

        handler.removeCallbacks(checkRunnable);

        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }

        Log.d(TAG, "后台预测服务已停止");

        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
