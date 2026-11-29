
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

public class PredictionWorker extends Worker {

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
        try {
            Context context = getApplicationContext();

            SharedPreferences prefs = context.getSharedPreferences(
                "speedy10_data",
                Context.MODE_PRIVATE
            );

            // 运行前记录上一次开奖期号。
            String oldIssue = prefs.getString("last_issue", "");

            // 执行后台预测和自动结算。
            boolean success = PredictionEngine.run(context);

            if (!success) {
                Log.e("Speedy10", "后台预测失败");
                return Result.retry();
            }

            // 运行后读取最新开奖期号。
            String newIssue = prefs.getString("last_issue", "");

            Log.i("Speedy10",
                "后台预测成功，当前开奖期：" + newIssue);

            // 只有期号发生变化，且不是首次运行，才发送通知。
            if (!oldIssue.isEmpty()
                && !newIssue.isEmpty()
                && !oldIssue.equals(newIssue)) {

                sendNotification(context, newIssue);
            }

            return Result.success();

        } catch (Exception e) {
            Log.e("Speedy10", "后台执行异常", e);
            return Result.retry();
        }
    }

    private void sendNotification(Context context, String issue) {

        // Android 13及以上检查通知权限。
        if (Build.VERSION.SDK_INT >= 33) {
            if (context.checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED) {
                Log.w("Speedy10", "通知权限未开启");
                return;
            }
        }

        NotificationManager manager =
            (NotificationManager) context.getSystemService(
                Context.NOTIFICATION_SERVICE
            );

        if (manager == null) return;

        // Android 8及以上必须创建通知频道。
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel =
                new NotificationChannel(
                    CHANNEL_ID,
                    "极速开奖提醒",
                    NotificationManager.IMPORTANCE_HIGH
                );

            channel.setDescription("新一期开奖和后台预测提醒");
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
            .setStyle(new Notification.BigTextStyle()
                .bigText("检测到新一期开奖，期号：" + issue
                    + "。后台预测和结算已执行。"))
            .setAutoCancel(true)
            .setWhen(System.currentTimeMillis())
            .build();

        manager.notify(NOTIFICATION_ID, notification);

        Log.i("Speedy10", "新开奖通知已发送：" + issue);
    }
}
