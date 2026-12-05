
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
import java.security.SecureRandom;

public class PredictionEngine {

    private static final String CURRENT_URL =
        "https://speedy10-proxy.lin-bei666ye.workers.dev/api?type=current";

    private static final String HISTORY_URL =
        "https://speedy10-proxy.lin-bei666ye.workers.dev/api?type=history";

    private static final String PREFS = "speedy10_data";

    public static final String V5_MODEL = "bayes_gaussian_v1";

    // 随机预测专用随机数生成器
    private static final SecureRandom RANDOM = new SecureRandom();

    private static final int[][] SYSTEMS = {
        {0, 1, 2},
        {1, 2, 3},
        {2, 3, 4}
    };

    private static final String[] SYSTEM_NAMES = {
        "first", "middle", "last"
    };

    private static final int[] V5_WINDOWS = {
        10, 15, 20, 25, 30, 35, 40, 45, 50,
        55, 60, 65, 70, 75, 80, 85, 90, 95, 100
    };

    private static final double[] V4_BASE_WEIGHTS = {
        0.10, 0.10, 0.08, 0.12, 0.20,
        0.15, 0.15, 0.05, 0.05
    };

    private PredictionEngine() {}

    public static boolean run(Context context) {
        return runWithResult(context).startsWith("成功：");
    }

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
                    nextIssue = String.valueOf(Long.parseLong(issue) + 1);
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

            if (!createPrediction(records, draws, nextIssue)) {
                throw new Exception("下一期预测生成失败");
            }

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

            JSONObject savedRecord = findRecord(prefs, nextIssue);

            if (savedRecord == null ||
                !isCompleteV4(savedRecord.optJSONObject("systemsV4"))) {
                throw new Exception("V4.0保存检查失败：" + nextIssue);
            }

            if (!isCompleteV5(savedRecord.optJSONObject("systemsV5")) ||
                !V5_MODEL.equals(savedRecord.optString("v5Model", ""))) {
                throw new Exception("V5.0新算法保存检查失败：" + nextIssue);
            }

            if (!isCompleteSystemGroup(
                    savedRecord.optJSONObject("systemsRandom"))) {
                throw new Exception("随机预测保存检查失败：" + nextIssue);
            }

            StringBuilder numbers = new StringBuilder();

            for (int i = 0; i < code.length; i++) {
                if (i > 0) numbers.append("-");
                numbers.append(code[i]);
            }

            String message =
                "成功：第" + issue +
                "期，开奖号码 " + numbers +
                "；目标期 " + nextIssue +
                "；V2.2、V3.0、V4.0、V5.0、随机预测数据完整" +
                "；预测记录 " + records.length() + "条";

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

    private static JSONObject findRecord(
        SharedPreferences prefs, String issue
    ) throws Exception {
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

    private static String request(String address) throws Exception {
        HttpURLConnection connection = null;

        try {
            connection = (HttpURLConnection)
                new URL(address).openConnection();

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

    private static void collectHistory(
        JSONObject object, JSONArray draws
    ) {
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
                if (!item.has(key)) continue;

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

        Collections.sort(list, (a, b) ->
            Long.compare(
                issueValue(a.optString("issue")),
                issueValue(b.optString("issue"))
            )
        );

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

    private static List<Integer> chooseNumbers(
        List<Draw> data, int position
    ) {
        int start = Math.max(0, data.size() - 100);
        List<Draw> list = data.subList(start, data.size());
        int size = list.size();

        double[] scores = new double[10];
        int[] last = new int[10];

        Arrays.fill(last, -1);

        for (int i = 0; i < size; i++) {
            last[list.get(i).code[position]] = i;
        }

        int[] windows = {8, 10, 20, 50, 100};

        for (int n = 0; n < 10; n++) {
            double[] rates = new double[5];

            for (int w = 0; w < windows.length; w++) {
                int length = Math.min(windows[w], size);
                int hits = 0;

                for (int i = size - length; i < size; i++) {
                    if (list.get(i).code[position] == n) hits++;
                }

                rates[w] = hits / (double) Math.max(1, length);
            }

            int gap = last[n] < 0 ?
                size : size - 1 - last[n];

            scores[n] =
                rates[0] * 10 +
                rates[1] * 10 +
                rates[2] * 20 +
                rates[3] * 12 +
                rates[4] * 32 +
                Math.min(1, gap / 30.0) * 2;
        }

        return topSeven(scores);
    }

    private static double[][] v4Features(
        List<Draw> data, int position
    ) {
        double[][] features = new double[9][10];

        int count = data.size();

        if (count == 0) {
            for (double[] row : features) {
                Arrays.fill(row, 50);
            }
            return features;
        }

        int[] windows = {10, 30, 50, 100};

        for (int f = 0; f < 4; f++) {
            int length = Math.min(windows[f], count);

            for (int n = 0; n < 10; n++) {
                int hits = 0;

                for (int i = count - length; i < count; i++) {
                    if (data.get(i).code[position] == n) hits++;
                }

                features[f][n] =
                    hits / (double) Math.max(1, length) * 100;
            }
        }

        for (int n = 0; n < 10; n++) {
            int occurrences = 0;
            int last = -1;

            for (int i = 0; i < count; i++) {
                if (data.get(i).code[position] == n) {
                    occurrences++;
                    last = i;
                }
            }

            features[4][n] =
                (occurrences + 2.0) / (count + 20.0) * 100;

            int recentStart = Math.max(0, count - 10);
            int previousStart = Math.max(0, count - 30);
            int previousEnd = recentStart;

            int recent = 0;
            int previous = 0;

            for (int i = recentStart; i < count; i++) {
                if (data.get(i).code[position] == n) recent++;
            }

            for (int i = previousStart; i < previousEnd; i++) {
                if (data.get(i).code[position] == n) previous++;
            }

            double recentRate = recent /
                (double) Math.max(1, count - recentStart);

            double previousRate = previous /
                (double) Math.max(1, previousEnd - previousStart);

            features[5][n] = Math.max(0, Math.min(100,
                50 + (recentRate - previousRate) * 250));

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
                    if (data.get(i).code[position] == n) hits++;
                }

                deviation += Math.abs(
                    hits / (double) length - overall
                );

                blocks++;
            }

            features[6][n] = blocks == 0 ? 50 :
                Math.max(0, 100 - deviation / blocks * 100);

            int gap = last < 0 ? count : count - 1 - last;

            features[7][n] =
                Math.min(100, gap / 30.0 * 100);

            double mean = (
                features[0][n] + features[1][n] +
                features[2][n] + features[3][n]
            ) / 4.0;

            double spread = (
                Math.abs(features[0][n] - mean) +
                Math.abs(features[1][n] - mean) +
                Math.abs(features[2][n] - mean) +
                Math.abs(features[3][n] - mean)
            ) / 4.0;

            features[8][n] = Math.max(0, 100 - spread * 2);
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
                tries[f]++;
                if (topSeven(feature[f]).contains(actual)) {
                    hits[f]++;
                }
            }
        }

        double average = 0;
        double[] rates = new double[9];

        for (int f = 0; f < 9; f++) {
            rates[f] = (hits[f] + 2.0) /
                (tries[f] + 4.0);
            average += rates[f];
        }

        average /= 9.0;

        double total = 0;

        for (int f = 0; f < 9; f++) {
            double factor = Math.max(0.75,
                Math.min(1.25, rates[f] /
                    Math.max(0.0001, average)));

            weights[f] *= factor;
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

        int start = Math.max(0, data.size() - 100);

        List<Draw> recentData = new ArrayList<>(
            data.subList(start, data.size())
        );

        double[][] features = v4Features(
            recentData, position
        );

        double[] weights = adaptiveWeightsV4(
            recentData, position
        );

        double[] scores = new double[10];

        for (int n = 0; n < 10; n++) {
            for (int f = 0; f < 9; f++) {
                scores[n] +=
                    features[f][n] * weights[f];
            }
        }

        return topSeven(scores);
    }

    // V5.0：19窗口 + 贝叶斯后验 + 高斯近期加权
    private static List<Integer> chooseNumbersV5(
        List<Draw> data, int position
    ) {
        double[] scores = new double[10];

        if (data.isEmpty()) {
            return Arrays.asList(0, 1, 2, 3, 4, 5, 6);
        }

        int count = data.size();
        int start = Math.max(0, count - 100);
        List<Draw> recentData = data.subList(start, count);
        int size = recentData.size();

        double[] multiWindow = new double[10];
        double[] gaussianRate = new double[10];
        double[] bayesianRate = new double[10];
        double[] stability = new double[10];

        for (int window : V5_WINDOWS) {
            int length = Math.min(window, size);
            int from = size - length;
            int[] hits = new int[10];

            for (int i = from; i < size; i++) {
                hits[recentData.get(i).code[position]]++;
            }

            for (int n = 0; n < 10; n++) {
                multiWindow[n] +=
                    hits[n] / (double) Math.max(1, length) * 100.0;
            }
        }

        for (int n = 0; n < 10; n++) {
            multiWindow[n] /= V5_WINDOWS.length;
        }

        double sigma = 30.0;
        double totalWeight = 0;
        double[] weightedHits = new double[10];

        for (int i = 0; i < size; i++) {
            int age = size - 1 - i;
            double x = age / sigma;
            double weight = Math.exp(-0.5 * x * x);

            int number = recentData.get(i).code[position];
            weightedHits[number] += weight;
            totalWeight += weight;
        }

        for (int n = 0; n < 10; n++) {
            gaussianRate[n] =
                weightedHits[n] /
                Math.max(0.000001, totalWeight) * 100.0;
        }

        double priorStrength = 10.0;

        for (int n = 0; n < 10; n++) {
            double priorRate = multiWindow[n] / 100.0;

            double alpha =
                priorRate * priorStrength + weightedHits[n];

            double beta =
                (1.0 - priorRate) * priorStrength +
                Math.max(0, totalWeight - weightedHits[n]);

            bayesianRate[n] =
                alpha / Math.max(0.000001, alpha + beta) * 100.0;
        }

        for (int n = 0; n < 10; n++) {
            double overall = multiWindow[n] / 100.0;
            double deviation = 0;
            int blocks = 0;

            for (int b = 0; b < 4; b++) {
                int from = b * size / 4;
                int to = (b + 1) * size / 4;
                int length = to - from;

                if (length <= 0) continue;

                int hits = 0;

                for (int i = from; i < to; i++) {
                    if (recentData.get(i).code[position] == n) {
                        hits++;
                    }
                }

                deviation += Math.abs(
                    hits / (double) length - overall
                );

                blocks++;
            }

            stability[n] = blocks == 0 ? 50 :
                Math.max(0, 100 - deviation / blocks * 100);
        }

        for (int n = 0; n < 10; n++) {
            scores[n] =
                multiWindow[n] * 0.35 +
                bayesianRate[n] * 0.45 +
                gaussianRate[n] * 0.15 +
                stability[n] * 0.05;
        }

        return topSeven(scores);
    }

    private static JSONObject buildSystemsV5(
        List<Draw> data
    ) throws Exception {
        JSONObject systemsV5 = new JSONObject();

        for (int s = 0; s < 3; s++) {
            JSONArray numbers = new JSONArray();

            for (int position : SYSTEMS[s]) {
                JSONArray selected = new JSONArray();

                for (int number : chooseNumbersV5(data, position)) {
                    selected.put(number);
                }

                numbers.put(selected);
            }

            JSONObject item = new JSONObject();
            item.put("numbers", numbers);
            item.put("status", "待开奖");
            item.put("actual", JSONObject.NULL);

            systemsV5.put(SYSTEM_NAMES[s], item);
        }

        return systemsV5;
    }

    // 随机选择7个不同的数字，范围0到9
    private static List<Integer> chooseRandomSeven() {
        List<Integer> numbers = new ArrayList<>();

        for (int n = 0; n < 10; n++) {
            numbers.add(n);
        }

        Collections.shuffle(numbers, RANDOM);

        return new ArrayList<>(
            numbers.subList(0, 7)
        );
    }

    // 创建独立随机预测：前三、中三、后三
    private static JSONObject buildSystemsRandom()
        throws Exception {

        JSONObject systems = new JSONObject();

        for (int s = 0; s < 3; s++) {
            JSONArray positions = new JSONArray();

            for (int p = 0; p < 3; p++) {
                JSONArray selected = new JSONArray();

                for (int number : chooseRandomSeven()) {
                    selected.put(number);
                }

                positions.put(selected);
            }

            JSONObject item = new JSONObject();
            item.put("numbers", positions);
            item.put("status", "待开奖");
            item.put("actual", JSONObject.NULL);

            systems.put(SYSTEM_NAMES[s], item);
        }

        return systems;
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

    private static int chooseSingle(List<Draw> data) {
        if (data.isEmpty()) return 0;

        int[] counts = new int[10];
        int start = Math.max(0, data.size() - 100);

        for (int i = start; i < data.size(); i++) {
            for (int p = 0; p < 5; p++) {
                counts[data.get(i).code[p]]++;
            }
        }

        int best = 0;

        for (int n = 1; n < 10; n++) {
            if (counts[n] > counts[best]) best = n;
        }

        return best;
    }

    private static boolean isCompleteV4(JSONObject systems) {
        return isCompleteSystemGroup(systems);
    }

    private static boolean isCompleteV5(JSONObject systems) {
        return isCompleteSystemGroup(systems);
    }

    private static boolean isCompleteSystemGroup(JSONObject systems) {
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

                    if (number < 0 || number > 9 ||
                        seen[number]) {
                        return false;
                    }

                    seen[number] = true;
                }
            }
        }

        return true;
    }

    private static boolean isV5Settled(JSONObject systems) {
        if (systems == null) return false;

        for (String name : SYSTEM_NAMES) {
            JSONObject item = systems.optJSONObject(name);

            if (item == null) continue;

            String status = item.optString("status", "");

            if ("中".equals(status) || "挂".equals(status)) {
                return true;
            }
        }

        return false;
    }

    private static JSONObject buildSystemsV4(
        List<Draw> data
    ) throws Exception {
        JSONObject result = new JSONObject();

        for (int s = 0; s < 3; s++) {
            JSONArray positions = new JSONArray();

            for (int position : SYSTEMS[s]) {
                JSONArray selected = new JSONArray();

                for (int n : chooseNumbersV4(data, position)) {
                    selected.put(n);
                }

                positions.put(selected);
            }

            JSONObject item = new JSONObject();
            item.put("numbers", positions);
            item.put("status", "待开奖");
            item.put("actual", JSONObject.NULL);

            result.put(SYSTEM_NAMES[s], item);
        }

        return result;
    }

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

            JSONObject record = null;
            int recordIndex = -1;

            for (int i = 0; i < records.length(); i++) {
                JSONObject old = records.optJSONObject(i);

                if (old != null &&
                    nextIssue.equals(old.optString("issue"))) {
                    record = old;
                    recordIndex = i;
                    break;
                }
            }

            boolean isNew = record == null;

            if (isNew) {
                record = new JSONObject();
                record.put("issue", nextIssue);
                record.put("createdAt", System.currentTimeMillis());
            }

            // V3.0：旧记录不覆盖
            if (record.optJSONObject("systems") == null) {
                JSONObject systems = new JSONObject();

                for (int s = 0; s < 3; s++) {
                    JSONArray positions = new JSONArray();

                    for (int position : SYSTEMS[s]) {
                        JSONArray selected = new JSONArray();

                        for (int n : chooseNumbers(data, position)) {
                            selected.put(n);
                        }

                        positions.put(selected);
                    }

                    JSONObject item = new JSONObject();
                    item.put("numbers", positions);
                    item.put("status", "待开奖");
                    item.put("actual", JSONObject.NULL);

                    systems.put(SYSTEM_NAMES[s], item);
                }

                record.put("systems", systems);
            }

            // V4.0
            if (!isCompleteV4(record.optJSONObject("systemsV4"))) {
                record.put("systemsV4", buildSystemsV4(data));
            }

            // V5.0新算法：当前目标期未结算时才升级
            JSONObject oldV5 = record.optJSONObject("systemsV5");
            String oldModel = record.optString("v5Model", "");

            boolean needsUpgrade =
                !isCompleteV5(oldV5) ||
                !V5_MODEL.equals(oldModel);

            if (needsUpgrade && !isV5Settled(oldV5)) {
                record.put("systemsV5", buildSystemsV5(data));
                record.put("v5Model", V5_MODEL);
                record.put("v5GeneratedAt", System.currentTimeMillis());
            }

            // 随机预测：只在没有完整随机记录时生成
            // 已有随机记录不会因刷新而重新随机
            JSONObject oldRandom =
                record.optJSONObject("systemsRandom");

            if (!isCompleteSystemGroup(oldRandom)) {
                record.put("systemsRandom", buildSystemsRandom());
                record.put(
                    "randomGeneratedAt",
                    System.currentTimeMillis()
                );
            }

            // V2.2
            if (record.optJSONObject("singleCode") == null) {
                JSONObject single = new JSONObject();
                single.put("number", chooseSingle(data));
                single.put("status", "待开奖");
                single.put("actual", JSONObject.NULL);
                single.put("algorithm", "V2.2");

                record.put("singleCode", single);
            }

            record.put(
                "algorithm",
                "V2.2+V3.0+V4.0+V5.0+随机"
            );

            if (!isCompleteV4(record.optJSONObject("systemsV4"))) {
                throw new Exception("V4.0数据结构不完整");
            }

            if (!isCompleteV5(record.optJSONObject("systemsV5"))) {
                throw new Exception("V5.0数据结构不完整");
            }

            if (!V5_MODEL.equals(record.optString("v5Model", ""))) {
                throw new Exception("V5.0算法版本标记不正确");
            }

            if (!isCompleteSystemGroup(
                    record.optJSONObject("systemsRandom"))) {
                throw new Exception("随机预测数据结构不完整");
            }

            if (isNew) {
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

            } else {
                records.put(recordIndex, record);
            }

            Log.i(
                "Speedy10",
                "预测记录已检查，V3/V4/V5/随机完整：" + nextIssue
            );

            return true;

        } catch (Exception e) {
            Log.e("Speedy10", "生成预测失败", e);
            return false;
        }
    }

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

                settleSystemGroup(
                    record.optJSONObject("systemsV5"), actual
                );

                // 随机预测独立结算
                settleSystemGroup(
                    record.optJSONObject("systemsRandom"), actual
                );

                JSONObject single =
                    record.optJSONObject("singleCode");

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

                JSONArray numbers = item.optJSONArray("numbers");

                if (numbers == null || numbers.length() != 3) {
                    continue;
                }

                JSONArray result = new JSONArray();
                boolean hit = true;

                for (int p = 0; p < 3; p++) {
                    int position = SYSTEMS[s][p];
                    int actualNumber = actual.code[position];

                    result.put(actualNumber);

                    JSONArray selected = numbers.optJSONArray(p);

                    if (selected == null) {
                        hit = false;
                        continue;
                    }

                    boolean found = false;

                    for (int n = 0; n < selected.length(); n++) {
                        if (selected.optInt(n, -1) == actualNumber) {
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
