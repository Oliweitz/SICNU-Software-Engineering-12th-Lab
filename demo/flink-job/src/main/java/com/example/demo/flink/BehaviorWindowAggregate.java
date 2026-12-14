package com.example.demo.flink;

import org.apache.flink.api.common.functions.AggregateFunction;

/** 按窗口增量累计事件数、专注数、互动数、走神数 */
public class BehaviorWindowAggregate
        implements AggregateFunction<BehaviorEvent, BehaviorAccumulator, BehaviorAccumulator> {

    @Override
    public BehaviorAccumulator createAccumulator() {
        return new BehaviorAccumulator();
    }

    @Override
    public BehaviorAccumulator add(BehaviorEvent event, BehaviorAccumulator acc) {
        if (event == null || event.behavior == null) {
            return acc;
        }
        acc.count++;
        switch (event.behavior) {
            case "FOCUS" -> acc.focusCount++;
            case "RAISE_HAND", "ASK" -> acc.interactionCount++;
            case "DISTRACT" -> acc.distractCount++;
            default -> {
                // WHISPER 等其他行为只计入事件总数
            }
        }
        return acc;
    }

    @Override
    public BehaviorAccumulator getResult(BehaviorAccumulator acc) {
        return acc;
    }

    @Override
    public BehaviorAccumulator merge(BehaviorAccumulator a, BehaviorAccumulator b) {
        a.count += b.count;
        a.focusCount += b.focusCount;
        a.interactionCount += b.interactionCount;
        a.distractCount += b.distractCount;
        return a;
    }
}
