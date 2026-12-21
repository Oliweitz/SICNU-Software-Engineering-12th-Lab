package com.example.module.trial.service;

import com.example.common.PageResult;
import com.example.module.trial.dto.ReportVO;
import com.example.module.trial.dto.TrialDetailVO;
import com.example.module.trial.dto.TrialMediaFile;
import com.example.module.trial.dto.TrialMediaVO;
import com.example.module.trial.dto.TrialSubmitRequest;
import com.example.module.trial.dto.TrialVO;
import com.example.security.LoginUser;
import org.springframework.web.multipart.MultipartFile;

/**
 * 试讲提交与查询服务（UC-S04 / UC-S05）
 *
 * <p>提交试讲时在**同一事务内**完成「试讲落库 → 规则评测 → 报告落库 → 状态更新」， 评测未产出任何维度分时回滚，避免把「未评测」写成 0 分。
 */
public interface TrialService {

    /** 学生提交试讲并返回评测报告 */
    ReportVO submit(TrialSubmitRequest request, LoginUser current);

    /** 试讲列表（学生看自己；教师看自己任务 / 班级；管理员全部） */
    PageResult<TrialVO> pageTrials(
            Long taskId, String status, long pageNum, long pageSize, LoginUser current);

    /** 试讲详情 + 报告 */
    TrialDetailVO getDetail(Long id, LoginUser current);

    /**
     * 上传试讲音视频（本人或管理员）
     *
     * @param trialId 试讲 id
     * @param kind 媒体类型短码：audio / video
     * @param file 上传文件
     * @param current 当前用户
     * @return 上传结果（含播放地址）
     */
    TrialMediaVO uploadMedia(Long trialId, String kind, MultipartFile file, LoginUser current);

    /**
     * 读取试讲音视频（本人 / 带班教师 / 管理员）
     *
     * @param trialId 试讲 id
     * @param kind 媒体类型短码：audio / video
     * @param current 当前用户
     * @return 物理文件 + 媒体类型
     */
    TrialMediaFile loadMedia(Long trialId, String kind, LoginUser current);

    /**
     * 重新评测：把已上传的视频、板书或已完成的 ASR 结果纳入报告（本人或管理员触发）
     *
     * <p>该接口不调用慢 ASR sidecar；语音识别通过独立异步任务触发并在完成后自动重评测。
     *
     * @param trialId 试讲 id
     * @param current 当前用户
     * @return 重新生成的评测报告
     */
    ReportVO reEvaluate(Long trialId, LoginUser current);

    /**
     * ASR 后台任务完成后的内部重评测，不读取 Web 登录上下文。
     *
     * <p>仅供受信任的服务端任务执行器调用；Controller 不得直接暴露该入口。
     */
    ReportVO reEvaluateInternal(Long trialId);

    /**
     * 保存浏览器端提取的视频姿态关键点帧并重新评测（本人或管理员触发）
     *
     * <p>对应题目需求 4.3「教姿教态」：前端用 MediaPipe Pose 分析已上传试讲视频后上报关键点帧， 后端持久化到 {@code
     * trial.pose_frames_json}，随后由 {@code PostureEvaluator} 计算直立度 / 走动 / 手势 / 朝向。
     *
     * @param trialId 试讲 id
     * @param request 关键点帧序列（至少 2 帧、最多 600 帧）
     * @param current 当前用户
     * @return 重新生成的评测报告
     */
    ReportVO submitPostureFrames(
            Long trialId,
            com.example.module.trial.dto.PostureFramesRequest request,
            LoginUser current);
}
