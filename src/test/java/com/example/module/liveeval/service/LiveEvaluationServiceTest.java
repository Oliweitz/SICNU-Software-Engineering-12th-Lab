package com.example.module.liveeval.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.evaluate.support.PoseFrame;
import com.example.module.evaluate.support.PosePoint;
import com.example.module.liveeval.dto.LivePostureVO;
import com.example.module.liveeval.dto.LiveReportVO;
import com.example.module.liveeval.dto.LiveTranscriptVO;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 课堂讲解实时评测：复用 CerCalculator/AsrEvaluator/PostureMetrics 的指标计算（不依赖 sidecar） */
class LiveEvaluationServiceTest {

    private final LiveEvaluationService service = new LiveEvaluationService(null, null);

    @Test
    @DisplayName("实时转写指标：与试讲稿接近时普通话分高、口头禅/语速统计正确")
    void transcriptMetricsWithScript() {
        String script = "同学们好，今天我们来学习分数的初步认识。";
        Long id = service.createSession(script);

        LiveTranscriptVO first = service.appendSegment(id, "同学们好今天我们来学习分数的初步认识", 5.0, 0.2, "zh");
        assertEquals("同学们好今天我们来学习分数的初步认识", first.getTranscript());
        assertEquals(1, first.getSegments());
        assertEquals(0, first.getFillerCount());
        assertNotNull(first.getCer());
        assertTrue(first.getCer() <= 0.001, "与试讲稿完全一致时 CER 应接近 0");
        assertNotNull(first.getSpeechScore());
        assertTrue(first.getSpeechScore() >= 90);
        assertTrue(first.getCharsPerMinute() > 0);

        LiveTranscriptVO second = service.appendSegment(id, "嗯那个然后我们继续", 3.0, 0.2, "zh");
        assertTrue(second.getFillerCount() >= 3);
        assertTrue(second.getFillerCounts().containsKey("嗯"));
        assertTrue(second.getFillerCounts().containsKey("那个"));
        assertTrue(second.getFillerCounts().containsKey("然后"));
    }

    @Test
    @DisplayName("姿态指标：关键点帧复用 PostureMetrics，连续走神/姿态数据可生成报告")
    void postureMetricsAndReport() {
        Long id = service.createSession(null);
        List<PoseFrame> frames = List.of(frame(1000, 0.0), frame(2000, 0.05));
        LivePostureVO posture = service.submitPosture(id, frames);
        assertTrue(posture.isEvaluated());
        assertEquals(2, posture.getFrameCount());
        assertNotNull(posture.getScore());
        assertNotNull(posture.getUpright());
        assertNotNull(posture.getWalking());
        assertNotNull(posture.getGesture());
        assertNotNull(posture.getFacing());

        service.appendSegment(id, "同学们好，请看黑板", 4.0, 0.1, "zh");
        LiveReportVO report = service.finish(id);
        assertNotNull(report.getSpeechScore());
        assertNotNull(report.getPostureScore());
        assertNotNull(report.getTotalScore());
        assertNotNull(report.getPosture());
        assertTrue(report.getPosture().isEvaluated());
    }

    @Test
    @DisplayName("口头禅偏多与语速过快会写入问题建议")
    void speechIssues() {
        Long id = service.createSession(null);
        // 1 秒内说 10 个字 -> 600 字/分钟，明显偏快且含口头禅
        LiveTranscriptVO transcript = service.appendSegment(id, "嗯嗯嗯那个那个就是很快很快很快", 1.0, 0.1, "zh");
        assertTrue(transcript.getCharsPerMinute() > 280);
        assertTrue(transcript.getFillerCount() >= 3);
        LiveReportVO report = service.finish(id);
        assertTrue(report.getIssues().stream().anyMatch(item -> item.contains("语速偏快")));
        assertTrue(report.getIssues().stream().anyMatch(item -> item.contains("口头禅偏多")));
        assertFalse(report.getPosture().isEvaluated());
        assertNull(report.getPostureScore());
    }

    @Test
    @DisplayName("没有语音也没有姿态数据时报告总分为空而不是 0 分")
    void emptySessionReport() {
        Long id = service.createSession(null);
        LiveReportVO report = service.finish(id);
        assertNull(report.getTotalScore());
        assertNull(report.getSpeechScore());
        assertNull(report.getPostureScore());
        assertTrue(report.getIssues().isEmpty());
    }

    @Test
    @DisplayName("结束会话只持久化一次，并把关联试讲 id / 用户 id 传递给持久化服务")
    void finishPersistsOnlyOnceWithTrialAndUser() {
        AtomicInteger calls = new AtomicInteger();
        List<Long> trialIds = new ArrayList<>();
        List<Long> userIds = new ArrayList<>();
        LiveEvalPersistenceService fakePersistence =
                new LiveEvalPersistenceService(null, null, null, null, null) {
                    @Override
                    public void saveAndAttach(
                            Long userId, Long trialId, String scriptText, LiveReportVO report) {
                        calls.incrementAndGet();
                        userIds.add(userId);
                        trialIds.add(trialId);
                    }
                };
        LiveEvaluationService liveService = new LiveEvaluationService(null, fakePersistence);
        Long id = liveService.createSession("同学们好，今天我们来学习分数的初步认识。", 88L, 7L);
        liveService.appendSegment(id, "同学们好", 2.0, 0.1, "zh");

        liveService.finish(id);
        liveService.finish(id);

        assertEquals(1, calls.get(), "重复调用 finish 不应重复落库/写回报告");
        assertEquals(88L, trialIds.get(0));
        assertEquals(7L, userIds.get(0));
    }

    private static PoseFrame frame(long timestampMs, double hipOffset) {
        Map<String, PosePoint> points = new HashMap<>();
        points.put("nose", new PosePoint(0.5, 0.2, 0.95));
        points.put("left_shoulder", new PosePoint(0.42, 0.35, 0.95));
        points.put("right_shoulder", new PosePoint(0.58, 0.35, 0.95));
        points.put("left_hip", new PosePoint(0.44 + hipOffset, 0.65, 0.95));
        points.put("right_hip", new PosePoint(0.56 + hipOffset, 0.65, 0.95));
        points.put("left_wrist", new PosePoint(0.30 + hipOffset, 0.50, 0.95));
        points.put("right_wrist", new PosePoint(0.70 - hipOffset, 0.50, 0.95));
        return new PoseFrame(timestampMs, points);
    }
}
