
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

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class PredictionService extends Service {

    private static final String TAG = "PredictionService";
    private static final String CHANNEL_ID = "speedy10_service_channel";
    private static final int NOTIFICATION_ID = 1001;
    private static final long CHECK_INTERVAL = 10_000;

    private final Handler handler =
            new Handler(Looper.getMainLooper());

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

    // ---------------- 后台预测检查 ----------------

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

            String checkTime = new SimpleDateFormat(
                    "HH:mm:ss",
                    Locale.getDefault()
            ).format(new Date());

            // 检查当前目标期的V4和V5数据
            JSONObject record = findRecord(prefs, nextIssue);

            boolean v4Complete = record != null &&
                    isCompleteSystem(
                            record.optJSONObject("systemsV4")
                    );

            boolean v5Complete = record != null &&
                    isCompleteSystem(
                            record.optJSONObject("systemsV5")
                    );

            String v4Status = v4Complete
                    ? "V4.0数据完整"
                    : "V4.0数据不完整";

            String v5Status = v5Complete
                    ? "V5.0三组数据完整"
                    : "V5.0数据不完整";

            String message =
                    "检查成功｜" + checkTime +
                    "\n最新开奖：第" + issue + "期" +
                    "\n开奖号码：" + formatNumbers(numbers) +
                    "\n预测目标：第" + nextIssue + "期" +
                    "\n" + v4Status +
                    "\n" + v5Status +
                    "\n" + result.substring(3);

            SharedPreferences.Editor editor = prefs.edit();

            editor.putString("service_last_seen_issue", issue)
                    .putString(
                            "service_last_check_time",
                            String.valueOf(System.currentTimeMillis())
                    )
                    .putString("service_last_result", message)
                    .putString("service_v4_status", v4Status)
                    .putString("service_v5_status", v5Status);

            if (v4Complete) {
                editor.putString("service_v4_issue", nextIssue);
            }

            if (v5Complete) {
                editor.putString("service_v5_issue", nextIssue);
            }

            editor.apply();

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

    // ---------------- 查找指定期号记录 ----------------

    private JSONObject findRecord(
            SharedPreferences prefs,
            String issue) {

        if (issue == null || issue.isEmpty()) {
            return null;
        }

        try {

            JSONArray records = new JSONArray(
                    prefs.getString("records", "[]")
            );

            for (int i = 0; i < records.length(); i++) {

                JSONObject record = records.optJSONObject(i);

                if (record != null &&
                        issue.equals(record.optString("issue"))) {

                    return record;
                }
            }

        } catch (Exception e) {

            Log.e(TAG, "读取预测记录失败", e);
        }

        return null;
    }

    // ---------------- V4和V5完整性检查 ----------------

    private boolean isCompleteSystem(JSONObject systems) {

        if (systems == null) return false;

        String[] names = {
                "first", "middle", "last"
        };

        for (String name : names) {

            JSONObject item = systems.optJSONObject(name);

            if (item == null) return false;

            JSONArray positions = item.optJSONArray("numbers");

            if (positions == null ||
                    positions.length() != 3) {
                return false;
            }

            for (int p = 0; p < 3; p++) {

                JSONArray selected = positions.optJSONArray(p);

                if (selected == null ||
                        selected.length() != 7) {
                    return false;
                }

                boolean[] seen = new boolean[10];

                for (int n = 0; n < selected.length(); n++) {

                    int number = selected.optInt(n, -1);

                    if (number < 0 || number > 9) {
                        return false;
                    }

                    if (seen[number]) {
                        return false;
                    }

                    seen[number] = true;
                }
            }
        }

        return true;
    }

    // ---------------- 格式化开奖号码 ----------------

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

    // ---------------- 获取异常信息 ----------------

    private String errorMessage(Exception e) {

        String message = e.getMessage();

        if (message == null || message.trim().isEmpty()) {
            return e.getClass().getSimpleName();
        }

        return message;
    }

    // ---------------- 启动前台通知 ----------------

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

    // ---------------- 更新通知 ----------------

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

    // ---------------- 创建通知频道 ----------------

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

    // ---------------- Android前台服务超时处理 ----------------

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

    // ---------------- 服务销毁 ----------------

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
