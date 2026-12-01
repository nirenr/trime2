package com.osfans.trime.ui;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Public GitHub release metadata; no credentials or installation permissions needed. */
public final class ReleaseChecker {
    public static final String RELEASES = "https://github.com/nirenr/trime2/releases";
    private static final String API = "https://api.github.com/repos/nirenr/trime2/releases/latest";
    private static final Pattern VERSION = Pattern.compile("[vV]?[0-9]+(?:\\.[0-9]+)*(?:\\+[0-9A-Za-z.-]+)?");

    private ReleaseChecker() {}

    public static final class Release {
        public final String tag, title, notes, url;
        Release(JSONObject json) throws Exception {
            tag = json.getString("tag_name").trim();
            if (tag.isEmpty() || json.optBoolean("draft") || json.optBoolean("prerelease"))
                throw new IOException("未获取到正式发行版本");
            title = json.isNull("name") ? tag : json.optString("name", tag);
            notes = json.isNull("body") ? "" : json.optString("body", "");
            String link = json.optString("html_url", "");
            // Only open the expected repository, never arbitrary URLs from metadata.
            url = link.startsWith(RELEASES + "/tag/") ? link : RELEASES;
        }
    }

    public static Release fetch() throws Exception {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(API).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(10000);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        connection.setRequestProperty("User-Agent", "Trime2-UpdateChecker");
        try {
            int status = connection.getResponseCode();
            if (status == 403 || status == 429) throw new IOException("GitHub 请求受限，请稍后重试");
            if (status == 404) throw new IOException("未找到正式发行版本或仓库不可访问");
            if (status != 200) throw new IOException("GitHub 请求失败（HTTP " + status + "）");
            try (InputStream in = connection.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted()) throw new IOException("检查已取消");
                    if (out.size() + count > 2 * 1024 * 1024) throw new IOException("版本信息过大");
                    out.write(buffer, 0, count);
                }
                return new Release(new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8)));
            }
        } finally {
            connection.disconnect();
        }
    }

    /** Numeric dotted tags, e.g. 0.9.2 or v0.10.0. Unknown formats are not guessed. */
    public static Integer compareVersions(String remote, String local) {
        if (remote == null || local == null) return null;
        remote = remote.trim(); local = local.trim();
        if (!VERSION.matcher(remote).matches() || !VERSION.matcher(local).matches()) return null;
        String[] a = remote.replaceFirst("^[vV]", "").split("\\+", 2)[0].split("\\.");
        String[] b = local.replaceFirst("^[vV]", "").split("\\+", 2)[0].split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            BigInteger x = i < a.length ? new BigInteger(a[i]) : BigInteger.ZERO;
            BigInteger y = i < b.length ? new BigInteger(b[i]) : BigInteger.ZERO;
            int comparison = x.compareTo(y);
            if (comparison != 0) return comparison;
        }
        return 0;
    }
}
