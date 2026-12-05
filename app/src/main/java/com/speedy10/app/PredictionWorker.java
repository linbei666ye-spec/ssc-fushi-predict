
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
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.json.JSONArray;
import org.json.JSONObject;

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

        String oldIssue = prefs.getString("last_issue", "");

        prefs.edit()
                .putInt(
                        "worker_run_count",
                        prefs.getInt("worker_run_count", 0) + 1
                )
                .putLong("worker_last_run", System.currentTimeMillis())
                .putString("worker_status", "正在运行")
                .putString("worker_last_error", "")
                .commit();

        try {

            // 运行预测引擎
            String result = PredictionEngine.runWithResult(context);

            // 保存引擎原始结果，方便排查问题
            prefs.edit()
                    .putString(
                            "worker_engine_result",
                            result == null ? "预测引擎没有返回结果" : result
                    )
                    .commit();

            if (result == null || !result.startsWith("成功：")) {
                saveFailure(
                        prefs,
                        result == null
                                ? "预测引擎没有返回结果"
                                : "预测引擎执行失败：" + result
                );
                return Result.retry();
            }

            // 读取最新开奖期号和下一期目标期号
            String newIssue = prefs.getString("last_issue", "");
            String targetIssue = prefs.getString("next_issue", "");

            if (newIssue.isEmpty()) {
                saveFailure(prefs, "后台没有读取到最新开奖期号");
                return Result.retry();
            }

            if (targetIssue.isEmpty()) {
                saveFailure(prefs, "后台没有读取到下一期目标期号");
                return Result.retry();
            }

            // 查找下一期预测记录
            JSONObject record = findRecord(prefs, targetIssue);

            if (record == null) {
                saveFailure(
                        prefs,
                        "没有找到目标期预测记录：" + targetIssue
                );
                return Result.retry();
            }

            // 检查V4和V5数据
            JSONObject systemsV4 =
                    record.optJSONObject("systemsV4");

            JSONObject systemsV5 =
                    record.optJSONObject("systemsV5");

            boolean v4Complete = isComplete(systemsV4);
            boolean v5Complete = isComplete(systemsV5);

            String model = record.optString("v5Model", "");

            if (!v4Complete) {
                saveFailure(
                        prefs,
                        "V4.0三组预测数据不完整，目标期：" + targetIssue
                );
                return Result.retry();
            }

            if (!v5Complete) {
                saveFailure(
                        prefs,
                        "V5.0三组预测数据不完整，目标期：" + targetIssue
                );
                return Result.retry();
            }

            if (!PredictionEngine.V5_MODEL.equals(model)) {
                saveFailure(
                        prefs,
                        "V5.0算法版本不正确，当前版本：" + model
                );
                return Result.retry();
            }

            // 全部检查通过，保存成功状态
            boolean saved = prefs.edit()
                    .putString("worker_status", "运行成功")
                    .putLong(
                            "worker_last_success",
                            System.currentTimeMillis()
                    )
                    .putString("worker_last_issue", newIssue)
                    .putString("worker_v4_issue", targetIssue)
                    .putString("worker_v4_status", "V4.0数据完整")
                    .putString("worker_v5_issue", targetIssue)
                    .putString(
                            "worker_v5_status",
                            "V5.0贝叶斯高斯数据完整"
                    )
                    .putString("worker_last_error", "")
                    .commit();

            if (!saved) {
                saveFailure(prefs, "保存后台预测成功状态失败");
                return Result.retry();
            }

            // 新开奖期号变化时发送通知
            if (!newIssue.equals(oldIssue)) {

                sendNotification(
                        context,
                        "SSC开奖数据已更新",
                        "最新开奖：" + newIssue +
                                "，下一期预测：" + targetIssue
                );

                prefs.edit()
                        .putString(
                                "worker_notification_issue",
                                newIssue
                        )
                        .putLong(
                                "worker_notification_time",
                                System.currentTimeMillis()
                        )
                        .commit();
            }

            Log.i(
                    TAG,
                    "后台预测成功，开奖期：" + newIssue +
                            "，目标期：" + targetIssue
            );

            return Result.success();

        } catch (Exception e) {

            Log.e(TAG, "后台预测运行异常", e);

            String error = e.getClass().getSimpleName() +
                    "：" + String.valueOf(e.getMessage());

            saveFailure(prefs, error);

            return Result.retry();
        }
    }

    // 查找指定期号的预测记录
    private JSONObject findRecord(
            SharedPreferences prefs,
            String issue
    ) {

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

    // 检查三组数据是否完整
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

    // 保存失败原因
    private void saveFailure(
            SharedPreferences prefs,
            String error
    ) {

        prefs.edit()
                .putString("worker_status", "运行失败")
                .putString("worker_last_error", error)
                .putLong(
                        "worker_last_error_time",
                        System.currentTimeMillis()
                )
                .putString("worker_v4_status", "检查失败")
                .putString("worker_v5_status", "检查失败")
                .commit();

        Log.e(TAG, "后台任务失败：" + error);
    }

    // 发送开奖通知
    private void sendNotification(
            Context context,
            String title,
            String message
    ) {

        try {

            if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED) {

                Log.w(TAG, "没有通知权限，跳过通知");
                return;
            }

            NotificationManager manager =
                    (NotificationManager) context.getSystemService(
                            Context.NOTIFICATION_SERVICE
                    );

            if (manager == null) {
                return;
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

                NotificationChannel channel =
                        new NotificationChannel(
                                CHANNEL_ID,
                                "SSC开奖和预测通知",
                                NotificationManager.IMPORTANCE_DEFAULT
                        );

                channel.setDescription("SSC后台开奖数据更新通知");

                manager.createNotificationChannel(channel);
            }

            int icon = context.getApplicationInfo().icon;

            if (icon == 0) {
                icon = android.R.drawable.ic_dialog_info;
            }

            Notification notification =
                    new NotificationCompat.Builder(context, CHANNEL_ID)
                            .setSmallIcon(icon)
                            .setContentTitle(title)
                            .setContentText(message)
                            .setStyle(
                                    new NotificationCompat.BigTextStyle()
                                            .bigText(message)
                            )
                            .setPriority(
                                    NotificationCompat.PRIORITY_DEFAULT
                            )
                            .setAutoCancel(true)
                            .build();

            manager.notify(NOTIFICATION_ID, notification);

        } catch (Exception e) {

            Log.e(TAG, "发送通知失败", e);
        }
    }
}
