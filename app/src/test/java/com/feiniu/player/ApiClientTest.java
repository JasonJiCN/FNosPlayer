package com.feiniu.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Pure-JVM checks for URL normalization, hashes and the authx header format. */
public class ApiClientTest {
    @Test
    public void normalizesServerAddresses() {
        String loginUrl = "https://nas.bcifan.online:4667/v/login"
                + "?redirect_uri=https%3A%2F%2Fnas.bcifan.online%3A4667%2Fv";
        assertEquals("https://nas.bcifan.online:4667", ApiClient.normalizeServer(loginUrl));
        assertEquals("https://nas.bcifan.online:4667", ApiClient.normalizeServer("nas.bcifan.online:4667"));
        assertEquals("https://nas.bcifan.online:4667", ApiClient.normalizeServer("https://nas.bcifan.online:4667/v/"));
        assertEquals("http://192.168.1.10:5667", ApiClient.normalizeServer("http://192.168.1.10:5667/"));
        assertEquals("", ApiClient.normalizeServer("   "));
        assertTrue(ApiClient.isValidServer("https://nas.bcifan.online:4667"));
        assertFalse(ApiClient.isValidServer("not a url"));
        assertFalse(ApiClient.isValidServer(""));
    }

    @Test
    public void hashesMatchKnownVectors() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", ApiClient.md5(""));
        assertEquals("e10adc3949ba59abbe56e057f20f883e", ApiClient.md5("123456"));
        assertEquals("8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92",
                ApiClient.sha256("123456"));
    }

    @Test
    public void authHeaderMatchesBrowserFormat() {
        String header = ApiClient.buildAuthHeader("GET", "/v/api/v1/user/info", "", null);
        assertTrue(header.matches("nonce=\\d{6}&timestamp=\\d{13}&sign=[0-9a-f]{32}"));
        String post = ApiClient.buildAuthHeader("POST", "/v/api/v1/item/list", null, "{\"page\":1}");
        assertTrue(post.matches("nonce=\\d{6}&timestamp=\\d{13}&sign=[0-9a-f]{32}"));
    }
}
