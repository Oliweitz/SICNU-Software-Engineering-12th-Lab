package com.example.module.live.controller;

import com.example.module.live.service.LiveHookService;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * SRS http_hooks 回调入口（{@code deploy/srs/srs.conf} 配置）
 *
 * <p><b>响应体是 SRS 约定的原始 JSON（{@code {"code":0}} 表示成功）</b>，不是项目统一的 {@code Result} 包装——这是第三方回调协议，包装后
 * SRS 会判定回调失败并拒绝推流。安全由 {@link LiveHookService} 校验推流令牌（HMAC）保证，接口本身放行匿名访问（见 SecurityConfig）。
 */
@RestController
@RequestMapping("/api/v1/live/hooks")
@RequiredArgsConstructor
public class LiveHookController {

    private final LiveHookService liveHookService;

    /** 推流鉴权：{@code code=0} 放行，否则拒绝推流 */
    @PostMapping("/on_publish")
    public Map<String, Object> onPublish(@RequestBody(required = false) String body) {
        return toMap(liveHookService.onPublish(body));
    }

    /** 下播通知 */
    @PostMapping("/on_unpublish")
    public Map<String, Object> onUnpublish(@RequestBody(required = false) String body) {
        return toMap(liveHookService.onUnpublish(body));
    }

    /** DVR 录制完成：归档直播回放 */
    @PostMapping("/on_dvr")
    public Map<String, Object> onDvr(@RequestBody(required = false) String body) {
        return toMap(liveHookService.onDvr(body));
    }

    private Map<String, Object> toMap(LiveHookService.HookResult result) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("code", result.code());
        if (result.message() != null) {
            // 对外 JSON 字段名保持 SRS 回调约定 "msg"，内部 record 组件命名为 message
            response.put("msg", result.message());
        }
        return response;
    }
}
