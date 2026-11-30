
package com.speedy10.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URL;
import java.net.HttpURLConnection;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.*;

public class PredictionEngine {

    private static final String CURRENT_URL =
        "https://speedy10-proxy.lin-bei666ye.workers.dev/api?type=current";

    private static final String HISTORY_URL =
        "https://speedy10-proxy.lin-bei666ye.workers.dev/api?type=history";

    private static final String PREFS = "speedy10_data";

    private static final int[][] SYSTEMS = {
        {0, 1, 2},
        {1, 2, 3},
        {2, 3, 4}
    };

    private static final String[] SYSTEM_NAMES = {
        "first", "middle", "last"
    };

    private static final double[] V4_BASE_WEIGHTS = {
        0.10, 0.10, 0.08, 0.12, 0.20,
        0.15, 0.15, 0.05, 0.05
    };

    private PredictionEngine() {}

    public static boolean run(Context context) {
        return runWithResult(context).startsWith("成功：");
    }

    // 同一进程内，Service和Worker不能同时执行预测引擎
    public static synchronized String runWithResult(Context context) {
        try {
            JSONObject current = new JSONObject(request(CURRENT_URL));

            JSONObject data = current.getJSONObject("result")
                .getJSONObject("data");

            String issue = data.optString("preDrawIssue", "");
            String codeText = data.optString("preDrawCode", "");
            String nextIssue = data.optString("drawIssue", "");

            int[] code = parseCode(codeText);

            if (issue.isEmpty() || code == null) {
                throw new Exception("当前开奖数据格式不正确");
            }

            if (nextIssue.isEmpty()) {
                try {
                    nextIssue = String.valueOf(
                        Long.parseLong(issue) + 1
                    );
                } catch (Exception ignored) {}
            }

            if (nextIssue.isEmpty()) {
                throw new Exception("无法确定下一期目标期号");
            }

            SharedPreferences prefs = context.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE
            );

            JSONArray draws = new JSONArray(
                prefs.getString("draws", "[]")
            );

            JSONArray records = new JSONArray(
                prefs.getString("records", "[]")
            );

            try {
                JSONObject history = new JSONObject(request(HISTORY_URL));
                collectHistory(history, draws);
            } catch (Exception e) {
                Log.e("Speedy10", "历史数据读取失败，使用本地数据", e);
            }

            addDraw(draws, issue, code);
            draws = sortDraws(draws);

            settleRecords(records, draws);

            boolean alreadyExists = false;
            boolean v4WasMissing = false;

            for (int i = 0; i < records.length(); i++) {
                JSONObject old = records.optJSONObject(i);

                if (old != null &&
                    nextIssue.equals(old.optString("issue"))) {

                    alreadyExists = true;

                    if (!isCompleteV4(
                        old.optJSONObject("systemsV4"))) {
                        v4WasMissing = true;
                    }

                    break;
                }
            }

            if (!createPrediction(records, draws, nextIssue)) {
                throw new Exception("下一期预测生成失败");
            }

            // 保存开奖和预测记录
            boolean saved = prefs.edit()
                .putString("draws", draws.toString())
                .putString("records", records.toString())
                .putString("last_issue", issue)
                .putString("last_numbers", codeText)
                .putString("next_issue", nextIssue)
                .putLong("last_update", System.currentTimeMillis())
                .commit();

            if (!saved) {
                throw new Exception("后台数据保存失败");
            }

            // 保存后重新读取，确认V4.0确实写入
            JSONObject savedV4Record = findRecord(
                prefs, nextIssue
            );

            if (savedV4Record == null ||
                !isCompleteV4(
                    savedV4Record.optJSONObject("systemsV4"))) {
                throw new Exception(
                    "V4.0保存后检查失败，目标期：" + nextIssue
                );
            }

            StringBuilder numbers = new StringBuilder();

            for (int i = 0; i < code.length; i++) {
                if (i > 0) numbers.append("-");
                numbers.append(code[i]);
            }

            String action;

            if (alreadyExists && v4WasMissing) {
                action = "已补齐原有记录的V4.0";
            } else if (alreadyExists) {
                action = "原有预测记录完整，V4.0检查通过";
            } else {
                action = "已生成V3.0、V4.0和单码预测";
            }

            String message =
                "成功：第" + issue +
                "期，开奖号码 " + numbers +
                "；目标期 " + nextIssue +
                "；" + action +
                "；V4.0完整；记录 " +
                records.length() + "条";

            Log.i("Speedy10", message);
            return message;

        } catch (Exception e) {
            Log.e("Speedy10", "预测引擎运行失败", e);

            String reason = e.getMessage();

            if (reason == null || reason.trim().isEmpty()) {
                reason = e.getClass().getSimpleName();
            }

            return "失败：" + reason;
        }
    }

    // ---------------- 查找记录 ----------------

    private static JSONObject findRecord(
        SharedPreferences prefs,
        String issue
    ) throws Exception {

        if (issue == null || issue.isEmpty()) return null;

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

    // ---------------- 网络读取 ----------------

    private static String request(String address) throws Exception {
        HttpURLConnection connection = null;

        try {
            URL url = new URL(address);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);

            BufferedReader reader = new BufferedReader(
                new InputStreamReader(
                    connection.getInputStream(), "UTF-8"
                )
            );

            StringBuilder result = new StringBuilder();
            String line;

            while ((line = reader.readLine()) != null) {
                result.append(line);
            }

            reader.close();
            return result.toString();

        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    // ---------------- 解析开奖号码 ----------------

    private static int[] parseCode(String value) {
        if (value == null) return null;

        String[] parts = value.split("[,，\\s-]+");
        int[] result = new int[5];

        if (parts.length == 5) {
            try {
                for (int i = 0; i < 5; i++) {
                    result[i] = Integer.parseInt(parts[i]);

                    if (result[i] < 0 || result[i] > 9) {
                        return null;
                    }
                }

                return result;

            } catch (Exception ignored) {}
        }

        String digits = value.replaceAll("[^0-9]", "");

        if (digits.length() != 5) return null;

        for (int i = 0; i < 5; i++) {
            result[i] = digits.charAt(i) - '0';
        }

        return result;
    }

    // ---------------- 历史数据解析 ----------------

    private static void collectHistory(
        JSONObject object, JSONArray draws
    ) {
        if (object == null) return;

        String[] issueKeys = {
            "preDrawIssue", "issue", "drawIssue", "expect",
            "period", "qihao", "issueNo", "drawNo"
        };

        String[] codeKeys = {
            "preDrawCode", "drawCode", "code", "numbers",
            "openCode", "resultCode", "lotteryCode"
        };

        collectObject(object, draws, issueKeys, codeKeys, 0);
    }

    private static void collectObject(
        Object object,
        JSONArray draws,
        String[] issueKeys,
        String[] codeKeys,
        int depth
    ) {
        if (object == null || depth > 12) return;

        try {
            if (object instanceof JSONArray) {
                JSONArray array = (JSONArray) object;

                for (int i = 0; i < array.length(); i++) {
                    collectObject(
                        array.get(i), draws,
                        issueKeys, codeKeys, depth + 1
                    );
                }

                return;
            }

            if (!(object instanceof JSONObject)) return;

            JSONObject item = (JSONObject) object;
            String issue = "";
            String codeText = "";

            for (String key : issueKeys) {
                if (item.has(key)) {
                    issue = item.optString(key, "");
                    if (!issue.isEmpty()) break;
                }
            }

            for (String key : codeKeys) {
                if (item.has(key)) {
                    Object value = item.opt(key);

                    if (value instanceof JSONArray) {
                        JSONArray array = (JSONArray) value;
                        StringBuilder builder = new StringBuilder();

                        for (int i = 0; i < array.length(); i++) {
                            if (i > 0) builder.append(",");
                            builder.append(array.optString(i));
                        }

                        codeText = builder.toString();

                    } else {
                        codeText = String.valueOf(value);
                    }

                    if (parseCode(codeText) != null) break;
                }
            }

            int[] code = parseCode(codeText);

            if (!issue.isEmpty() && code != null) {
                addDraw(draws, issue, code);
            }

            Iterator<String> keys = item.keys();

            while (keys.hasNext()) {
                Object child = item.opt(keys.next());

                if (child instanceof JSONObject ||
                    child instanceof JSONArray) {
                    collectObject(
                        child, draws,
                        issueKeys, codeKeys, depth + 1
                    );
                }
            }

        } catch (Exception e) {
            Log.e("Speedy10", "解析历史数据失败", e);
        }
    }

    // ---------------- 添加开奖 ----------------

    private static void addDraw(
        JSONArray draws, String issue, int[] code
    ) {
        try {
            JSONArray numbers = new JSONArray();

            for (int n : code) numbers.put(n);

            JSONObject item = new JSONObject();
            item.put("issue", issue);
            item.put("code", numbers);

            for (int i = 0; i < draws.length(); i++) {
                JSONObject old = draws.optJSONObject(i);

                if (old != null &&
                    issue.equals(old.optString("issue"))) {
                    draws.put(i, item);
                    return;
                }
            }

            draws.put(item);

        } catch (Exception e) {
            Log.e("Speedy10", "保存开奖失败", e);
        }
    }

    private static JSONArray sortDraws(JSONArray input) {
        List<JSONObject> list = new ArrayList<>();

        for (int i = 0; i < input.length(); i++) {
            JSONObject item = input.optJSONObject(i);
            if (item != null) list.add(item);
        }

        Collections.sort(list, (a, b) -> {
            long x = issueValue(a.optString("issue"));
            long y = issueValue(b.optString("issue"));
            return Long.compare(x, y);
        });

        JSONArray output = new JSONArray();
        int start = Math.max(0, list.size() - 500);

        for (int i = start; i < list.size(); i++) {
            output.put(list.get(i));
        }

        return output;
    }

    private static long issueValue(String issue) {
        try {
            return Long.parseLong(
                issue.replaceAll("[^0-9]", "")
            );
        } catch (Exception e) {
            return 0;
        }
    }

    // ---------------- 开奖数据对象 ----------------

    private static class Draw {
        String issue;
        int[] code;

        Draw(String issue, int[] code) {
            this.issue = issue;
            this.code = code;
        }
    }

    private static List<Draw> readDraws(JSONArray array) {
        List<Draw> list = new ArrayList<>();

        for (int i = 0; i < array.length(); i++) {
            try {
                JSONObject item = array.getJSONObject(i);
                JSONArray numbers = item.getJSONArray("code");

                if (numbers.length() != 5) continue;

                int[] code = new int[5];

                for (int p = 0; p < 5; p++) {
                    code[p] = numbers.getInt(p);

                    if (code[p] < 0 || code[p] > 9) {
                        throw new Exception("号码超出范围");
                    }
                }

                list.add(new Draw(
                    item.optString("issue"), code
                ));

            } catch (Exception ignored) {}
        }

        return list;
    }

    // ---------------- V3.0原算法 ----------------

    private static List<Integer> chooseNumbers(
        List<Draw> data, int position
    ) {
        int start = Math.max(0, data.size() - 100);
        List<Draw> list = data.subList(start, data.size());
        int size = list.size();

        double[] c8 = new double[10];
        double[] c10 = new double[10];
        double[] c20 = new double[10];
        double[] c50 = new double[10];
        double[] c100 = new double[10];

        int[] last = new int[10];
        Arrays.fill(last, -1);

        for (int i = 0; i < size; i++) {
            int number = list.get(i).code[position];

            c100[number]++;
            last[number] = i;

            if (i >= Math.max(0, size - 8)) c8[number]++;
            if (i >= Math.max(0, size - 10)) c10[number]++;
            if (i >= Math.max(0, size - 20)) c20[number]++;
            if (i >= Math.max(0, size - 50)) c50[number]++;
        }

        int len8 = Math.max(1, Math.min(8, size));
        int len10 = Math.max(1, Math.min(10, size));
        int len20 = Math.max(1, Math.min(20, size));
        int len50 = Math.max(1, Math.min(50, size));
        int len100 = Math.max(1, size);

        int previousStart = Math.max(0, size - 30);
        int previousEnd = Math.max(0, size - 10);
        int previousLength = Math.max(1, previousEnd - previousStart);

        double[] previous = new double[10];

        for (int i = previousStart; i < previousEnd; i++) {
            previous[list.get(i).code[position]]++;
        }

        double[] deviation = new double[10];
        int validBlocks = 0;

        for (int block = 0; block < 4; block++) {
            int from = block * size / 4;
            int to = (block + 1) * size / 4;
            int blockLength = to - from;

            if (blockLength <= 0) continue;

            validBlocks++;
            int[] counts = new int[10];

            for (int i = from; i < to; i++) {
                counts[list.get(i).code[position]]++;
            }

            for (int n = 0; n < 10; n++) {
                deviation[n] += Math.abs(
                    counts[n] / (double) blockLength -
                    c100[n] / len100
                );
            }
        }

        double[] scores = new double[10];

        for (int n = 0; n < 10; n++) {
            double rate8 = c8[n] / len8 * 100;
            double rate10 = c10[n] / len10 * 100;
            double rate20 = c20[n] / len20 * 100;
            double rate50 = c50[n] / len50 * 100;
            double rate100 = c100[n] / len100 * 100;

            double trend = Math.max(0, Math.min(100,
                50 + (c10[n] / len10 -
                previous[n] / previousLength) * 250));

            double stability = validBlocks == 0 ? 50 :
                Math.max(0, 100 - deviation[n] /
                    validBlocks * 100);

            int omission = last[n] < 0 ?
                size : size - 1 - last[n];

            double omissionScore =
                Math.min(omission, 30) / 30.0 * 100;

            scores[n] =
                rate100 * 0.32 +
                rate8 * 0.10 +
                rate10 * 0.10 +
                rate20 * 0.20 +
                rate50 * 0.12 +
                trend * 0.10 +
                stability * 0.04 +
                omissionScore * 0.02;
        }

        return topSeven(scores);
    }

    // ---------------- V4.0九项指标 ----------------

    private static double[][] v4Features(
        List<Draw> data, int position
    ) {
        double[][] features = new double[9][10];

        int size = data.size();
        int start = Math.max(0, size - 100);
        List<Draw> list = data.subList(start, size);
        int count = list.size();

        if (count == 0) {
            for (double[] row : features) {
                Arrays.fill(row, 50);
            }

            return features;
        }

        int[] last = new int[10];
        Arrays.fill(last, -1);

        for (int i = 0; i < count; i++) {
            last[list.get(i).code[position]] = i;
        }

        int[] windows = {10, 30, 50, 100};

        for (int f = 0; f < 4; f++) {
            int length = Math.min(windows[f], count);
            int from = count - length;
            int[] counts = new int[10];

            for (int i = from; i < count; i++) {
                counts[list.get(i).code[position]]++;
            }

            for (int n = 0; n < 10; n++) {
                features[f][n] =
                    counts[n] /
                    (double) Math.max(1, length) * 100;
            }
        }

        // 贝叶斯平滑频率
        int bayesLength = count;

        for (int n = 0; n < 10; n++) {
            int occurrences = 0;

            for (Draw draw : list) {
                if (draw.code[position] == n) occurrences++;
            }

            features[4][n] =
                (occurrences + 2.0) /
                (bayesLength + 20.0) * 100;
        }

        // 趋势
        int recentStart = Math.max(0, count - 10);
        int previousStart = Math.max(0, count - 30);
        int previousEnd = recentStart;

        int recentLength = Math.max(1, count - recentStart);
        int previousLength = Math.max(
            1, previousEnd - previousStart
        );

        for (int n = 0; n < 10; n++) {
            int recent = 0;
            int previous = 0;

            for (int i = recentStart; i < count; i++) {
                if (list.get(i).code[position] == n) recent++;
            }

            for (int i = previousStart; i < previousEnd; i++) {
                if (list.get(i).code[position] == n) previous++;
            }

            double difference =
                recent / (double) recentLength -
                previous / (double) previousLength;

            features[5][n] = Math.max(0, Math.min(100,
                50 + difference * 250));
        }

        // 稳定性
        for (int n = 0; n < 10; n++) {
            double overall = features[3][n] / 100.0;
            double deviation = 0;
            int blocks = 0;

            for (int b = 0; b < 4; b++) {
                int from = b * count / 4;
                int to = (b + 1) * count / 4;
                int length = to - from;

                if (length <= 0) continue;

                int hits = 0;

                for (int i = from; i < to; i++) {
                    if (list.get(i).code[position] == n) hits++;
                }

                deviation += Math.abs(
                    hits / (double) length - overall
                );

                blocks++;
            }

            features[6][n] = blocks == 0 ? 50 :
                Math.max(0, 100 -
                    deviation / blocks * 100);
        }

        // 遗漏指标
        for (int n = 0; n < 10; n++) {
            int gap = last[n] < 0 ?
                count : count - 1 - last[n];

            features[7][n] =
                Math.min(100, gap / 30.0 * 100);
        }

        // 多周期一致性
        for (int n = 0; n < 10; n++) {
            double a = features[0][n];
            double b = features[1][n];
            double c = features[2][n];
            double d = features[3][n];

            double mean = (a + b + c + d) / 4.0;

            double deviation =
                (Math.abs(a - mean) +
                 Math.abs(b - mean) +
                 Math.abs(c - mean) +
                 Math.abs(d - mean)) / 4.0;

            features[8][n] = Math.max(0,
                100 - deviation * 2);
        }

        return features;
    }

    private static double[] adaptiveWeightsV4(
        List<Draw> data, int position
    ) {
        double[] weights = V4_BASE_WEIGHTS.clone();

        if (data.size() < 40) return weights;

        double[] hits = new double[9];
        double[] tries = new double[9];

        int tests = Math.min(25, data.size() - 30);
        int start = data.size() - tests;

        for (int i = start; i < data.size(); i++) {
            List<Draw> past = data.subList(
                Math.max(0, i - 100), i
            );

            if (past.size() < 25) continue;

            double[][] feature = v4Features(past, position);
            int actual = data.get(i).code[position];

            for (int f = 0; f < 9; f++) {
                List<Integer> ranking = topSeven(feature[f]);
                tries[f]++;

                if (ranking.contains(actual)) {
                    hits[f]++;
                }
            }
        }

        double[] rates = new double[9];
        double average = 0;

        for (int f = 0; f < 9; f++) {
            rates[f] = (hits[f] + 2.0) /
                (tries[f] + 4.0);

            average += rates[f];
        }

        average /= 9.0;

        double total = 0;

        for (int f = 0; f < 9; f++) {
            double ratio = rates[f] /
                Math.max(0.0001, average);

            double factor = Math.max(0.75,
                Math.min(1.25, ratio));

            double proposed = V4_BASE_WEIGHTS[f] * factor;
            double lower = V4_BASE_WEIGHTS[f] * 0.80;
            double upper = V4_BASE_WEIGHTS[f] * 1.20;

            weights[f] = Math.max(lower,
                Math.min(upper, proposed));

            total += weights[f];
        }

        for (int f = 0; f < 9; f++) {
            weights[f] /= Math.max(0.0001, total);
        }

        return weights;
    }

    private static List<Integer> chooseNumbersV4(
        List<Draw> data, int position
    ) {
        if (data.isEmpty()) {
            return Arrays.asList(0, 1, 2, 3, 4, 5, 6);
        }

        double[][] features = v4Features(data, position);
        double[] weights = adaptiveWeightsV4(data, position);
        double[] scores = new double[10];

        for (int n = 0; n < 10; n++) {
            for (int f = 0; f < 9; f++) {
                scores[n] += features[f][n] * weights[f];
            }
        }

        return topSeven(scores);
    }

    private static List<Integer> topSeven(double[] scores) {
        List<Integer> result = new ArrayList<>();

        for (int i = 0; i < 7; i++) {
            int best = -1;

            for (int n = 0; n < 10; n++) {
                if (result.contains(n)) continue;

                if (best == -1 || scores[n] > scores[best]) {
                    best = n;
                }
            }

            if (best >= 0) result.add(best);
        }

        return result;
    }

    // ---------------- 单码V2.2原算法 ----------------

    private static double[][] singleFeatures(List<Draw> data) {
        double[][] raw = new double[6][10];

        int start = Math.max(0, data.size() - 100);
        List<Draw> list = data.subList(start, data.size());

        if (list.isEmpty()) {
            for (double[] row : raw) Arrays.fill(row, 50);
            return raw;
        }

        for (int pos = 0; pos < 5; pos++) {
            int[] c5 = new int[10];
            int[] c10 = new int[10];
            int[] c20 = new int[10];
            int[] c50 = new int[10];
            int[] c100 = new int[10];
            int[] previous = new int[10];
            int[] last = new int[10];

            Arrays.fill(last, -1);

            for (int i = 0; i < list.size(); i++) {
                int n = list.get(i).code[pos];

                if (i >= list.size() - 5) c5[n]++;
                if (i >= list.size() - 10) c10[n]++;
                if (i >= list.size() - 20) c20[n]++;
                if (i >= list.size() - 50) c50[n]++;

                c100[n]++;
                last[n] = i;

                if (i >= Math.max(0, list.size() - 20) &&
                    i < Math.max(0, list.size() - 10)) {
                    previous[n]++;
                }
            }

            int len5 = Math.min(5, list.size());
            int len10 = Math.min(10, list.size());
            int len20 = Math.min(20, list.size());
            int len50 = Math.min(50, list.size());

            int previousLength = Math.max(
                0, Math.min(10, list.size() - 10)
            );

            for (int n = 0; n < 10; n++) {
                double rate5 = c5[n] /
                    (double) Math.max(1, len5);

                double rate10 = c10[n] /
                    (double) Math.max(1, len10);

                double rate20 = c20[n] /
                    (double) Math.max(1, len20);

                double rate50 = c50[n] /
                    (double) Math.max(1, len50);

                double rate100 = c100[n] /
                    (double) list.size();

                raw[0][n] +=
                    (rate5 * 0.55 + rate10 * 0.45) / 5;

                raw[1][n] +=
                    (rate20 * 0.55 + rate50 * 0.45) / 5;

                raw[2][n] += rate100 / 5;

                double recent = c10[n] /
                    (double) Math.max(1, len10);

                double before = previous[n] /
                    (double) Math.max(1, previousLength);

                raw[3][n] +=
                    (0.5 + (recent - before) * 2.5) / 5;

                int gap = last[n] == -1 ?
                    list.size() : list.size() - 1 - last[n];

                double gapScore = 50 +
                    Math.min(30, Math.max(-30, (gap - 10) * 2));

                raw[4][n] += gapScore / 5;

                boolean appeared = false;

                for (int i = Math.max(0, list.size() - 20);
                     i < list.size(); i++) {
                    if (list.get(i).code[pos] == n) {
                        appeared = true;
                        break;
                    }
                }

                raw[5][n] += (appeared ? 1 : 0) / 5.0;
            }
        }

        for (int f = 0; f < 6; f++) {
            double min = Double.MAX_VALUE;
            double max = -Double.MAX_VALUE;

            for (int n = 0; n < 10; n++) {
                min = Math.min(min, raw[f][n]);
                max = Math.max(max, raw[f][n]);
            }

            if (max - min < 0.000001) {
                Arrays.fill(raw[f], 50);
            } else {
                for (int n = 0; n < 10; n++) {
                    raw[f][n] =
                        (raw[f][n] - min) / (max - min) * 100;
                }
            }
        }

        return raw;
    }

    private static double[] baseWeights() {
        return new double[] {
            0.22, 0.22, 0.16, 0.16, 0.06, 0.18
        };
    }

    private static double[] adaptiveWeights(List<Draw> data) {
        double[] weights = baseWeights();

        if (data.size() < 35) return weights;

        int tests = Math.min(25, data.size() - 30);
        int start = data.size() - tests;

        double[] hits = new double[6];
        double[] tries = new double[6];

        for (int i = start; i < data.size(); i++) {
            List<Draw> past = data.subList(
                Math.max(0, i - 100), i
            );

            if (past.size() < 25) continue;

            double[][] features = singleFeatures(past);
            int[] actual = data.get(i).code;

            for (int f = 0; f < 6; f++) {
                int best = 0;

                for (int n = 1; n < 10; n++) {
                    if (features[f][n] > features[f][best]) {
                        best = n;
                    }
                }

                tries[f]++;

                for (int number : actual) {
                    if (number == best) {
                        hits[f]++;
                        break;
                    }
                }
            }
        }

        double[] rates = new double[6];
        double average = 0;

        for (int f = 0; f < 6; f++) {
            rates[f] = (hits[f] + 2) / (tries[f] + 4);
            average += rates[f];
        }

        average /= 6;

        double total = 0;

        for (int f = 0; f < 6; f++) {
            double ratio = rates[f] / Math.max(0.01, average);
            double factor = Math.max(0.65,
                Math.min(1.35, ratio));

            weights[f] *= factor;
            total += weights[f];
        }

        for (int f = 0; f < 6; f++) {
            weights[f] /= Math.max(0.0001, total);
        }

        return weights;
    }

    private static int chooseSingle(List<Draw> data) {
        if (data.isEmpty()) return 0;

        double[][] features = singleFeatures(data);
        double[] weights = adaptiveWeights(data);

        int best = 0;
        double bestScore = -1;

        for (int n = 0; n < 10; n++) {
            double score = 0;

            for (int f = 0; f < 6; f++) {
                score += features[f][n] * weights[f];
            }

            if (score > bestScore) {
                bestScore = score;
                best = n;
            }
        }

        return best;
    }

    // ---------------- V4.0完整性检查 ----------------

    private static boolean isCompleteV4(JSONObject systems) {
        if (systems == null) return false;

        for (String name : SYSTEM_NAMES) {
            JSONObject item = systems.optJSONObject(name);

            if (item == null) return false;

            JSONArray positions = item.optJSONArray("numbers");

            if (positions == null || positions.length() != 3) {
                return false;
            }

            for (int p = 0; p < 3; p++) {
                JSONArray selected = positions.optJSONArray(p);

                if (selected == null || selected.length() != 7) {
                    return false;
                }

                boolean[] seen = new boolean[10];

                for (int n = 0; n < selected.length(); n++) {
                    int number = selected.optInt(n, -1);

                    if (number < 0 || number > 9) {
                        return false;
                    }

                    if (seen[number]) return false;

                    seen[number] = true;
                }
            }
        }

        return true;
    }

    // ---------------- V4.0记录生成 ----------------

    private static JSONObject buildSystemsV4(List<Draw> data)
        throws Exception {

        JSONObject systemsV4 = new JSONObject();

        for (int s = 0; s < 3; s++) {
            JSONArray numbersV4 = new JSONArray();

            for (int pos : SYSTEMS[s]) {
                JSONArray selectedV4 = new JSONArray();

                for (int n : chooseNumbersV4(data, pos)) {
                    selectedV4.put(n);
                }

                numbersV4.put(selectedV4);
            }

            JSONObject itemV4 = new JSONObject();
            itemV4.put("numbers", numbersV4);
            itemV4.put("status", "待开奖");
            itemV4.put("actual", JSONObject.NULL);

            systemsV4.put(SYSTEM_NAMES[s], itemV4);
        }

        return systemsV4;
    }

    // ---------------- V3.0 + V4.0预测生成 ----------------

    private static boolean createPrediction(
        JSONArray records,
        JSONArray drawArray,
        String nextIssue
    ) {
        try {
            List<Draw> data = readDraws(drawArray);

            if (data.isEmpty()) {
                throw new Exception("没有可用于预测的历史开奖数据");
            }

            // 先查找目标期是否已经存在
            for (int i = 0; i < records.length(); i++) {
                JSONObject old = records.optJSONObject(i);

                if (old == null ||
                    !nextIssue.equals(old.optString("issue"))) {
                    continue;
                }

                JSONObject oldV4 = old.optJSONObject("systemsV4");

                // 只有完整的V4.0才跳过
                if (isCompleteV4(oldV4)) {
                    Log.i("Speedy10",
                        "目标期已有完整V4.0记录：" + nextIssue);

                    return true;
                }

                // 缺失或不完整时，重新生成
                JSONObject newV4 = buildSystemsV4(data);

                if (!isCompleteV4(newV4)) {
                    throw new Exception("V4.0重新生成后仍不完整");
                }

                old.put("systemsV4", newV4);

                String oldAlgorithm = old.optString(
                    "algorithm", "V3.0"
                );

                if (!oldAlgorithm.contains("V4.0")) {
                    old.put(
                        "algorithm",
                        oldAlgorithm + "+V4.0"
                    );
                }

                Log.i("Speedy10",
                    "已为原有预测记录补充完整V4.0：" + nextIssue);

                return true;
            }

            // 没有旧记录，创建完整的新预测
            JSONObject record = new JSONObject();

            record.put("issue", nextIssue);
            record.put("algorithm", "V3.0+V4.0/单码V2.2");
            record.put("createdAt", System.currentTimeMillis());

            JSONObject systems = new JSONObject();
            JSONObject systemsV4 = new JSONObject();

            for (int s = 0; s < 3; s++) {
                JSONArray numbersV3 = new JSONArray();
                JSONArray numbersV4 = new JSONArray();

                for (int pos : SYSTEMS[s]) {
                    JSONArray selectedV3 = new JSONArray();

                    for (int n : chooseNumbers(data, pos)) {
                        selectedV3.put(n);
                    }

                    JSONArray selectedV4 = new JSONArray();

                    for (int n : chooseNumbersV4(data, pos)) {
                        selectedV4.put(n);
                    }

                    numbersV3.put(selectedV3);
                    numbersV4.put(selectedV4);
                }

                JSONObject itemV3 = new JSONObject();
                itemV3.put("numbers", numbersV3);
                itemV3.put("status", "待开奖");
                itemV3.put("actual", JSONObject.NULL);

                systems.put(SYSTEM_NAMES[s], itemV3);

                JSONObject itemV4 = new JSONObject();
                itemV4.put("numbers", numbersV4);
                itemV4.put("status", "待开奖");
                itemV4.put("actual", JSONObject.NULL);

                systemsV4.put(SYSTEM_NAMES[s], itemV4);
            }

            record.put("systems", systems);
            record.put("systemsV4", systemsV4);

            JSONObject single = new JSONObject();
            single.put("number", chooseSingle(data));
            single.put("status", "待开奖");
            single.put("actual", JSONObject.NULL);
            single.put("algorithm", "V2.2");

            record.put("singleCode", single);

            if (!isCompleteV4(systemsV4)) {
                throw new Exception("新建V4.0数据结构不完整");
            }

            // 新记录放在最前面，旧记录保留
            JSONArray updated = new JSONArray();
            updated.put(record);

            for (int i = 0; i < records.length(); i++) {
                JSONObject old = records.optJSONObject(i);

                if (old == null) continue;

                if (nextIssue.equals(old.optString("issue"))) {
                    continue;
                }

                if (updated.length() >= 300) break;

                updated.put(old);
            }

            while (records.length() > 0) {
                records.remove(records.length() - 1);
            }

            for (int i = 0; i < updated.length(); i++) {
                records.put(updated.get(i));
            }

            Log.i("Speedy10",
                "已生成V3.0、V4.0和单码预测：" + nextIssue);

            return true;

        } catch (Exception e) {
            Log.e("Speedy10", "生成预测失败", e);
            return false;
        }
    }

    // ---------------- 自动结算 ----------------

    private static void settleRecords(
        JSONArray records, JSONArray drawArray
    ) {
        try {
            List<Draw> data = readDraws(drawArray);

            for (int r = 0; r < records.length(); r++) {
                JSONObject record = records.optJSONObject(r);

                if (record == null) continue;

                String issue = record.optString("issue");
                Draw actual = null;

                for (Draw d : data) {
                    if (issue.equals(d.issue)) {
                        actual = d;
                        break;
                    }
                }

                if (actual == null) continue;

                settleSystemGroup(
                    record.optJSONObject("systems"), actual
                );

                settleSystemGroup(
                    record.optJSONObject("systemsV4"), actual
                );

                JSONObject single = record.optJSONObject("singleCode");

                if (single != null &&
                    "待开奖".equals(single.optString("status"))) {

                    int predicted = single.optInt("number", -1);
                    boolean hit = false;

                    for (int n : actual.code) {
                        if (n == predicted) hit = true;
                    }

                    JSONArray actualNumbers = new JSONArray();

                    for (int n : actual.code) {
                        actualNumbers.put(n);
                    }

                    single.put("status", hit ? "中" : "挂");
                    single.put("actual", actualNumbers);
                }
            }

        } catch (Exception e) {
            Log.e("Speedy10", "自动结算失败", e);
        }
    }

    private static void settleSystemGroup(
        JSONObject systems, Draw actual
    ) {
        if (systems == null) return;

        try {
            for (int s = 0; s < 3; s++) {
                JSONObject item = systems.optJSONObject(
                    SYSTEM_NAMES[s]
                );

                if (item == null ||
                    !"待开奖".equals(item.optString("status"))) {
                    continue;
                }

                JSONArray numbers = item.getJSONArray("numbers");
                JSONArray result = new JSONArray();

                boolean hit = true;

                for (int p = 0; p < 3; p++) {
                    int pos = SYSTEMS[s][p];
                    int actualNumber = actual.code[pos];

                    result.put(actualNumber);

                    JSONArray selected = numbers.getJSONArray(p);
                    boolean found = false;

                    for (int n = 0; n < selected.length(); n++) {
                        if (selected.getInt(n) == actualNumber) {
                            found = true;
                            break;
                        }
                    }

                    if (!found) hit = false;
                }

                item.put("status", hit ? "中" : "挂");
                item.put("actual", result);
            }

        } catch (Exception e) {
            Log.e("Speedy10", "复式系统结算失败", e);
        }
    }
}
