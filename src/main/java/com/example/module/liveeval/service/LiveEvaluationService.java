package com.example.module.liveeval.service;

import com.example.common.BizException;
import com.example.common.ResultCode;
import com.example.module.asr.client.AsrClient;
import com.example.module.asr.dto.AsrTranscriptVO;
import com.example.module.evaluate.impl.AsrEvaluator;
import com.example.module.evaluate.support.CerCalculator;
import com.example.module.evaluate.support.PoseFrame;
import com.example.module.evaluate.support.PostureMetrics;
import com.example.module.liveeval.dto.LivePostureVO;
import com.example.module.liveeval.dto.LiveReportVO;
import com.example.module.liveeval.dto.LiveTranscriptVO;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 课堂讲解实时评测服务（内存会话）
 *
 * <p>复用现有评测模块能力：
 *
 * <ul>
 *   <li>语音：{@link AsrClient} 调 SenseVoice sidecar；{@link CerCalculator} 与 {@link
 *       AsrEvaluator#scoreOfCer} 计算字错率与普通话分；结合语速、口头禅计算实时表达分；
 *   <li>姿态：{@link PostureMetrics} 计算直立度/走动/手势/朝向与总分。
 * </ul>
 *
 * <p>会话数据保存在内存中（仅用于一次课堂讲解的实时评测），两小时自动过期。
 */
@Slf4j
@Service
public class LiveEvaluationService {

    private static final int MAX_POSE_FRAMES = 7200;

    private static final long SESSION_TTL_MS = 2 * 60 * 60 * 1000L;

    private static final int MIN_CER_SCRIPT_LENGTH = 10;

    /** 口头禅词典（按长度降序匹配，避免「那个」被拆开统计） */
    private static final List<String> FILLER_WORDS =
            List.of("然后", "那个", "就是", "这个", "嗯", "呃", "额", "啊");

    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AsrClient asrClient;

    private final LiveEvalPersistenceService persistenceService;

    private final Map<Long, SessionState> sessions = new ConcurrentHashMap<>();

    private final AtomicLong sessionIds = new AtomicLong(0);

    public LiveEvaluationService(
            AsrClient asrClient, LiveEvalPersistenceService persistenceService) {
        this.asrClient = asrClient;
        this.persistenceService = persistenceService;
    }

    public Long createSession(String scriptText) {
        return createSession(scriptText, null, null);
    }

    /** 创建会话；trialId 非空时表示虚拟课堂讲解评测，结束时会把结果写回该试讲的正式报告 */
    public Long createSession(String scriptText, Long trialId, Long userId) {
        cleanupExpired();
        long id = sessionIds.incrementAndGet();
        sessions.put(id, new SessionState(id, scriptText, trialId, userId));
        return id;
    }

    /** 调 ASR sidecar 识别一个音频片段，累计到会话并返回实时指标 */
    public LiveTranscriptVO transcribe(Long sessionId, byte[] wav, String language) {
        getSession(sessionId); // 校验会话存在（不存在抛业务异常），结果无需保存
        AsrTranscriptVO transcript = asrClient.transcribe(wav, language);
        String text = transcript == null ? "" : transcript.text();
        double audioSeconds = transcript == null ? 0 : transcript.audioSeconds();
        double inferenceSeconds = transcript == null ? 0 : transcript.inferenceSeconds();
        return appendSegment(sessionId, text, audioSeconds, inferenceSeconds, language);
    }

    /** 记录一段已识别的文本并返回累计指标（拆出来便于单测，不依赖 ASR sidecar） */
    LiveTranscriptVO appendSegment(
            Long sessionId,
            String text,
            double audioSeconds,
            double inferenceSeconds,
            String language) {
        SessionState session = getSession(sessionId);
        String cleaned = text == null ? "" : text.trim();
        synchronized (session) {
            session.segments.add(new Segment(cleaned, Math.max(0, audioSeconds)));
        }
        SpeechMetrics speech = analyzeSpeech(session);
        return LiveTranscriptVO.builder()
                .sessionId(sessionId)
                .segmentText(cleaned)
                .transcript(speech.transcript)
                .segments(session.segments.size())
                .audioSeconds(round2(speech.audioSeconds))
                .inferenceSeconds(round2(inferenceSeconds))
                .language(language)
                .charCount(speech.charCount)
                .charsPerMinute(speech.charsPerMinute)
                .fillerCount(speech.fillerCount)
                .fillerCounts(speech.fillerCounts)
                .cer(speech.cer)
                .speechScore(speech.speechScore)
                .build();
    }

    /** 追加姿态关键点帧并返回当前累计教姿教态指标 */
    public LivePostureVO submitPosture(Long sessionId, List<PoseFrame> frames) {
        SessionState session = getSession(sessionId);
        if (frames != null && !frames.isEmpty()) {
            synchronized (session) {
                for (PoseFrame frame : frames) {
                    if (frame != null && frame.points() != null) {
                        session.poseFrames.add(frame);
                    }
                }
                int overflow = session.poseFrames.size() - MAX_POSE_FRAMES;
                if (overflow > 0) {
                    session.poseFrames.subList(0, overflow).clear();
                }
            }
        }
        return postureSnapshot(session);
    }

    /** 结束会话并生成汇总报告；首次结束时持久化历史，并在关联试讲时写回正式报告 */
    public LiveReportVO finish(Long sessionId) {
        SessionState session = getSession(sessionId);
        LiveReportVO report = buildReport(session);
        boolean shouldPersist;
        synchronized (session) {
            shouldPersist = !session.finished;
            session.finished = true;
        }
        if (shouldPersist && persistenceService != null) {
            try {
                persistenceService.saveAndAttach(
                        session.userId, session.trialId, session.scriptText, report);
            } catch (Exception e) {
                log.warn("实时评测持久化失败: sessionId={}, error={}", sessionId, e.getMessage());
            }
        }
        return report;
    }

    /** 查询当前汇总报告（会话结束后仍可读取） */
    public LiveReportVO report(Long sessionId) {
        return buildReport(getSession(sessionId));
    }

    /** 当前会话状态快照（测试/诊断用） */
    public boolean exists(Long sessionId) {
        return sessionId != null && sessions.containsKey(sessionId);
    }

    private LiveReportVO buildReport(SessionState session) {
        SpeechMetrics speech = analyzeSpeech(session);
        LivePostureVO posture = postureSnapshot(session);
        List<String> issues = new ArrayList<>(speech.issues);
        if (posture.isEvaluated() && posture.getFindings() != null) {
            issues.addAll(posture.getFindings());
        }
        Integer speechScore = speech.speechScore;
        Double postureScore = posture.isEvaluated() ? posture.getScore() : null;
        Double totalScore;
        if (speechScore != null && postureScore != null) {
            totalScore = round1(speechScore * 0.6 + postureScore * 0.4);
        } else if (speechScore != null) {
            totalScore = (double) speechScore;
        } else if (postureScore != null) {
            totalScore = postureScore;
        } else {
            totalScore = null;
        }
        return LiveReportVO.builder()
                .sessionId(session.id)
                .transcript(speech.transcript)
                .speechScore(speechScore)
                .postureScore(postureScore)
                .totalScore(totalScore)
                .cer(speech.cer)
                .charsPerMinute(speech.charsPerMinute)
                .charCount(speech.charCount)
                .audioSeconds(round2(speech.audioSeconds))
                .fillerCount(speech.fillerCount)
                .issues(issues)
                .posture(posture)
                .finishedAt(LocalDateTime.now().format(DATE_TIME))
                .build();
    }

    private LivePostureVO postureSnapshot(SessionState session) {
        List<PoseFrame> frames;
        synchronized (session) {
            frames = new ArrayList<>(session.poseFrames);
        }
        Optional<PostureMetrics.Result> metrics = PostureMetrics.evaluate(frames);
        if (metrics.isEmpty()) {
            return LivePostureVO.builder()
                    .evaluated(false)
                    .findings(List.of())
                    .frameCount(frames.size())
                    .build();
        }
        PostureMetrics.Result result = metrics.get();
        return LivePostureVO.builder()
                .evaluated(true)
                .upright(result.upright())
                .walking(result.walking())
                .gesture(result.gesture())
                .facing(result.facing())
                .score(result.score())
                .findings(result.findings())
                .frameCount(frames.size())
                .build();
    }

    private SpeechMetrics analyzeSpeech(SessionState session) {
        List<Segment> segments;
        synchronized (session) {
            segments = new ArrayList<>(session.segments);
        }
        StringBuilder textBuilder = new StringBuilder();
        double audioSeconds = 0;
        for (Segment segment : segments) {
            if (StringUtils.hasText(segment.text())) {
                textBuilder.append(segment.text().trim());
            }
            audioSeconds += segment.audioSeconds();
        }
        String transcript = textBuilder.toString();
        int charCount = countEffectiveChars(transcript);
        double charsPerMinute = audioSeconds > 0 ? round1(charCount * 60.0 / audioSeconds) : 0.0;
        Map<String, Integer> fillerCounts = countFillers(transcript);
        int fillerTotal = fillerCounts.values().stream().mapToInt(Integer::intValue).sum();

        Double cer = null;
        Integer cerScore = null;
        String normalizedScript = CerCalculator.normalize(session.scriptText);
        if (normalizedScript.length() >= MIN_CER_SCRIPT_LENGTH && StringUtils.hasText(transcript)) {
            cer = round4(CerCalculator.cer(session.scriptText, transcript));
            cerScore = AsrEvaluator.scoreOfCer(cer);
        }

        List<String> issues = new ArrayList<>();
        Integer speechScore = null;
        if (charCount > 0) {
            double base = cerScore == null ? 85.0 : cerScore;
            double speedPenalty = 0;
            if (charsPerMinute > 0 && charsPerMinute < 120) {
                speedPenalty = Math.min(15, (120 - charsPerMinute) / 8.0);
            } else if (charsPerMinute > 280) {
                speedPenalty = Math.min(15, (charsPerMinute - 280) / 12.0);
            }
            double fillerPenalty = Math.min(15, fillerTotal * 1.5);
            speechScore = (int) Math.round(clamp(base - speedPenalty - fillerPenalty, 0, 100));
            if (cer != null && cer > 0.10) {
                issues.add(String.format("普通话字音偏差偏多（字错率 %.1f%%），建议放慢语速、注意平翘舌与前后鼻音", cer * 100));
            }
            if (charsPerMinute > 0 && charsPerMinute < 120) {
                issues.add(String.format("语速偏慢（约 %.0f 字/分钟），建议控制在 150~240 字/分钟", charsPerMinute));
            } else if (charsPerMinute > 280) {
                issues.add(String.format("语速偏快（约 %.0f 字/分钟），建议在重点处适当停顿", charsPerMinute));
            }
            if (fillerTotal >= 3) {
                issues.add(
                        "口头禅偏多（共 "
                                + fillerTotal
                                + " 次："
                                + formatFillers(fillerCounts)
                                + "），建议用短暂停顿代替");
            }
        }
        return new SpeechMetrics(
                transcript,
                audioSeconds,
                charCount,
                charsPerMinute,
                fillerTotal,
                fillerCounts,
                cer,
                speechScore,
                issues);
    }

    private static int countEffectiveChars(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return (int) text.codePoints().filter(cp -> Character.isLetterOrDigit(cp)).count();
    }

    private static Map<String, Integer> countFillers(String text) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        if (!StringUtils.hasText(text)) {
            return counts;
        }
        for (String word : FILLER_WORDS) {
            int count = 0;
            int from = 0;
            while (true) {
                int index = text.indexOf(word, from);
                if (index < 0) {
                    break;
                }
                count++;
                from = index + word.length();
            }
            if (count > 0) {
                counts.put(word, count);
            }
        }
        return counts;
    }

    private static String formatFillers(Map<String, Integer> counts) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (sb.length() > 0) {
                sb.append("、");
            }
            sb.append(entry.getKey()).append("×").append(entry.getValue());
        }
        return sb.toString();
    }

    private SessionState getSession(Long sessionId) {
        SessionState session = sessionId == null ? null : sessions.get(sessionId);
        if (session == null) {
            throw new BizException(ResultCode.NOT_FOUND, "实时评测会话不存在或已过期");
        }
        return session;
    }

    private void cleanupExpired() {
        long now = System.currentTimeMillis();
        sessions.entrySet().removeIf(entry -> now - entry.getValue().createdAt > SESSION_TTL_MS);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double round1(double value) {
        return Math.round(value * 10) / 10.0;
    }

    private static double round2(double value) {
        return Math.round(value * 100) / 100.0;
    }

    private static double round4(double value) {
        return Math.round(value * 10000) / 10000.0;
    }

    private record Segment(String text, double audioSeconds) {}

    private static final class SessionState {
        final Long id;
        final String scriptText;
        final Long trialId;
        final Long userId;
        final long createdAt = System.currentTimeMillis();
        final List<Segment> segments = new ArrayList<>();
        final List<PoseFrame> poseFrames = new ArrayList<>();
        boolean finished;

        SessionState(Long id, String scriptText, Long trialId, Long userId) {
            this.id = id;
            this.scriptText = scriptText;
            this.trialId = trialId;
            this.userId = userId;
        }
    }

    private record SpeechMetrics(
            String transcript,
            double audioSeconds,
            int charCount,
            double charsPerMinute,
            int fillerCount,
            Map<String, Integer> fillerCounts,
            Double cer,
            Integer speechScore,
            List<String> issues) {}
}
