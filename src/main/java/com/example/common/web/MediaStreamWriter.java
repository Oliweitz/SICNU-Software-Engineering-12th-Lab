package com.example.common.web;

import com.example.common.BizException;
import com.example.common.ResultCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

/**
 * 媒体 / 附件流式输出（支持 HTTP Range 与中文文件名）
 *
 * <p>为什么不用 Spring 的 {@code ResourceRegion} 或 {@code ResponseEntity<Resource>}：
 *
 * <ul>
 *   <li>{@code ResourceRegionHttpMessageConverter} 只要写出片段就无条件附加 {@code Content-Range}， 使得普通 200
 *       全量响应也带上范围头，浏览器 / 播放器行为不可预期；
 *   <li>直接写 {@code HttpServletResponse} 才能保证「状态码 + 头 + 体」三者在同一处、按 RFC 7233 严格互斥（200 全量 / 206 片段 /
 *       416 不可满足），并支持 {@code HEAD} 只回头不回体。
 * </ul>
 *
 * <p>安全：统一追加 {@code X-Content-Type-Options: nosniff}，避免浏览器把伪装成图片 / 音视频的内容按脚本解析。
 */
@Slf4j
@Component
public class MediaStreamWriter {

    /** 流式拷贝缓冲：8KB 与常见磁盘块大小匹配，兼顾内存占用与系统调用次数 */
    private static final int BUFFER_SIZE = 8 * 1024;

    /**
     * 按 Range 语义把文件写入响应
     *
     * @param request 用于读取 {@code Range} 头与请求方法（HEAD 判断）
     * @param response 目标响应；输出流由本方法获取并 flush，不负责 close
     * @param file 待输出的物理文件，必须是已做路径穿越校验的可读文件
     * @param contentType 内容类型，空值时退化为 {@code application/octet-stream}
     * @param fileName 展示给用户的文件名，按 UTF-8 编码写入 {@code Content-Disposition}
     * @param inline {@code true} 用 {@code inline}（可播放），{@code false} 用 {@code attachment}（下载保存）
     * @throws IOException 写响应体失败（客户端提前断开等）
     * @throws BizException 文件不存在或不可读（在取输出流之前抛出，保证能回标准错误响应）
     */
    public void write(
            HttpServletRequest request,
            HttpServletResponse response,
            Path file,
            String contentType,
            String fileName,
            boolean inline)
            throws IOException {
        if (file == null || !Files.isRegularFile(file) || !Files.isReadable(file)) {
            throw new BizException(ResultCode.NOT_FOUND, "文件不存在");
        }
        long total = Files.size(file);

        response.setHeader(HttpHeaders.ACCEPT_RANGES, "bytes");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setContentType(
                contentType == null || contentType.isBlank()
                        ? MediaType.APPLICATION_OCTET_STREAM_VALUE
                        : contentType);
        response.setHeader(
                HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.builder(inline ? "inline" : "attachment")
                        .filename(fileName, StandardCharsets.UTF_8)
                        .build()
                        .toString());

        HttpRangeSupport.Result range =
                HttpRangeSupport.parse(request.getHeader(HttpHeaders.RANGE), total);
        switch (range.status()) {
            case NONE -> writeFull(request, response, file, total);
            case SATISFIABLE -> writeRange(request, response, file, range.range(), total);
            case UNSATISFIABLE -> writeUnsatisfiable(response, total);
        }
    }

    /** 200：全量输出，{@code Content-Length} 为文件大小 */
    private void writeFull(
            HttpServletRequest request, HttpServletResponse response, Path file, long total)
            throws IOException {
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentLengthLong(total);
        if (isHead(request)) {
            return;
        }
        try (InputStream in = Files.newInputStream(file)) {
            OutputStream out = response.getOutputStream();
            byte[] buffer = new byte[BUFFER_SIZE];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            out.flush();
        }
    }

    /** 206：只输出命中区间，{@code Content-Range} 声明片段位置与总长 */
    private void writeRange(
            HttpServletRequest request,
            HttpServletResponse response,
            Path file,
            HttpRangeSupport.ByteRange range,
            long total)
            throws IOException {
        long start = range.start();
        long length = range.length();
        response.setStatus(HttpServletResponse.SC_PARTIAL_CONTENT);
        response.setHeader(
                HttpHeaders.CONTENT_RANGE, "bytes " + start + "-" + range.end() + "/" + total);
        response.setContentLengthLong(length);
        if (isHead(request)) {
            return;
        }
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            raf.seek(start);
            OutputStream out = response.getOutputStream();
            byte[] buffer = new byte[BUFFER_SIZE];
            long remaining = length;
            while (remaining > 0) {
                int read = raf.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                if (read < 0) {
                    // 文件在读取过程中被截断：已声明的 Content-Length 无法满足，只能提前结束
                    log.warn("Range 输出提前结束：path={}, remain={}", file, remaining);
                    break;
                }
                out.write(buffer, 0, read);
                remaining -= read;
            }
            out.flush();
        }
    }

    /** 416：无响应体，只声明整个文件长度，便于客户端重新协商 */
    private void writeUnsatisfiable(HttpServletResponse response, long total) {
        response.setStatus(HttpServletResponse.SC_REQUESTED_RANGE_NOT_SATISFIABLE);
        response.setHeader(HttpHeaders.CONTENT_RANGE, "bytes */" + total);
        response.setContentLengthLong(0);
    }

    /** HEAD 请求只要响应头，不能写 body（否则容器会忽略体但可能报连接异常） */
    private boolean isHead(HttpServletRequest request) {
        return "HEAD".equalsIgnoreCase(request.getMethod());
    }
}
