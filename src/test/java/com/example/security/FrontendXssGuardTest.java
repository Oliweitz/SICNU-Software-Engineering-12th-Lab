package com.example.security;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 前端 XSS 回归守卫（见 docs/安全漏洞检测报告.md 3.9）
 *
 * <p>安全决策：API 返回原文、不做服务端 HTML 转义，依赖 Vue 模板插值默认转义与 CSP。 该决策成立的前提是前端永不使用 v-html / innerHTML
 * 渲染不可信内容，本测试将该约束固化到 CI。
 */
class FrontendXssGuardTest {

    private static final Path FRONTEND_SRC = Path.of("frontend", "src");

    /** 命中即视为引入原始 HTML 渲染能力 */
    private static final List<Pattern> FORBIDDEN =
            List.of(
                    Pattern.compile("v-html", Pattern.CASE_INSENSITIVE),
                    Pattern.compile("\\binnerHTML\\b"),
                    Pattern.compile("dangerouslySetInnerHTML"));

    @Test
    @DisplayName("frontend/src 不得使用 v-html / innerHTML 渲染不可信内容")
    void frontendDoesNotUseRawHtmlRendering() throws IOException {
        assertTrue(Files.isDirectory(FRONTEND_SRC), "未找到 frontend/src，测试需在项目根目录运行");

        List<String> offenders;
        try (Stream<Path> files = Files.walk(FRONTEND_SRC)) {
            offenders =
                    files.filter(Files::isRegularFile)
                            .filter(FrontendXssGuardTest::isFrontendSource)
                            .filter(FrontendXssGuardTest::containsForbidden)
                            .map(Path::toString)
                            .sorted()
                            .toList();
        }

        assertTrue(
                offenders.isEmpty(),
                "以下前端文件使用了原始 HTML 渲染，违反安全报告 3.9 约定（如确需富文本请先引入白名单清洗）：" + offenders);
    }

    private static boolean isFrontendSource(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".vue")
                || name.endsWith(".js")
                || name.endsWith(".ts")
                || name.endsWith(".jsx")
                || name.endsWith(".tsx");
    }

    private static boolean containsForbidden(Path file) {
        try {
            String content = Files.readString(file, StandardCharsets.UTF_8);
            return FORBIDDEN.stream().anyMatch(pattern -> pattern.matcher(content).find());
        } catch (IOException e) {
            throw new IllegalStateException("读取前端源文件失败: " + file, e);
        }
    }
}
