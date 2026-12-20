package com.example.module.asr.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.example.module.asr.entity.AsrTask;
import com.example.module.asr.mapper.AsrTaskMapper;
import com.example.module.evaluate.TrialContext;
import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AsrContextBinderTest {

    @Test
    @DisplayName("按试讲和原始音频路径绑定任务文本、元数据与状态")
    void bindsOnlyCurrentAudioTask() {
        AsrTask task =
                AsrTask.builder()
                        .trialId(10L)
                        .audioPath("trial-media/current.wav")
                        .status(AsrTask.SUCCEEDED)
                        .transcriptText("当前音频文本")
                        .audioSeconds(9.0)
                        .inferenceSeconds(0.8)
                        .language("zh")
                        .build();
        AtomicReference<Object[]> query = new AtomicReference<>();
        AsrTaskMapper mapper =
                (AsrTaskMapper)
                        Proxy.newProxyInstance(
                                AsrTaskMapper.class.getClassLoader(),
                                new Class<?>[] {AsrTaskMapper.class},
                                (proxy, method, args) -> {
                                    if (method.getName().equals("findByTrialAndAudio")) {
                                        query.set(args);
                                        return task;
                                    }
                                    throw new UnsupportedOperationException(method.getName());
                                });
        TrialContext.TrialContextBuilder builder = TrialContext.builder();

        new AsrContextBinder(mapper).bind(builder, 10L, "trial-media/current.wav");
        TrialContext context = builder.build();

        assertEquals(10L, query.get()[0]);
        assertEquals("trial-media/current.wav", query.get()[1]);
        assertEquals("当前音频文本", context.getAsrTranscript());
        assertEquals(9.0, context.getAsrAudioSeconds());
        assertEquals(0.8, context.getAsrInferenceSeconds());
        assertEquals("SUCCEEDED", context.getAsrTaskStatus());
    }

    @Test
    @DisplayName("当前音频没有匹配任务时保持空值，不复用旧音频文本")
    void leavesContextEmptyWhenAudioDoesNotMatch() {
        AsrTaskMapper mapper =
                (AsrTaskMapper)
                        Proxy.newProxyInstance(
                                AsrTaskMapper.class.getClassLoader(),
                                new Class<?>[] {AsrTaskMapper.class},
                                (proxy, method, args) -> null);
        TrialContext.TrialContextBuilder builder = TrialContext.builder();

        new AsrContextBinder(mapper).bind(builder, 10L, "trial-media/replaced.wav");

        assertNull(builder.build().getAsrTranscript());
    }
}
