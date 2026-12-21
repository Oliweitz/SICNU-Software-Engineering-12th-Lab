package com.example.common.web;

/**
 * 单区间 HTTP Range 解析（RFC 7233 §2.1）
 *
 * <p>纯函数、无框架依赖，便于单元测试。把「解析意图」与「写响应」拆开，{@link MediaStreamWriter} 只负责按结果输出。
 *
 * <p><b>本实现的有意简化</b>（均为 RFC 允许的服务端取舍）：
 *
 * <ol>
 *   <li>只支持单区间；请求带逗号（多区间）时退回 200 全量响应，不实现 {@code multipart/byteranges}。
 *   <li>单位不是 {@code bytes} 时忽略 Range 头，返回 {@link Status#NONE}（RFC 7233 允许忽略无法识别的单位）。
 *   <li>语法错误、越界等情况一律视为不可满足，由调用方回 416，而不是抛异常，避免污染业务异常链。
 * </ol>
 */
public final class HttpRangeSupport {

    /** 区间单位（RFC 7233 目前唯一注册单位） */
    private static final String UNIT_BYTES = "bytes";

    private HttpRangeSupport() {}

    /**
     * 字节区间，闭区间：{@code [start, end]}，两端均包含
     *
     * @param start 起始偏移（从 0 开始）
     * @param end 结束偏移（包含），恒 ≥ {@code start}
     */
    public record ByteRange(long start, long end) {

        /** 区间覆盖的字节数，用于 {@code Content-Length} */
        public long length() {
            return end - start + 1;
        }
    }

    /** 解析结论：决定响应状态码 */
    public enum Status {

        /** 无 Range 头、单位不识别或多区间：按 200 返回全量 */
        NONE,

        /** 区间合法：按 206 返回片段 */
        SATISFIABLE,

        /** 区间不可满足：按 416 返回，响应头为 {@code Content-Range: bytes 星号斜杠总长} */
        UNSATISFIABLE
    }

    /**
     * 解析结果
     *
     * @param status 结论
     * @param range 命中区间；仅 {@link Status#SATISFIABLE} 时非 {@code null}
     */
    public record Result(Status status, ByteRange range) {}

    /**
     * 解析 {@code Range} 请求头
     *
     * <p>支持的三种写法（其余视为格式错误 → 不可满足）：
     *
     * <ul>
     *   <li>{@code bytes=a-b}：闭合区间，{@code a>b} 不可满足；{@code b} 越界则截断到 {@code contentLength-1}
     *   <li>{@code bytes=a-}：从 {@code a} 到末尾；{@code a>=contentLength} 不可满足
     *   <li>{@code bytes=-n}：末尾 n 字节（后缀区间）；{@code n>=contentLength} 退化为全量
     * </ul>
     *
     * @param rangeHeader 原始 Range 头，可为 {@code null}
     * @param contentLength 文件总字节数；≤0 时任何区间都不可满足
     * @return 解析结论，永不为 {@code null}
     */
    public static Result parse(String rangeHeader, long contentLength) {
        if (contentLength <= 0) {
            return new Result(Status.UNSATISFIABLE, null);
        }
        if (rangeHeader == null || rangeHeader.isBlank()) {
            return new Result(Status.NONE, null);
        }
        String value = rangeHeader.trim();
        int equals = value.indexOf('=');
        if (equals < 0) {
            return new Result(Status.UNSATISFIABLE, null);
        }
        if (!UNIT_BYTES.equalsIgnoreCase(value.substring(0, equals).trim())) {
            // 例如 items=0-1：单位不支持时按 RFC 忽略 Range，不影响整体可用性
            return new Result(Status.NONE, null);
        }
        String spec = value.substring(equals + 1).trim();
        if (spec.indexOf(',') >= 0) {
            // 多区间需 multipart/byteranges 响应体，这里有意不实现，退回全量
            return new Result(Status.NONE, null);
        }
        int dash = spec.indexOf('-');
        if (dash < 0) {
            return new Result(Status.UNSATISFIABLE, null);
        }
        String startText = spec.substring(0, dash).trim();
        String endText = spec.substring(dash + 1).trim();

        if (startText.isEmpty()) {
            return parseSuffix(endText, contentLength);
        }
        Long start = parseNonNegative(startText);
        if (start == null || start >= contentLength) {
            return new Result(Status.UNSATISFIABLE, null);
        }
        if (endText.isEmpty()) {
            return satisfied(start, contentLength - 1);
        }
        Long end = parseNonNegative(endText);
        if (end == null || end < start) {
            return new Result(Status.UNSATISFIABLE, null);
        }
        // 末位越界不报错，按 RFC 截断到文件末尾
        return satisfied(start, Math.min(end, contentLength - 1));
    }

    /** 后缀区间 {@code bytes=-n}：取末尾 n 字节 */
    private static Result parseSuffix(String suffixText, long contentLength) {
        Long suffix = parseNonNegative(suffixText);
        if (suffix == null || suffix <= 0) {
            return new Result(Status.UNSATISFIABLE, null);
        }
        if (suffix >= contentLength) {
            return satisfied(0, contentLength - 1);
        }
        return satisfied(contentLength - suffix, contentLength - 1);
    }

    private static Result satisfied(long start, long end) {
        return new Result(Status.SATISFIABLE, new ByteRange(start, end));
    }

    /** 仅接受纯 ASCII 数字，避免 {@code +1}、{@code 1.0}、空格等宽松解析 */
    private static Long parseNonNegative(String text) {
        if (text.isEmpty()) {
            return null;
        }
        for (int i = 0; i < text.length(); i++) {
            char currentChar = text.charAt(i);
            if (currentChar < '0' || currentChar > '9') {
                return null;
            }
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            // 超出 long 范围（如 99999999999999999999999）同样视为格式错误
            return null;
        }
    }
}
