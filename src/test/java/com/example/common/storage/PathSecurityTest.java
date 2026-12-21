package com.example.common.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.common.BizException;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 统一路径安全工具：合法相对路径放行，.. / 绝对路径 / 根目录外路径一律拒绝 */
class PathSecurityTest {

    @TempDir Path root;

    @Test
    @DisplayName("合法相对路径解析到根目录之下并完成归一化")
    void resolvesNormalRelativePath() {
        Path resolved = PathSecurity.resolveWithin(root, "certs/a.html", "非法路径");

        assertEquals(root.toAbsolutePath().normalize().resolve("certs/a.html"), resolved);
        assertTrue(PathSecurity.isWithin(root, resolved));
    }

    @Test
    @DisplayName(".. 越出根目录被拒绝（含中间目录隐藏的 ..）")
    void rejectsParentTraversal() {
        String outside = root.relativize(root.getParent().resolve("outside.txt")).toString();

        BizException error =
                assertThrows(
                        BizException.class,
                        () -> PathSecurity.resolveWithin(root, outside, "非法的文件路径"));
        assertEquals("非法的文件路径", error.getMessage());

        assertThrows(
                BizException.class,
                () -> PathSecurity.resolveWithin(root, "a/b/../../../../outside.txt", "非法路径"));
        assertFalse(PathSecurity.isWithin(root, root.getParent().resolve("outside.txt")));
    }

    @Test
    @DisplayName("根目录外的绝对路径被拒绝")
    void rejectsAbsolutePathOutsideRoot() {
        Path outside = root.getParent().resolve("abs-outside.txt").toAbsolutePath();
        assertThrows(
                BizException.class,
                () -> PathSecurity.resolveWithin(root, outside.toString(), "非法路径"));
        assertThrows(BizException.class, () -> PathSecurity.requireWithin(root, outside, "非法路径"));
    }
}
