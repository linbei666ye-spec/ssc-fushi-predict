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

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PredictionService extends Service {

    private static final String TAG = "PredictionService";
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
            if (!running) return;

            if (executor != null &&
                    !executor.isShutdown() &&
                    !checking) {

                checking = true;

                try {
                    executor.execute(() -> {
                        try {
                            checkPrediction();
                        } catch (Exception e) {
                            Log.e(TAG, "后台检查异常", e);
                            updateNotification(
                                    "后台检查失败：" + errorMessage(e)
                            );
                        } finally {
                            checking = false;
                        }
                    });
                } catch (Exception e) {
                    checking = false;
                    updateNotification(
                            "后台任务启动失败：" + errorMessage(e)
                    );
                }
            }

            if (running) {
                handler.postDelayed(this, CHECK_INTERVAL);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();

        createNotificationChannel();

        executor = Executors.newSingleThreadExecutor();

        startServiceNotification();

        Log.d(TAG, "后台预测服务已创建");
    }

    @Override
    public int onStartCommand(
            Intent intent,
            int flags,
            int startId) {

        if (!running) {
            running = true;

            updateNotification(
                    "后台监控运行中，正在进行首次检查"
            );

            handler.post(checkRunnable);
        }

        return START_STICKY;
    }

    private void checkPrediction() {

        Log.d(TAG, "开始执行后台预测检查");

        String result;

        try {
            result = PredictionEngine.runWithResult(this);
        } catch (Exception e) {
            Log.e(TAG, "预测引擎调用异常", e);
            result = "失败：" + errorMessage(e);
        }

        if (result == null || result.trim().isEmpty()) {
            result = "失败：预测引擎没有返回执行结果";
        }

        SharedPreferences prefs =
                getSharedPreferences("speedy10_data", MODE_PRIVATE);

        if (result.startsWith("成功：")) {

            String issue = prefs.getString("last_issue", "");
            String numbers = prefs.getString("last_numbers", "");
            String nextIssue = prefs.getString("next_issue", "");

            String checkTime = new java.text.SimpleDateFormat(
                    "HH:mm:ss",
                    java.util.Locale.getDefault()
            ).format(new java.util.Date());

            String message =
                    "检查成功｜" + checkTime +
                    "\n最新开奖：第" + issue + "期" +
                    "\n开奖号码：" + formatNumbers(numbers) +
                    "\n预测目标：第" + nextIssue + "期" +
                    "\n" + result.substring(3);

            prefs.edit()
                    .putString("service_last_seen_issue", issue)
                    .putString(
                            "service_last_check_time",
                            String.valueOf(System.currentTimeMillis())
                    )
                    .putString("service_last_result", message)
                    .apply();

            updateNotification(message);

            Log.i(TAG, message);

        } else {

            String oldIssue = prefs.getString("last_issue", "");
            String oldNumbers = prefs.getString("last_numbers", "");

            String message =
                    "后台检查失败\n" + result +
                    (oldIssue.isEmpty()
                            ? ""
                            : "\n上次成功开奖：第" +
                              oldIssue + "期 " +
                              formatNumbers(oldNumbers));

            prefs.edit()
                    .putString(
                            "service_last_check_time",
                            String.valueOf(System.currentTimeMillis())
                    )
                    .putString("service_last_result", message)
                    .apply();

            updateNotification(message);

            Log.e(TAG, message);
        }
    }

    private String formatNumbers(String value) {
        if (value == null || value.trim().isEmpty()) {
            return "暂时没有号码";
        }

        String[] parts = value.trim().split("[,，\\s-]+");

        if (parts.length == 5) {
            return String.join("-", parts);
        }

        return value;
    }

    private String errorMessage(Exception e) {
        String message = e.getMessage();

        if (message == null || message.trim().isEmpty()) {
            return e.getClass().getSimpleName();
        }

        return message;
    }

    private void startServiceNotification() {
        Notification notification =
                buildNotification("后台监控运行中，等待首次检查");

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

    private void updateNotification(String message) {
        NotificationManager manager =
                getSystemService(NotificationManager.class);

        if (manager == null) return;

        manager.notify(
                NOTIFICATION_ID,
                buildNotification(message)
        );
    }

    private Notification buildNotification(String message) {
        Notification.Builder builder;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }

        builder.setContentTitle("极速复式预测Pro")
                .setContentText(message)
                .setStyle(
                        new Notification.BigTextStyle().bigText(message)
                )
                .setSmallIcon(android.R.drawable.ic_popup_sync)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(true)
                .setWhen(System.currentTimeMillis());

        return builder.build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            NotificationChannel channel =
                    new NotificationChannel(
                            CHANNEL_ID,
                            "后台预测监控",
                            NotificationManager.IMPORTANCE_LOW
                    );

            channel.setDescription(
                    "显示最新开奖结果和后台预测执行情况"
            );

            NotificationManager manager =
                    getSystemService(NotificationManager.class);

            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    @Override
    public void onTimeout(
            int startId,
            int foregroundServiceType) {

        Log.w(TAG, "系统限制了后台服务运行时间");

        updateNotification(
                "后台服务达到系统运行时间限制，请重新打开APP"
        );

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

        Log.w(TAG, "后台预测服务已停止");

        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}