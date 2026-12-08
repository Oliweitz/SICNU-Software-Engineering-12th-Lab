package com.example.module.evaluate.support;

import java.nio.file.Path;
import java.util.List;

/**
 * 人体关键点识别客户端（教姿教态评测的数据来源）
 *
 * <p>实现可插拔：本地 MediaPipe / 云端百度人体分析 / 自建推理服务都只需实现本接口并注册为 Bean。 未配置实现时 {@link #available()} 返回 {@code
 * false}，{@code PostureEvaluator} 直接判定「未评测」而不是抛异常。
 */
public interface PoseEstimationClient {

    /** 是否已配置可用（未配置时姿态维度不参与评测） */
    boolean available();

    /**
     * 对视频做关键点识别
     *
     * @param video 视频文件路径
     * @return 按时间升序的关键点帧；识别不可用时返回空列表
     */
    List<PoseFrame> analyze(Path video);
}
