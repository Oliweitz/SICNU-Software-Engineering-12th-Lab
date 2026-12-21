package com.example.module.review.service;

import com.example.common.PageResult;
import com.example.module.review.dto.ReviewAudioFile;
import com.example.module.review.dto.ReviewCreateRequest;
import com.example.module.review.dto.ReviewQuery;
import com.example.module.review.dto.ReviewVO;
import com.example.security.LoginUser;

/**
 * 教师批阅服务（UC-T03）
 *
 * <p>写操作仅限教师 / 管理员（review:manage），且只能批阅自己能看到的试讲； 同一教师对同一试讲再次提交时覆盖为最新评分与评语。
 */
public interface ReviewService {

    ReviewVO create(ReviewCreateRequest request, LoginUser current);

    PageResult<ReviewVO> pageReviews(ReviewQuery query, LoginUser current);

    /**
     * 上传 / 覆盖语音点评（仅该批阅的教师或管理员）
     *
     * @param reviewId 批阅 id
     * @param file 音频文件（wav/mp3/m4a/aac/ogg）
     * @param current 当前用户
     * @return 更新后的批阅视图（含 audioUrl）
     */
    ReviewVO uploadAudio(
            Long reviewId, org.springframework.web.multipart.MultipartFile file, LoginUser current);

    /**
     * 读取语音点评音频（按试讲可见性校验：本人 / 带班教师 / 管理员）
     *
     * @param reviewId 批阅 id
     * @param current 当前用户
     * @return 物理文件与媒体类型
     */
    ReviewAudioFile loadAudio(Long reviewId, LoginUser current);
}
