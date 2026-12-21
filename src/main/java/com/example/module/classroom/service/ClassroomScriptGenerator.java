package com.example.module.classroom.service;

import com.example.module.classroom.dto.ClassroomScriptEvent;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 虚拟学生课堂脚本生成器
 *
 * <p>状态机简化为「行为权重池」：专注占多数，穿插走神、举手、提问、小声说话。 脚本在创建会话时一次性生成并落库，WebSocket 按 delayMs 逐条回放，保证可复盘。
 */
public final class ClassroomScriptGenerator {

    /**
     * 行为抽取使用 SecureRandom（ThreadLocalRandom 会被 FindSecBugs PREDICTABLE_RANDOM 标记； 此处事件量极小，无性能顾虑）
     */
    private static final SecureRandom RANDOM = new SecureRandom();

    private static final String[] BEHAVIOR_POOL = {
        "FOCUS", "FOCUS", "FOCUS", "FOCUS", "DISTRACT", "RAISE_HAND", "ASK", "WHISPER"
    };

    private static final Map<String, String> DEFAULT_PAYLOADS =
            Map.of(
                    "FOCUS", "认真听讲",
                    "DISTRACT", "看向窗外",
                    "RAISE_HAND", "老师，我来说！",
                    "ASK", "老师，这个地方为什么要平均分？",
                    "WHISPER", "和同桌讨论");

    private ClassroomScriptGenerator() {}

    public static List<ClassroomScriptEvent> generate(int studentCount) {
        int count = Math.max(1, studentCount);
        int eventCount = 18 + Math.min(12, count / 3);
        List<ClassroomScriptEvent> events = new ArrayList<>();
        boolean hasAsk = false;
        boolean hasHand = false;
        for (int i = 0; i < eventCount; i++) {
            String behavior = BEHAVIOR_POOL[RANDOM.nextInt(BEHAVIOR_POOL.length)];
            hasAsk |= "ASK".equals(behavior);
            hasHand |= "RAISE_HAND".equals(behavior);
            events.add(
                    ClassroomScriptEvent.builder()
                            .studentNo(RANDOM.nextInt(count) + 1)
                            .behavior(behavior)
                            .delayMs(1200 + RANDOM.nextInt(1600))
                            .payload(Map.of("content", DEFAULT_PAYLOADS.get(behavior)))
                            .build());
        }
        if (!hasAsk) {
            events.add(
                    ClassroomScriptEvent.builder()
                            .studentNo(RANDOM.nextInt(count) + 1)
                            .behavior("ASK")
                            .delayMs(1500)
                            .payload(Map.of("content", DEFAULT_PAYLOADS.get("ASK")))
                            .build());
        }
        if (!hasHand) {
            events.add(
                    ClassroomScriptEvent.builder()
                            .studentNo(RANDOM.nextInt(count) + 1)
                            .behavior("RAISE_HAND")
                            .delayMs(1400)
                            .payload(Map.of("content", DEFAULT_PAYLOADS.get("RAISE_HAND")))
                            .build());
        }
        return events;
    }
}
