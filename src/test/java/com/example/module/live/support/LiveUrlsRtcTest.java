package com.example.module.live.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.example.module.live.config.LiveProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 浏览器一键开播（WHIP 地址）与观看页地址拼装 */
class LiveUrlsRtcTest {

    private LiveProperties properties() {
        LiveProperties properties = new LiveProperties();
        properties.setEnabled(true);
        properties.setRtmpBaseUrl("rtmp://127.0.0.1:1935/live/");
        properties.setHlsBaseUrl("http://127.0.0.1:8088/live/");
        properties.setSrsApiBaseUrl("http://127.0.0.1:1985/");
        return properties;
    }

    @Test
    @DisplayName("WHIP 推流地址：由 SRS API 地址 + 应用名 + 流名 + 令牌查询串组成")
    void buildsWhipUrl() {
        String url = LiveUrls.whipUrl(properties(), 12L, "exp=99&token=abc");

        assertEquals(
                "http://127.0.0.1:1985/rtc/v1/whip/?app=live&stream=trial-12&exp=99&token=abc",
                url);
        assertEquals(
                "http://127.0.0.1:1985/rtc/v1/whip/?app=live&stream=trial-12",
                LiveUrls.whipUrl(properties(), 12L, null));
        assertEquals(
                "http://127.0.0.1:1985/rtc/v1/whip/?app=live&stream=trial-12",
                LiveUrls.whipUrl(properties(), 12L, " "));
    }

    @Test
    @DisplayName("观看页地址：未配置公网前缀时取 HLS 地址同源，配置后使用公网前缀")
    void buildsWatchUrl() {
        LiveProperties properties = properties();

        assertEquals(
                "http://127.0.0.1:8088/watch/index.html?stream=trial-12",
                LiveUrls.watchUrl(properties, 12L));

        properties.setPublicWatchBaseUrl("https://abc-def.tunnelmole.net/");
        assertEquals(
                "https://abc-def.tunnelmole.net/watch/index.html?stream=trial-12",
                LiveUrls.watchUrl(properties, 12L));
    }

    @Test
    @DisplayName("观看页地址：HLS 前缀缺失且未配置公网前缀时返回 null")
    void watchUrlWithoutAnyBase() {
        LiveProperties properties = new LiveProperties();

        assertNull(LiveUrls.watchUrl(properties, 12L));
    }
}
