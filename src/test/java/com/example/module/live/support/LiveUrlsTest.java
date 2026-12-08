package com.example.module.live.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.live.config.LiveProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 直播地址拼装与开关判定（题目需求 3.3） */
class LiveUrlsTest {

    @Test
    @DisplayName("默认关闭：未配置地址时不可用")
    void disabledByDefault() {
        LiveProperties properties = new LiveProperties();

        assertFalse(LiveUrls.configured(properties), "默认应不可用");
    }

    @Test
    @DisplayName("开关打开但地址缺失：仍判为不可用（避免拼出半截地址）")
    void requiresBothUrls() {
        LiveProperties properties = new LiveProperties();
        properties.setEnabled(true);
        properties.setRtmpBaseUrl("rtmp://127.0.0.1:1935/live");

        assertFalse(LiveUrls.configured(properties));
    }

    @Test
    @DisplayName("推流与观看地址：按 trial-{id} 生成，前缀末尾斜杠被归一化")
    void buildsUrls() {
        LiveProperties properties = new LiveProperties();
        properties.setEnabled(true);
        properties.setRtmpBaseUrl("rtmp://127.0.0.1:1935/live/");
        properties.setHlsBaseUrl("http://127.0.0.1:8088/live/");

        assertTrue(LiveUrls.configured(properties));
        assertEquals("trial-12", LiveUrls.streamName(12L));
        assertEquals("rtmp://127.0.0.1:1935/live/trial-12", LiveUrls.rtmpPushUrl(properties, 12L));
        assertEquals("http://127.0.0.1:8088/live/trial-12.m3u8", LiveUrls.hlsUrl(properties, 12L));
    }
}
