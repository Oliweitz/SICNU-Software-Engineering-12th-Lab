# 本地 ASR sidecar（SenseVoice）

基于 `sherpa-onnx-node` + SenseVoiceSmall（int8）+ Silero VAD 的本地语音转写服务。
只监听 `127.0.0.1:8765`，由 Spring Boot 的 `POST /api/v1/asr/transcribe` 以 Bearer 方式调用。

## 准备

```powershell
cd asr-service
npm install
npm run download-models     # 从 HF-Mirror 下载约 241MB 模型并做 SHA-256 校验
```

## 启动

```powershell
powershell -ExecutionPolicy Bypass -File start-asr.ps1
```

默认 token 为 `ai-trial-dev-asr-token`，与 `application.yml` 的 `app.asr.token` 默认值一致；
生产/演示可通过环境变量 `ASR_TOKEN` 覆盖（前后端必须一致）。

## 接口

```http
GET  /health
POST /transcribe?language=zh   Content-Type: audio/wav
Authorization: Bearer ai-trial-dev-asr-token
```

- WAV 要求：16kHz、16bit、单声道、PCM；最长 120 秒。
- 返回：

```json
{ "text": "同学们好……", "audioSeconds": 3.2, "inferenceSeconds": 0.8, "language": "zh" }
```

## 说明

- 模型只支持 CPU 推理；机器最好 8GB 内存以上。
- `models/` 与 `node_modules/` 已在 `.gitignore` 中，不提交仓库。
- SenseVoice 模型许可证以模型仓库（csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17）为准。
