'use strict';

/**
 * SenseVoice ASR sidecar（sherpa-onnx）
 *
 * 本地 CPU 推理，不依赖云端。只监听 127.0.0.1，POST /transcribe 接收 16kHz/16bit/单声道 WAV，
 * 返回 { text, audioSeconds, inferenceSeconds, language }。
 *
 * 环境变量：
 * - ASR_PORT（默认 8765）
 * - ASR_TOKEN（必填；Java 后端以 Bearer 方式调用）
 * - ASR_MODEL_DIR（默认 ./models）
 * - ASR_THREADS（默认 2）
 * - ASR_MAX_BYTES（默认 10MB）
 * - ASR_MAX_AUDIO_SECONDS（默认 120）
 */

const http = require('node:http');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const crypto = require('node:crypto');
const sherpa = require('sherpa-onnx-node');

const PORT = Number(process.env.ASR_PORT || 8765);
const HOST = process.env.ASR_HOST || '127.0.0.1';
const TOKEN = process.env.ASR_TOKEN || '';
const MODEL_DIR = process.env.ASR_MODEL_DIR || path.join(__dirname, 'models');
const THREADS = Number(process.env.ASR_THREADS || 2);
const MAX_BYTES = Number(process.env.ASR_MAX_BYTES || 10 * 1024 * 1024);
const MAX_AUDIO_SECONDS = Number(process.env.ASR_MAX_AUDIO_SECONDS || 120);
const SEGMENT_SECONDS = 30;
const SAMPLE_RATE = 16000;
const LANGUAGES = new Set(['auto', 'zh', 'en', 'yue', 'ja', 'ko']);

if (!TOKEN) {
  console.error('[asr] ASR_TOKEN is required (set it before starting the service)');
  process.exit(1);
}

const modelPath = path.join(MODEL_DIR, 'model.int8.onnx');
const tokensPath = path.join(MODEL_DIR, 'tokens.txt');
const vadPath = path.join(MODEL_DIR, 'silero_vad.onnx');
for (const file of [modelPath, tokensPath, vadPath]) {
  if (!fs.existsSync(file)) {
    console.error(`[asr] missing model file: ${file}`);
    console.error('[asr] run: npm run download-models');
    process.exit(1);
  }
}

const nativeConfig = {
  featConfig: { sampleRate: SAMPLE_RATE, featureDim: 80 },
  modelConfig: {
    senseVoice: { model: modelPath, language: 'auto', useInverseTextNormalization: 1 },
    tokens: tokensPath,
    numThreads: THREADS,
    provider: 'cpu',
    debug: 0,
  },
};

const recognizer = new sherpa.OfflineRecognizer(nativeConfig);
const vad = new sherpa.Vad(
  {
    sileroVad: {
      model: vadPath,
      threshold: 0.5,
      minSilenceDuration: 0.5,
      minSpeechDuration: 0.25,
      maxSpeechDuration: SEGMENT_SECONDS,
      windowSize: 512,
    },
    sampleRate: SAMPLE_RATE,
    numThreads: THREADS,
    provider: 'cpu',
    debug: 0,
  },
  SEGMENT_SECONDS + 2
);

function log(message) {
  console.log(`[${new Date().toISOString()}] ${message}`);
}

function json(res, status, value) {
  const body = JSON.stringify(value);
  res.writeHead(status, {
    'content-type': 'application/json; charset=utf-8',
    'content-length': Buffer.byteLength(body),
  });
  res.end(body);
}

/** 恒定时间比较，避免通过响应时间逐字符猜解 Token（安全报告 3.12.2） */
function safeEquals(actual, expected) {
  const a = Buffer.from(String(actual), 'utf8');
  const b = Buffer.from(String(expected), 'utf8');
  if (a.length !== b.length) {
    return false;
  }
  return crypto.timingSafeEqual(a, b);
}

function transcribeSamples(samples, language) {
  nativeConfig.modelConfig.senseVoice.language = language;
  recognizer.setConfig(nativeConfig);
  vad.reset();

  const texts = [];
  const drain = () => {
    while (!vad.isEmpty()) {
      const segment = vad.front(false);
      const stream = recognizer.createStream();
      stream.acceptWaveform({ sampleRate: SAMPLE_RATE, samples: segment.samples });
      recognizer.decode(stream);
      const text = recognizer.getResult(stream).text.trim();
      if (text) {
        texts.push(text);
      }
      vad.pop();
    }
  };

  for (let offset = 0; offset < samples.length; offset += 512) {
    vad.acceptWaveform(samples.subarray(offset, offset + 512));
    drain();
  }
  vad.flush();
  drain();

  // VAD 没切出片段（短音频/低能量）时，整段识别兜底
  if (texts.length === 0) {
    const stream = recognizer.createStream();
    stream.acceptWaveform({ sampleRate: SAMPLE_RATE, samples });
    recognizer.decode(stream);
    const text = recognizer.getResult(stream).text.trim();
    if (text) {
      texts.push(text);
    }
  }
  return texts.join(' ').trim();
}

function transcribeBuffer(buffer, language) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'ai-trial-asr-'));
  const waveFile = path.join(dir, `${crypto.randomUUID()}.wav`);
  try {
    fs.writeFileSync(waveFile, buffer);
    const wave = sherpa.readWave(waveFile);
    if (wave.sampleRate !== SAMPLE_RATE) {
      const error = new Error(
        `unsupported sample rate ${wave.sampleRate}; please upload 16kHz mono 16-bit WAV`
      );
      error.status = 400;
      throw error;
    }
    const audioSeconds = wave.samples.length / SAMPLE_RATE;
    if (audioSeconds > MAX_AUDIO_SECONDS) {
      const error = new Error(`audio too long: ${audioSeconds.toFixed(1)}s > ${MAX_AUDIO_SECONDS}s`);
      error.status = 400;
      throw error;
    }
    const started = process.hrtime.bigint();
    const text = transcribeSamples(wave.samples, language);
    const inferenceSeconds = Number(process.hrtime.bigint() - started) / 1e9;
    return {
      text,
      audioSeconds: Number(audioSeconds.toFixed(3)),
      inferenceSeconds: Number(inferenceSeconds.toFixed(3)),
      language,
    };
  } finally {
    try {
      fs.rmSync(dir, { recursive: true, force: true });
    } catch (e) {
      // ignore cleanup errors
    }
  }
}

const server = http.createServer(async (req, res) => {
  if (req.method === 'GET' && req.url === '/health') {
    return json(res, 200, {
      status: 'UP',
      model: 'sensevoice-int8',
      pid: process.pid,
      uptimeSeconds: Math.round(process.uptime()),
    });
  }

  if (req.method !== 'POST' || !req.url.startsWith('/transcribe')) {
    return json(res, 404, { error: 'not found' });
  }

  const authorization = req.headers.authorization || '';
  if (!safeEquals(authorization, `Bearer ${TOKEN}`)) {
    req.resume();
    return json(res, 401, { error: 'unauthorized' });
  }

  const url = new URL(req.url, 'http://127.0.0.1');
  const language = url.searchParams.get('language') || 'auto';
  if (!LANGUAGES.has(language)) {
    req.resume();
    return json(res, 400, { error: `unsupported language: ${language}` });
  }

  const chunks = [];
  let size = 0;
  let tooLarge = false;
  for await (const chunk of req) {
    size += chunk.length;
    if (size > MAX_BYTES) {
      tooLarge = true;
      req.destroy();
      break;
    }
    chunks.push(chunk);
  }
  if (tooLarge) {
    return json(res, 413, { error: `audio exceeds ${MAX_BYTES} bytes` });
  }
  if (size < 44) {
    return json(res, 400, { error: 'invalid WAV payload' });
  }

  try {
    const result = transcribeBuffer(Buffer.concat(chunks), language);
    log(
      `transcribed ${result.audioSeconds}s audio in ${result.inferenceSeconds}s, ` +
        `language=${language}, chars=${result.text.length}`
    );
    return json(res, 200, result);
  } catch (error) {
    const status = error.status || 500;
    log(`transcription failed: ${error.message}`);
    return json(res, status, { error: error.message || String(error) });
  }
});

server.listen(PORT, HOST, () => {
  log(`SenseVoice ASR sidecar listening on http://${HOST}:${PORT}`);
  log(`model dir: ${MODEL_DIR}, threads=${THREADS}, maxBytes=${MAX_BYTES}`);
});
