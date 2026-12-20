# 本地 ASR 接入指南（SenseVoice）

> 适用版本：2026-12-08 起。提供两处入口：① 独立的「WAV → 文本」接口 `POST /api/v1/asr/transcribe`；
> ② **已接入试讲异步评测链路（V22）**——学生上传音频后调用 `POST /api/v1/trials/{id}/asr-task`，
> 后台任务完成转写并自动重评测；前端轮询 `GET /api/v1/trials/{id}/asr-task`，由 `AsrEvaluator` 计算字错率 CER 并计入「教学表达」维度（权重 40）。见技术方案 §6.4。
> 模型权重不提交仓库（`asr-service/models/` 已 gitignore），首次使用需下载。

## 1. 架构

```
浏览器 / curl
   │  POST /api/v1/asr/transcribe（multipart WAV，JWT）
   ▼
Spring Boot AsrController
   │  HTTP + Bearer Token（仅 127.0.0.1）
   ▼
asr-service（Node + sherpa-onnx）
   │  SenseVoiceSmall int8 + Silero VAD，CPU 推理
   ▼
{ text, audioSeconds, inferenceSeconds, language }
```

- sidecar 只监听 `127.0.0.1:8765`，不对外网开放；
- Spring Boot 侧 `app.asr.token` 与 sidecar 的 `ASR_TOKEN` 必须一致；
- 接口权限复用 `trial:submit` / `trial:read`，不新增权限点；
- 上传要求：**16kHz、16bit、单声道 PCM WAV**，最大 10MB / 120 秒。

## 2. 准备与启动

```powershell
cd asr-service
npm install                 # sherpa-onnx-node 1.13.8 + Windows x64 原生包
npm run download-models     # 约 241MB，SHA-256 校验；重复执行会跳过已校验文件
powershell -ExecutionPolicy Bypass -File start-asr.ps1
```

默认参数：

| 环境变量 | 默认值 | 说明 |
|---|---|---|
| `ASR_HOST` | `127.0.0.1` | 只绑回环 |
| `ASR_PORT` | `8765` | 服务端口 |
| `ASR_TOKEN` | `ai-trial-dev-asr-token`（start 脚本） | Bearer Token，必须与后端一致 |
| `ASR_MODEL_DIR` | `asr-service/models` | 模型目录 |
| `ASR_THREADS` | `2` | CPU 线程数 |
| `ASR_MAX_BYTES` | `10485760` | 最大音频字节数 |
| `ASR_MAX_AUDIO_SECONDS` | `120` | 最长音频时长 |

模型文件（来自 `csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17`）：

- `model.int8.onnx`（约 239MB）
- `tokens.txt`
- `silero_vad.onnx`

> SenseVoice 支持中文、英文、粤语、日语、韩语；许可证以模型仓库说明为准。

## 3. 后端配置

`application.yml`：

```yaml
app:
  asr:
    enabled: ${ASR_ENABLED:true}
    base-url: ${ASR_BASE_URL:http://127.0.0.1:8765}
    token: ${ASR_TOKEN:ai-trial-dev-asr-token}
    timeout: ${ASR_TIMEOUT:30s}
    max-bytes: ${ASR_MAX_BYTES:10485760}

spring:
  servlet:
    multipart:
      max-file-size: ${UPLOAD_MAX_FILE_SIZE:10MB}
      max-request-size: ${UPLOAD_MAX_REQUEST_SIZE:10MB}
```

生产/演示环境建议通过环境变量覆盖 `ASR_TOKEN`，不要沿用开发默认值。

## 4. 调用示例

```bash
# 1) 取图形验证码（dev 会返回 debugCode）
curl.exe -s http://localhost:8080/api/v1/auth/captcha

# 2) 登录拿 JWT
curl.exe -s -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"admin123","captchaId":"<id>","captchaCode":"<debugCode>"}'

# 3) 转写（16kHz/16bit/单声道 WAV）
curl.exe -s -X POST "http://localhost:8080/api/v1/asr/transcribe?language=zh" \
  -H "Authorization: Bearer <token>" \
  -F "file=@asr-service/samples/sample-zh.wav;type=audio/wav"
```

成功响应：

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "text": "同学们好，今天我们来学习分数的初步认识。",
    "audioSeconds": 5.12,
    "inferenceSeconds": 0.136,
    "language": "zh"
  }
}
```

错误约定：

| 场景 | code |
|---|---|
| 未登录 / 无权限 | 1002 / 1003（HTTP 401/403） |
| 空文件、非 WAV、>10MB、语言不支持 | 1001 |
| ASR 未启用 | 1004 |
| sidecar 未启动 / 超时 / 5xx | 5000 |

## 5. 验证步骤（可复现）

本机已用 Windows SAPI（Microsoft Huihui，zh-CN）生成 16kHz 单声道 WAV 验证：

```text
输入：同学们好，今天我们来学习分数的初步认识。
输出：同学们好，今天我们来学习分数的初步认识。
音频 5.12s，CPU 推理 0.14s
```

可自行生成测试音频（需系统安装中文语音）：

```powershell
Add-Type -AssemblyName System.Speech
$s = New-Object System.Speech.Synthesis.SpeechSynthesizer
$s.SelectVoice('Microsoft Huihui Desktop')
$fmt = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(
  16000,
  [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen,
  [System.Speech.AudioFormat.AudioChannel]::Mono)
$s.SetOutputToWaveFile("asr-service/samples/sample-zh.wav", $fmt)
$s.Speak("同学们好，今天我们来学习分数的初步认识。")
$s.Dispose()
```

## 6. 已知限制与后续

- 独立 `/asr/transcribe` 接口只接受 16kHz WAV；试讲音频上传支持其他白名单格式，服务端会先异步转码，ASR 任务最多等待 `app.asr.audio-ready-timeout`（默认 90 秒），超时后可重试。
- 仅 CPU 推理；int8 模型约 239MB，运行内存通常 1GB+。
- **评测链路已接入，2026-12-20 起改为异步任务（V22）**：
  1. 音频上传/存储已实现（`common/storage`，`POST /api/v1/trials/{id}/media?kind=audio`）；
  2. `AsrTaskRunner` 等待 WAV → 转写并保存 `asr_task` → 自动重评测；`AsrEvaluator` 只消费当前音频绑定的文本并计算 CER → 教学表达维度权重 40；
  3. 转写文本、CER、音频时长落入 `evaluation_report.media_analysis_json`，`evaluator_type` 记 `ASR`/`HYBRID`；
     sidecar 不可用时任务标为 `FAILED`，保留已有报告，学生可在报告页查看原因并重试；
  4. 相同音频重复发起会复用任务；报告刷新失败会保留文本，重试不重复转写；重启后自动恢复未结束任务；
  5. 后续可补：置信度/通顺度加权、逐句对齐（当前按整篇 CER）、多段音频拼接。
- 模型权重不提交仓库；换机器需重新执行 `npm run download-models`。
