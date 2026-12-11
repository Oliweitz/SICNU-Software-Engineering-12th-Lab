package com.example.module.evaluate.support;

import java.nio.file.Path;

/**
 * 媒体文件定位（存储相对路径 → 物理路径）
 *
 * <p>评测模块只依赖该接口，**不反向依赖 trial 模块**：{@code MediaStorageService} 实现它， 依赖方向保持 {@code trial →
 * evaluate}，避免循环依赖。
 */
public interface MediaFileLocator {

    /**
     * 解析存储相对路径
     *
     * @param relativePath 存储层返回的相对路径（如 {@code media/12/xxx.mp4}）
     * @return 物理路径（已做路径穿越校验）
     */
    Path locate(String relativePath);
}
