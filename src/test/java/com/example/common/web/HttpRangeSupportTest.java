package com.example.common.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.example.common.web.HttpRangeSupport.ByteRange;
import com.example.common.web.HttpRangeSupport.Result;
import com.example.common.web.HttpRangeSupport.Status;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link HttpRangeSupport} 单区间解析单元测试（RFC 7233 §2.1） */
class HttpRangeSupportTest {

    /** 测试基准：4KB 文件 */
    private static final long LENGTH = 4096L;

    private static Result parse(String header) {
        return HttpRangeSupport.parse(header, LENGTH);
    }

    private static void assertRange(String header, long start, long end) {
        Result result = parse(header);
        assertEquals(Status.SATISFIABLE, result.status(), header);
        assertEquals(new ByteRange(start, end), result.range(), header);
    }

    private static void assertUnsatisfiable(String header) {
        Result result = parse(header);
        assertEquals(Status.UNSATISFIABLE, result.status(), header);
        assertNull(result.range(), header);
    }

    @Test
    @DisplayName("无 Range 头 → NONE，按 200 返回全量")
    void noHeader() {
        assertEquals(Status.NONE, parse(null).status());
        assertEquals(Status.NONE, parse("   ").status());
    }

    @Test
    @DisplayName("bytes=0-1023 → 命中前 1KB 片段")
    void closedRange() {
        assertRange("bytes=0-1023", 0, 1023);
    }

    @Test
    @DisplayName("bytes=1024- → 从 1024 到文件末尾")
    void openEndedRange() {
        assertRange("bytes=1024-", 1024, LENGTH - 1);
    }

    @Test
    @DisplayName("bytes=-1024 → 末尾 1KB 后缀区间")
    void suffixRange() {
        assertRange("bytes=-1024", LENGTH - 1024, LENGTH - 1);
    }

    @Test
    @DisplayName("bytes=-99999 → 后缀超过总长时退化为全量")
    void oversizedSuffix() {
        assertRange("bytes=-99999", 0, LENGTH - 1);
    }

    @Test
    @DisplayName("bytes=2048-1024（起点大于终点）→ 416")
    void startGreaterThanEnd() {
        assertUnsatisfiable("bytes=2048-1024");
    }

    @Test
    @DisplayName("bytes=4096-（起点等于总长，越界）→ 416")
    void startBeyondLength() {
        assertUnsatisfiable("bytes=4096-");
        assertUnsatisfiable("bytes=9999-");
    }

    @Test
    @DisplayName("bytes=4000-9999（终点越界）→ 截断到文件末尾")
    void endBeyondLengthTruncated() {
        assertRange("bytes=4000-9999", 4000, LENGTH - 1);
    }

    @Test
    @DisplayName("多区间请求 → 有意退回 NONE，按 200 返回全量")
    void multipleRanges() {
        assertEquals(Status.NONE, parse("bytes=0-99,200-299").status());
    }

    @Test
    @DisplayName("非法单位 items=0-1 → NONE（忽略 Range）")
    void unsupportedUnit() {
        assertEquals(Status.NONE, parse("items=0-1").status());
    }

    @Test
    @DisplayName("非法字符串 / 缺失分隔符 → 416")
    void malformedHeader() {
        assertUnsatisfiable("bytes=abc-def");
        assertUnsatisfiable("bytes=");
        assertUnsatisfiable("bytes=-");
        assertUnsatisfiable("bytes=0");
        assertUnsatisfiable("bytes=1.5-2");
    }

    @Test
    @DisplayName("contentLength=0 → 任何 Range 都不可满足")
    void emptyFileAlwaysUnsatisfiable() {
        assertEquals(Status.UNSATISFIABLE, HttpRangeSupport.parse("bytes=0-", 0).status());
        assertEquals(Status.UNSATISFIABLE, HttpRangeSupport.parse(null, 0).status());
    }
}
