
package com.speedy10.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class PredictionWorker extends Worker {

    private static final String TAG = "Speedy10";
    private static final String CHANNEL_ID = "speedy10_draw_channel";
    private static final int NOTIFICATION_ID = 1001;

    public PredictionWorker(
        @NonNull Context context,
        @NonNull WorkerParameters params
    ) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {

        Context context = getApplicationContext();

        SharedPreferences prefs = context.getSharedPreferences(
            "speedy10_data",
            Context.MODE_PRIVATE
        );

        String runTime = getCurrentTime();

        // 后台监控：记录开始执行。
        int runCount = prefs.getInt("worker_run_count", 0) + 1;

        prefs.edit()
            .putInt("worker_run_count", runCount)
            .putString("worker_last_run", runTime)
            .putString("worker_status", "运行中")
            .putString("worker_last_error", "")
            .commit();

        try {

            // 运行前记录开奖期号。
            String oldIssue = prefs.getString("last_issue", "");

            // 执行后台预测和自动结算。
            boolean success = PredictionEngine.run(context);

            if (!success) {

                String error = "预测引擎执行失败，请检查网络或开奖数据接口";

                saveFailure(prefs, error);

                Log.e(TAG, error);

                return Result.retry();
            }

            // 运行后读取最新开奖期号。
            String newIssue = prefs.getString("last_issue", "");

            String successTime = getCurrentTime();

            // 保存后台成功状态。
            prefs.edit()
                .putString("worker_status", "运行成功")
                .putString("worker_last_success", successTime)
                .putString("worker_last_issue", newIssue)
                .putString("worker_last_error", "")
                .commit();

            Log.i(TAG,
                "后台预测成功，当前开奖期：" + newIssue);

            // 检查是否发现新一期开奖。
            if (!oldIssue.isEmpty()
                && !newIssue.isEmpty()
                && !oldIssue.equals(newIssue)) {

                boolean notified = sendNotification(context, newIssue);

                prefs.edit()
                    .putString(
                        "worker_notification_status",
                        notified ? "通知已发送" : "通知未发送"
                    )
                    .putString(
                        "worker_notification_issue",
                        newIssue
                    )
                    .putString(
                        "worker_notification_time",
                        getCurrentTime()
                    )
                    .commit();

            } else {

                prefs.edit()
                    .putString(
                        "worker_notification_status",
                        "本次没有新开奖"
                    )
                    .commit();
            }

            return Result.success();

        } catch (Exception e) {

            String error = e.getMessage();

            if (error == null || error.trim().isEmpty()) {
                error = e.getClass().getSimpleName();
            }

            saveFailure(prefs, error);

            Log.e(TAG, "后台执行异常：" + error, e);

            return Result.retry();
        }
    }

    // 保存后台失败状态。
    private void saveFailure(
        SharedPreferences prefs,
        String error
    ) {

        prefs.edit()
            .putString("worker_status", "执行失败")
            .putString("worker_last_error", error)
            .putString("worker_failure_time", getCurrentTime())
            .commit();
    }

    // 获取当前时间。
    private String getCurrentTime() {

        return new SimpleDateFormat(
            "yyyy-MM-dd HH:mm:ss",
            Locale.getDefault()
        ).format(new Date());
    }

    // 发送新开奖通知。
    private boolean sendNotification(
        Context context,
        String issue
    ) {

        // Android 13及以上检查通知权限。
        if (Build.VERSION.SDK_INT >= 33) {

            if (context.checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED) {

                Log.w(TAG, "通知权限未开启");

                return false;
            }
        }

        NotificationManager manager =
            (NotificationManager) context.getSystemService(
                Context.NOTIFICATION_SERVICE
            );

        if (manager == null) {
            Log.e(TAG, "通知服务不可用");
            return false;
        }

        // Android 8及以上创建通知频道。
        if (Build.VERSION.SDK_INT >= 26) {

            NotificationChannel channel =
                new NotificationChannel(
                    CHANNEL_ID,
                    "极速开奖提醒",
                    NotificationManager.IMPORTANCE_HIGH
                );

            channel.setDescription(
                "新一期开奖和后台预测提醒"
            );

            manager.createNotificationChannel(channel);
        }

        Notification.Builder builder;

        if (Build.VERSION.SDK_INT >= 26) {
            builder = new Notification.Builder(context, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(context);
        }

        Notification notification = builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("极速复式预测 Pro")
            .setContentText("检测到新一期开奖，期号：" + issue)
            .setStyle(
                new Notification.BigTextStyle()
                    .bigText(
                        "检测到新一期开奖，期号：" + issue
                        + "。后台预测和结算已执行。"
                    )
            )
            .setAutoCancel(true)
            .setWhen(System.currentTimeMillis())
            .build();

        try {

            manager.notify(NOTIFICATION_ID, notification);

            Log.i(TAG, "新开奖通知已发送：" + issue);

            return true;

        } catch (Exception e) {

            Log.e(TAG, "发送通知失败", e);

            return false;
        }
    }
}
