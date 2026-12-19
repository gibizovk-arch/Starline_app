package ru.my.starline;

import android.content.SharedPreferences;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** StarLine Open API: SLID-авторизация и запросы к WebAPI. Вызывать не из главного потока. */
class Api {
    private static final String ID = "https://id.starline.ru/apiV3/";
    private static final String WEB = "https://developer.starline.ru/json/";
    private final SharedPreferences p;

    Api(SharedPreferences p) { this.p = p; }

    void login(String smsCode) throws Exception {
        String appId = p.getString("appId", ""), secret = p.getString("secret", "");
        String code = desc(http(ID + "application/getCode?appId=" + enc(appId)
                + "&secret=" + hash("MD5", secret), null, null, null)).getString("code");
        String appToken = desc(http(ID + "application/getToken?appId=" + enc(appId)
                + "&secret=" + hash("MD5", secret + code), null, null, null)).getString("token");

        String form = "login=" + enc(p.getString("login", ""))
                + "&pass=" + hash("SHA-1", p.getString("password", ""));
        if (!smsCode.isEmpty()) form += "&smsCode=" + enc(smsCode);
        String userToken = desc(http(ID + "user/login?token=" + enc(appToken), form,
                "application/x-www-form-urlencoded", appToken)).getString("user_token");

        HttpURLConnection c = open(WEB + "v2/auth.slid",
                new JSONObject().put("slid_token", userToken).toString(), "application/json", null);
        JSONObject r = new JSONObject(read(c));
        String cookie = null;
        java.util.List<String> cookies = c.getHeaderFields().get("Set-Cookie");
        if (cookies != null) for (String s : cookies)
            if (s.startsWith("slnet=")) cookie = s.split(";")[0];
        if (cookie == null) throw new IOException("Нет cookie slnet: " + r);
        p.edit().putString("cookie", cookie).putString("userId", r.getString("user_id")).apply();
    }

    String userInfo() throws Exception {
        return web("v1/user/" + p.getString("userId", "") + "/user_info", null);
    }

    String controls(String deviceId) throws Exception {
        return web("v1/device/" + deviceId + "/ctrls_library", null);
    }

    String command(String deviceId, String type, int value) throws Exception {
        return web("v1/device/" + deviceId + "/set_param",
                new JSONObject().put("type", type).put(type, value).toString());
    }

    private String web(String path, String body) throws Exception {
        String cookie = p.getString("cookie", "");
        if (cookie.isEmpty()) throw new IOException("Сначала нажмите «Войти»");
        return read(open(WEB + path, body, "application/json", cookie));
    }

    private JSONObject http(String url, String body, String type, String token) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        if (token != null) c.setRequestProperty("token", token);
        send(c, body, type);
        return new JSONObject(read(c));
    }

    private HttpURLConnection open(String url, String body, String type, String cookie) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        if (cookie != null) c.setRequestProperty("Cookie", cookie);
        send(c, body, type);
        return c;
    }

    private static void send(HttpURLConnection c, String body, String type) throws IOException {
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        if (body == null) return;
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", type);
        try (OutputStream o = c.getOutputStream()) { o.write(body.getBytes(StandardCharsets.UTF_8)); }
    }

    private static String read(HttpURLConnection c) throws IOException {
        int status = c.getResponseCode();
        InputStream in = status < 400 ? c.getInputStream() : c.getErrorStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (in != null) try (InputStream i = in) {
            byte[] b = new byte[4096];
            for (int n; (n = i.read(b)) > 0; ) out.write(b, 0, n);
        }
        String s = out.toString("UTF-8");
        if (status >= 400) throw new IOException("HTTP " + status + ": " + s);
        return s;
    }

    private static JSONObject desc(JSONObject r) throws Exception {
        // state: 1 - успех; иначе в desc лежит причина (капча, SMS и т.п.)
        if (r.getInt("state") != 1) throw new IOException("Ответ StarLine: " + r);
        return r.getJSONObject("desc");
    }

    private static String enc(String s) throws Exception { return URLEncoder.encode(s, "UTF-8"); }

    private static String hash(String alg, String s) throws Exception {
        StringBuilder h = new StringBuilder();
        for (byte b : MessageDigest.getInstance(alg).digest(s.getBytes(StandardCharsets.UTF_8)))
            h.append(String.format("%02x", b));
        return h.toString();
    }
}
