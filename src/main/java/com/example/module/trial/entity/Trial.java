package com.example.module.trial.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 试讲记录实体（trial 表，见 docs/init.sql 第 5.3 节） */
@Data
@TableName("trial")
public class Trial {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long taskId;

    private Long studentId;

    /** 试讲稿（含 [环节] / [板书] 标记） */
    private String scriptText;

    private String audioPath;

    private String videoPath;

    /** 板书截图路径（板书字迹整洁度分析用） */
    private String boardPath;

    /** 直播录制回放路径（SRS DVR 归档，可选） */
    private String liveRecordingPath;

    /** 浏览器端视频姿态关键点帧 JSON（教姿教态客观分析输入，可选） */
    private String poseFramesJson;

    /** 自评量表 JSON */
    private String selfAssessmentJson;

    /** 实际时长（分钟） */
    private Integer durationActual;

    /** 各环节实测时长 JSON（秒） */
    private String stageTimesJson;

    /** 状态（字典 trial_status：SUBMITTED / EVALUATED） */
    private String status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @TableLogic private Integer deleted;
}
