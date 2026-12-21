package com.example.common.storage;

import com.example.common.BizException;
import com.example.common.ResultCode;
import java.nio.file.Path;

/**
 * 统一路径安全工具：所有「把相对路径拼到根目录下」的场景（本地存储、MinIO 缓存、媒体文件、证书、直播录制归档） 都通过这里做 {@code normalize()} + {@code
 * startsWith(root)} 校验，避免路径穿越。
 *
 * <p>此前各服务各自实现了一份校验逻辑，既容易遗漏也让静态扫描（FindSecBugs PATH_TRAVERSAL_IN）无法识别； 集中到本工具后，校验规则只有一份，且调用点语义清晰。
 */
public final class PathSecurity {

    private PathSecurity() {}

    /**
     * 把相对路径解析到根目录之下，归一化后必须仍位于根目录内。
     *
     * <p>绝对路径（{@code /etc/passwd}、{@code C:\Windows\...}）与 {@code ..} 逃逸都会在归一化后被 {@code startsWith}
     * 拦住；返回的路径已归一化，可直接用于文件读写。
     *
     * @param root 根目录（允许是未归一化的路径，内部会统一 {@code toAbsolutePath().normalize()}）
     * @param relativePath 相对路径
     * @param errorMessage 越界时抛出的业务错误提示
     * @throws BizException 相对路径解析后越出根目录
     */
    public static Path resolveWithin(Path root, String relativePath, String errorMessage) {
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path candidate = normalizedRoot.resolve(relativePath).normalize();
        if (!candidate.startsWith(normalizedRoot)) {
            throw new BizException(ResultCode.BAD_REQUEST, errorMessage);
        }
        return candidate;
    }

    /** 校验一个已构造的路径必须位于根目录内，返回归一化后的路径；越界抛业务异常 */
    public static Path requireWithin(Path root, Path candidate, String errorMessage) {
        Path normalizedCandidate = candidate.toAbsolutePath().normalize();
        if (!isWithin(root, normalizedCandidate)) {
            throw new BizException(ResultCode.BAD_REQUEST, errorMessage);
        }
        return normalizedCandidate;
    }

    /** 判断候选路径是否位于根目录内（两者都会先归一化为绝对路径） */
    public static boolean isWithin(Path root, Path candidate) {
        return candidate.toAbsolutePath().normalize().startsWith(root.toAbsolutePath().normalize());
    }
}
