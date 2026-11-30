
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

import org.json.JSONArray;
import org.json.JSONObject;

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

        int runCount = prefs.getInt("worker_run_count", 0) + 1;

        prefs.edit()
            .putInt("worker_run_count", runCount)
            .putString("worker_last_run", runTime)
            .putString("worker_status", "运行中")
            .putString("worker_last_error", "")
            .commit();

        try {

            // 记录执行前的开奖期号
            String oldIssue = prefs.getString("last_issue", "");

            // 调用统一预测引擎
            // 引擎内部已经加入同步锁
            String engineResult =
                PredictionEngine.runWithResult(context);

            prefs.edit()
                .putString("worker_engine_result", engineResult)
                .commit();

            // 检查引擎是否执行成功
            if (engineResult == null ||
                !engineResult.startsWith("成功：")) {

                String error = "预测引擎失败：" + engineResult;

                saveFailure(prefs, error);

                Log.e(TAG, error);

                return Result.retry();
            }

            // 重新读取最新保存的数据
            String newIssue = prefs.getString("last_issue", "");
            String targetIssue = prefs.getString("next_issue", "");

            if (newIssue.isEmpty() || targetIssue.isEmpty()) {

                String error = "开奖期号或目标期号为空";

                saveFailure(prefs, error);

                return Result.retry();
            }

            // 查找目标期记录
            JSONObject v4Record = findRecord(
                prefs, targetIssue
            );

            // 检查V4.0是否真正完整
            if (v4Record == null ||
                !isCompleteV4(
                    v4Record.optJSONObject("systemsV4"))) {

                String error =
                    "引擎运行成功，但目标期 " + targetIssue
                    + " 没有完整的V4.0预测数据";

                saveFailure(prefs, error);

                Log.e(TAG, error);

                return Result.retry();
            }

            // 保存成功状态
            String successTime = getCurrentTime();

            prefs.edit()
                .putString("worker_status", "运行成功")
                .putString("worker_last_success", successTime)
                .putString("worker_last_issue", newIssue)
                .putString("worker_v4_issue", targetIssue)
                .putString("worker_v4_status", "V4.0数据完整")
                .putString("worker_last_error", "")
                .commit();

            Log.i(TAG, "后台预测成功：" + engineResult);
            Log.i(TAG, "V4.0目标期：" + targetIssue);

            // 检测是否出现新一期开奖
            if (!oldIssue.isEmpty()
                && !newIssue.isEmpty()
                && !oldIssue.equals(newIssue)) {

                boolean notified = sendNotification(
                    context, newIssue
                );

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

    // ---------------- 查找指定期号记录 ----------------

    private JSONObject findRecord(
        SharedPreferences prefs,
        String issue
    ) throws Exception {

        if (issue == null || issue.isEmpty()) {
            return null;
        }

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

        return null;
    }

    // ---------------- V4.0完整性检查 ----------------

    private boolean isCompleteV4(JSONObject systems) {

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

            // 每个系统必须有三个位置
            for (int p = 0; p < 3; p++) {

                JSONArray selected = positions.optJSONArray(p);

                // 每个位置必须有七个号码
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

                    // 检查号码不能重复
                    if (seen[number]) return false;

                    seen[number] = true;
                }
            }
        }

        return true;
    }

    // ---------------- 保存失败状态 ----------------

    private void saveFailure(
        SharedPreferences prefs,
        String error
    ) {

        prefs.edit()
            .putString("worker_status", "执行失败")
            .putString("worker_last_error", error)
            .putString("worker_failure_time", getCurrentTime())
            .putString("worker_v4_status", "V4.0检查未通过")
            .commit();
    }

    // ---------------- 当前时间 ----------------

    private String getCurrentTime() {

        return new SimpleDateFormat(
            "yyyy-MM-dd HH:mm:ss",
            Locale.getDefault()
        ).format(new Date());
    }

    // ---------------- 发送开奖通知 ----------------

    private boolean sendNotification(
        Context context,
        String issue
    ) {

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

        if (manager == null) return false;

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

            builder = new Notification.Builder(
                context, CHANNEL_ID
            );

        } else {

            builder = new Notification.Builder(context);
        }

        Notification notification = builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("极速复式预测 Pro")
            .setContentText(
                "检测到新一期开奖，期号：" + issue
            )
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

            return true;

        } catch (Exception e) {

            Log.e(TAG, "发送通知失败", e);

            return false;
        }
    }
}
