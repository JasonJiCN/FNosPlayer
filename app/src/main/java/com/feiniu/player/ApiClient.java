package com.feiniu.player;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.net.ssl.SSLException;

/**
 * Minimal client for the fnOS / Feiniu media web API.
 *
 * <p>The web frontend signs every request with an {@code authx} header:
 * {@code nonce=...&timestamp=...&sign=md5(secret_path_nonce_timestamp_bodyHash_apiKey)}.
 * POST bodies are hashed as sent; GET requests hash the decoded, sorted query string.
 * Keeping the exact body string used for the signature is important.</p>
 */
public class ApiClient {
    public static final String DEFAULT_SERVER = "https://nas.bcifan.online:4667";
    public static final String DEFAULT_USERNAME = "jason";

    private static final String SIGN_SECRET = "NDzZTVxnRKP8Z0jXg1VAMonaG8akvh";
    private static final String SIGN_API_KEY = "16CCEB3D-AB42-077D-36A1-F355324E4237";
    public static final String CLIENT_NAME = "web";
    public static final String CLIENT_VERSION = "640";

    private static final int CONNECT_TIMEOUT_MS = 12000;
    private static final int READ_TIMEOUT_MS = 25000;
    private static final int PAGE_SIZE = 100;

    private final String baseUrl;
    private final String token;

    public ApiClient(String baseUrl, String token) {
        this.baseUrl = normalizeServer(baseUrl);
        this.token = token == null ? "" : token.trim();
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public String getToken() {
        return token;
    }

    /** Accepts a bare host, a server origin, or the full /v/login URL pasted from a browser. */
    public static String normalizeServer(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return "";
        }
        int loginIndex = s.indexOf("/v/login");
        if (loginIndex > 0) {
            s = s.substring(0, loginIndex);
        }
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            s = "https://" + s;
        }
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        if (s.endsWith("/v")) {
            s = s.substring(0, s.length() - 2);
        }
        return s;
    }

    public static boolean isValidServer(String normalized) {
        if (normalized == null || normalized.isEmpty()) {
            return false;
        }
        try {
            URL url = new URL(normalized);
            String protocol = url.getProtocol();
            return ("http".equals(protocol) || "https".equals(protocol))
                    && url.getHost() != null && !url.getHost().isEmpty();
        } catch (MalformedURLException e) {
            return false;
        }
    }

    // ---------------------------------------------------------------------
    // Public API
    // ---------------------------------------------------------------------

    /** Logs in and returns the session token. */
    public String login(String username, String password) throws ApiException {
        if (username == null || username.trim().isEmpty()) {
            throw new ApiException("请输入用户名", 0);
        }
        if (password == null || password.isEmpty()) {
            throw new ApiException("请输入密码", 0);
        }
        JSONObject body = new JSONObject();
        try {
            body.put("username", username.trim());
            body.put("password", sha256(password));
            body.put("app_name", "trimemedia-web");
        } catch (JSONException e) {
            throw new ApiException("构造登录请求失败", e);
        }
        JSONObject response = request("POST", "/v/api/v2/user/loginByPassword", null, body, false);
        JSONObject data = response.optJSONObject("data");
        String newToken = data == null ? "" : data.optString("token", "");
        if (newToken.isEmpty()) {
            throw new ApiException("登录成功但服务器未返回登录凭证", 0);
        }
        return newToken;
    }

    public JSONObject getUserInfo() throws ApiException {
        return request("GET", "/v/api/v1/user/info", null, null, true);
    }

    public List<Library> getLibraries() throws ApiException {
        JSONObject response = request("GET", "/v/api/v1/mediadb/list", null, null, true);
        JSONArray array = response.optJSONArray("data");
        List<Library> result = new ArrayList<>();
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o != null) {
                    result.add(Library.fromJson(o));
                }
            }
        }
        return result;
    }

    // ---------------------------------------------------------------------
    // Server-side favorites (the logged-in user's online favorites)
    // ---------------------------------------------------------------------

    /** Loads every favorite of the logged-in account from /v/api/v1/favorite/list. */
    public List<FavoriteItem> getFavorites() throws ApiException {
        List<FavoriteItem> result = new ArrayList<>();
        int page = 1;
        int total = Integer.MAX_VALUE;
        while (page <= 50) {
            JSONObject body = new JSONObject();
            put(body, "page", page);
            put(body, "page_size", PAGE_SIZE);
            JSONObject response = request("POST", "/v/api/v1/favorite/list", null, body, true);
            JSONObject data = response.optJSONObject("data");
            if (data == null) {
                break;
            }
            total = data.optInt("total", 0);
            JSONArray list = data.optJSONArray("list");
            if (list == null || list.length() == 0) {
                break;
            }
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                MediaItem item = MediaItem.fromJson(o);
                if (!item.guid.isEmpty()) {
                    result.add(new FavoriteItem(item.guid, item.title, item.type, item.poster));
                }
            }
            if (result.size() >= total) {
                break;
            }
            page++;
        }
        return result;
    }

    /** Reads the authoritative favorite flag of one item from the server. */
    public boolean getItemFavoriteState(String itemGuid) throws ApiException {
        JSONObject response = request("GET", "/v/api/v1/item/" + encode(itemGuid), null, null, true);
        JSONObject data = response.optJSONObject("data");
        if (data == null) {
            throw new ApiException("服务器未返回该条目的收藏状态", 0);
        }
        return data.optInt("is_favorite", 0) == 1;
    }

    /** Adds a favorite to the logged-in account: PUT /v/api/v1/item/favorite. */
    public void addFavorite(String itemGuid) throws ApiException {
        JSONObject body = new JSONObject();
        put(body, "item_guid", itemGuid);
        request("PUT", "/v/api/v1/item/favorite", null, body, true);
    }

    /** Removes a favorite from the logged-in account: DELETE /v/api/v1/item/favorite. */
    public void removeFavorite(String itemGuid) throws ApiException {
        JSONObject body = new JSONObject();
        put(body, "item_guid", itemGuid);
        request("DELETE", "/v/api/v1/item/favorite", null, body, true);
    }

    /**
     * Lists one directory level.
     *
     * @param ancestorGuid library guid when listing a library root, otherwise null
     * @param parentGuid   directory / season guid when listing inside a level, otherwise null
     */
    public ItemPage getItems(String ancestorGuid, String parentGuid, int page) throws ApiException {
        JSONObject body = buildItemsBody(ancestorGuid, parentGuid, page, ancestorGuid != null);
        JSONObject response = request("POST", "/v/api/v1/item/list", null, body, true);
        JSONObject data = response.optJSONObject("data");
        ItemPage result = parseItemPage(data);
        // Some libraries contain types outside the default root filter; fall back to an unfiltered list.
        if (ancestorGuid != null && result.total == 0 && result.items.isEmpty()) {
            JSONObject fallback = buildItemsBody(ancestorGuid, parentGuid, page, false);
            JSONObject retry = request("POST", "/v/api/v1/item/list", null, fallback, true);
            result = parseItemPage(retry.optJSONObject("data"));
        }
        return result;
    }

    /**
     * Resolves metadata + a fresh HLS playback URL for an item (Video, Episode, Movie or even a
     * TV/Season whose play info points at the first episode).
     */
    public PlaybackData buildPlayback(String itemGuid) throws ApiException {
        JSONObject infoBody = new JSONObject();
        put(infoBody, "item_guid", itemGuid);
        JSONObject infoResponse = request("POST", "/v/api/v1/play/info", null, infoBody, true);
        JSONObject info = infoResponse.optJSONObject("data");
        if (info == null) {
            throw new ApiException("服务器未返回播放信息", 0);
        }
        String playGuid = info.optString("guid", itemGuid);
        String mediaGuid = info.optString("media_guid", "");
        String videoGuid = info.optString("video_guid", "");
        String audioGuid = info.optString("audio_guid", "");
        if (mediaGuid.isEmpty() || videoGuid.isEmpty() || audioGuid.isEmpty()) {
            throw new ApiException("该条目暂不支持播放（缺少媒体流信息）", 0);
        }

        JSONObject item = info.optJSONObject("item");
        PlaybackData result = new PlaybackData();
        result.guid = itemGuid;
        result.title = item == null ? "" : item.optString("title", "");
        if (result.title.isEmpty()) {
            result.title = item == null ? "" : item.optString("file_name", "");
        }
        result.type = item == null ? info.optString("type", "") : item.optString("type", info.optString("type", ""));
        result.poster = MediaItem.extractPoster(item);
        result.durationSec = item == null ? 0 : item.optLong("duration", 0);
        long ts = Math.max(0, info.optLong("ts", 0));
        if (result.durationSec > 0 && ts >= result.durationSec) {
            ts = 0;
        }
        result.resumePositionMs = ts * 1000L;

        String resolution = "Others";
        int channels = 2;
        try {
            JSONObject streamResponse = request("GET",
                    "/v/api/v1/stream/list/" + encode(playGuid), null, null, true);
            JSONObject streams = streamResponse.optJSONObject("data");
            if (streams != null) {
                JSONArray videos = streams.optJSONArray("video_streams");
                if (videos != null && videos.length() > 0) {
                    JSONObject video = videos.optJSONObject(0);
                    if (video != null) {
                        String r = video.optString("resolution_type", "");
                        if (!r.isEmpty()) {
                            resolution = r;
                        }
                    }
                }
                JSONArray audios = streams.optJSONArray("audio_streams");
                if (audios != null && audios.length() > 0) {
                    JSONObject audio = audios.optJSONObject(0);
                    if (audio != null) {
                        int c = audio.optInt("channels", 2);
                        if (c > 0) {
                            channels = c;
                        }
                    }
                }
            }
        } catch (ApiException e) {
            if (e.isSessionExpired()) {
                throw e;
            }
            // Stream details are only needed to choose the transcode profile; the default works.
        }

        JSONObject playBody = new JSONObject();
        put(playBody, "media_guid", mediaGuid);
        put(playBody, "video_guid", videoGuid);
        put(playBody, "audio_guid", audioGuid);
        put(playBody, "subtitle_guid", "");
        put(playBody, "video_encoder", "h264");
        put(playBody, "audio_encoder", "aac");
        put(playBody, "resolution", resolution);
        put(playBody, "bitrate", 0);
        put(playBody, "startTimestamp", 0);
        put(playBody, "channels", channels);
        JSONObject playResponse = request("POST", "/v/api/v1/play/play", null, playBody, true);
        JSONObject playData = playResponse.optJSONObject("data");
        String playLink = playData == null ? "" : playData.optString("play_link", "");
        if (playLink.isEmpty()) {
            throw new ApiException("服务器未返回播放地址，请稍后重试", 0);
        }
        result.playLink = playLink;
        result.fullUrl = absoluteUrl(playLink);
        return result;
    }

    /** URL for a poster, served by the NAS and requiring the Authorization header. */
    public String imageUrl(String posterPath, int width) {
        if (posterPath == null || posterPath.isEmpty()) {
            return null;
        }
        if (posterPath.startsWith("http://") || posterPath.startsWith("https://")) {
            return posterPath;
        }
        String p = posterPath.startsWith("/") ? posterPath : "/" + posterPath;
        return baseUrl + "/v/api/v1/sys/img" + p + "?w=" + width;
    }

    public String absoluteUrl(String path) {
        if (path == null) {
            return "";
        }
        if (path.startsWith("http://") || path.startsWith("https://")) {
            return path;
        }
        return baseUrl + (path.startsWith("/") ? path : "/" + path);
    }

    // ---------------------------------------------------------------------
    // Item list helpers
    // ---------------------------------------------------------------------

    private JSONObject buildItemsBody(String ancestorGuid, String parentGuid, int page, boolean rootFilter)
            throws ApiException {
        JSONObject body = new JSONObject();
        try {
            if (ancestorGuid != null) {
                body.put("ancestor_guid", ancestorGuid);
                if (rootFilter) {
                    JSONObject tags = new JSONObject();
                    JSONArray types = new JSONArray();
                    types.put("Movie");
                    types.put("TV");
                    types.put("Directory");
                    types.put("Video");
                    tags.put("type", types);
                    body.put("tags", tags);
                    body.put("exclude_grouped_video", 1);
                    body.put("sort_type", "Desc");
                }
            } else {
                body.put("parent_guid", parentGuid == null ? "" : parentGuid);
            }
            body.put("page", page);
            body.put("page_size", PAGE_SIZE);
        } catch (JSONException e) {
            throw new ApiException("构造目录请求失败", e);
        }
        return body;
    }

    private ItemPage parseItemPage(JSONObject data) {
        ItemPage page = new ItemPage();
        if (data == null) {
            return page;
        }
        page.total = data.optInt("total", 0);
        JSONArray list = data.optJSONArray("list");
        if (list != null) {
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.optJSONObject(i);
                if (o != null) {
                    page.items.add(MediaItem.fromJson(o));
                }
            }
        }
        if (page.total < page.items.size()) {
            page.total = page.items.size();
        }
        return page;
    }

    public static class ItemPage {
        public final List<MediaItem> items = new ArrayList<>();
        public int total;
    }

    // ---------------------------------------------------------------------
    // HTTP + signing
    // ---------------------------------------------------------------------

    private JSONObject request(String method, String path, Map<String, String> query,
                               JSONObject body, boolean authorized) throws ApiException {
        String queryString = buildQueryString(query);
        String bodyString = body == null ? "" : body.toString();
        String urlString = baseUrl + path + (queryString.isEmpty() ? "" : "?" + queryString);
        HttpURLConnection connection = null;
        try {
            URL url = new URL(urlString);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestMethod(method);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("X-Trim-Client", CLIENT_NAME);
            connection.setRequestProperty("X-Trim-Client-Version", CLIENT_VERSION);
            connection.setRequestProperty("authx", buildAuthHeader(method, path, queryString, bodyString));
            if (authorized && !token.isEmpty()) {
                connection.setRequestProperty("Authorization", token);
            }
            if (body != null) {
                byte[] bytes = bodyString.getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(bytes);
                }
            } else {
                connection.setDoOutput(false);
            }

            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 400
                    ? connection.getInputStream() : connection.getErrorStream();
            String text = stream == null ? "" : readFully(stream);
            if (text.isEmpty()) {
                throw new ApiException("服务器返回空响应（HTTP " + status + "）", -999, status, false, null);
            }
            JSONObject json;
            try {
                json = new JSONObject(text);
            } catch (JSONException e) {
                if (status == 501) {
                    throw new ApiException("服务器接口不兼容（HTTP 501），请确认这是飞牛影视站点", -1, status, false, e);
                }
                throw new ApiException("服务器返回异常（HTTP " + status + "）", -1, status, false, e);
            }
            int code = json.optInt("code", -999);
            if (code != 0) {
                String rawMessage = json.optString("msg", json.optString("message", ""));
                throw new ApiException(friendlyMessage(code, rawMessage, status), code, status, false, null);
            }
            return json;
        } catch (ApiException e) {
            throw e;
        } catch (SocketTimeoutException e) {
            throw new ApiException("连接服务器超时，请检查网络或服务器地址后重试", 0, 0, true, e);
        } catch (UnknownHostException e) {
            throw new ApiException("无法解析服务器地址，请检查服务器地址是否正确", 0, 0, true, e);
        } catch (ConnectException e) {
            throw new ApiException("无法连接服务器，请检查地址、端口和网络", 0, 0, true, e);
        } catch (SSLException e) {
            throw new ApiException("HTTPS 安全连接失败：服务器证书不受信任，或与首次连接时不一致", 0, 0, true, e);
        } catch (MalformedURLException e) {
            throw new ApiException("服务器地址格式不正确，请检查后重试", 0, 0, true, e);
        } catch (IOException e) {
            throw new ApiException("网络请求失败：" + safeMessage(e), 0, 0, true, e);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String friendlyMessage(int code, String rawMessage, int status) {
        if (code == -15 || "Password Incorrect".equalsIgnoreCase(rawMessage)) {
            return "用户名或密码错误，请检查后重试";
        }
        if (code == -2 || "Auth Failed".equalsIgnoreCase(rawMessage)) {
            return "登录已失效，请重新登录";
        }
        if ("invalid sign".equalsIgnoreCase(rawMessage)) {
            return "服务器请求校验失败（签名错误），请稍后重试或更新应用";
        }
        if ("System busy, please retry later.".equalsIgnoreCase(rawMessage)) {
            return "服务器繁忙，请稍后重试";
        }
        if (rawMessage != null && !rawMessage.trim().isEmpty()) {
            return rawMessage.trim();
        }
        return "请求失败（错误码 " + code + "，HTTP " + status + "）";
    }

    private static String safeMessage(Throwable t) {
        String m = t.getMessage();
        return m == null || m.isEmpty() ? t.getClass().getSimpleName() : m;
    }

    private static String readFully(InputStream in) throws IOException {
        try (InputStream input = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = input.read(buffer)) != -1) {
                out.write(buffer, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String buildQueryString(Map<String, String> query) {
        if (query == null || query.isEmpty()) {
            return "";
        }
        TreeMap<String, String> sorted = new TreeMap<>(query);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : sorted.entrySet()) {
            if (entry.getValue() == null) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(encode(entry.getKey())).append('=').append(encode(entry.getValue()));
        }
        return sb.toString();
    }

    /**
     * Mirrors the browser client's authx header generation. The returned string contains the
     * nonce, millisecond timestamp and MD5 signature expected by the NAS.
     */
    static String buildAuthHeader(String method, String path, String queryString, String bodyString) {
        String contentHash;
        if ("GET".equalsIgnoreCase(method)) {
            String decoded = queryString == null ? "" : queryString;
            try {
                decoded = URLDecoder.decode(decoded, "UTF-8");
            } catch (Exception ignored) {
            }
            contentHash = md5(decoded);
        } else {
            contentHash = md5(bodyString == null ? "" : bodyString);
        }
        String nonce = String.valueOf(100000 + (int) (Math.random() * 900000));
        String timestamp = String.valueOf(System.currentTimeMillis());
        String raw = SIGN_SECRET + "_" + path + "_" + nonce + "_" + timestamp + "_"
                + contentHash + "_" + SIGN_API_KEY;
        return "nonce=" + nonce + "&timestamp=" + timestamp + "&sign=" + md5(raw);
    }

    public static String md5(String input) {
        return digest("MD5", input);
    }

    public static String sha256(String input) {
        return digest("SHA-256", input);
    }

    private static String digest(String algorithm, String input) {
        try {
            MessageDigest md = MessageDigest.getInstance(algorithm);
            byte[] bytes = md.digest((input == null ? "" : input).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Missing digest algorithm " + algorithm, e);
        }
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return value;
        }
    }

    private static void put(JSONObject object, String key, Object value) throws ApiException {
        try {
            object.put(key, value);
        } catch (JSONException e) {
            throw new ApiException("构造请求失败", e);
        }
    }
}
