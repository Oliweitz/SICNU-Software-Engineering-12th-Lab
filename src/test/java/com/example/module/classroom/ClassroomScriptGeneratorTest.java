package com.example.module.classroom;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.module.classroom.dto.ClassroomScriptEvent;
import com.example.module.classroom.service.ClassroomScriptGenerator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 虚拟课堂脚本生成测试：学生编号范围、行为字典取值、必含提问与举手 */
class ClassroomScriptGeneratorTest {

    private static final Set<String> BEHAVIORS =
            Set.of("FOCUS", "DISTRACT", "RAISE_HAND", "ASK", "WHISPER");

    @Test
    @DisplayName("30 人课堂生成有效事件流")
    void generatesValidScript() {
        List<ClassroomScriptEvent> script = ClassroomScriptGenerator.generate(30);
        assertFalse(script.isEmpty());
        assertTrue(
                script.stream()
                        .allMatch(
                                event ->
                                        event.getStudentNo() >= 1
                                                && event.getStudentNo() <= 30
                                                && BEHAVIORS.contains(event.getBehavior())
                                                && event.getDelayMs() > 0
                                                && event.getPayload() != null));
        Set<String> behaviors =
                script.stream().map(ClassroomScriptEvent::getBehavior).collect(Collectors.toSet());
        assertTrue(behaviors.contains("ASK"), "脚本应至少包含一次提问");
        assertTrue(behaviors.contains("RAISE_HAND"), "脚本应至少包含一次举手");
    }

    @Test
    @DisplayName("1 人课堂的事件编号只能是 1")
    void handlesSingleStudent() {
        List<ClassroomScriptEvent> script = ClassroomScriptGenerator.generate(1);
        assertTrue(script.stream().allMatch(event -> event.getStudentNo() == 1));
    }

    @Test
    @DisplayName("非正人数按 1 人处理，避免空脚本")
    void handlesInvalidStudentCount() {
        List<ClassroomScriptEvent> script = ClassroomScriptGenerator.generate(0);
        assertFalse(script.isEmpty());
        assertTrue(script.stream().allMatch(event -> event.getStudentNo() == 1));
    }
}
