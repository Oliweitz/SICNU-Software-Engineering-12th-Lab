import {
  FilesetResolver,
  PoseLandmarker,
  type NormalizedLandmark,
} from '@mediapipe/tasks-vision'
import type { PostureFramePayload } from '../api/trial'

/**
 * 浏览器端视频姿态关键点提取（教姿教态客观分析，题目需求 4.3）
 *
 * 用 MediaPipe Pose Landmarker（lite 模型，WASM/GPU）对已上传的试讲视频抽帧，
 * 提取与后端 PostureMetrics 约定一致的 7 个关键点（归一化坐标），
 * 与「课堂讲解实时评测」实时姿态使用同一套模型与点位口径。
 * 模型资源由 `npm run prepare-pose` 准备到 public/mediapipe/。
 */

const POSE_INDEXES: Record<string, number> = {
  nose: 0,
  left_shoulder: 11,
  right_shoulder: 12,
  left_wrist: 15,
  right_wrist: 16,
  left_hip: 23,
  right_hip: 24,
}

/** 单次视频最多抽取的帧数（10 分钟视频约 5 秒一帧；后端上限 600 帧） */
const MAX_FRAMES = 120

/** 目标抽帧间隔（秒）：视频较短时按 1.5 秒一帧 */
const TARGET_INTERVAL_SECONDS = 1.5

let poseLandmarker: PoseLandmarker | null = null

async function ensurePoseLandmarker(): Promise<PoseLandmarker> {
  if (poseLandmarker) return poseLandmarker
  const vision = await FilesetResolver.forVisionTasks('/mediapipe/wasm')
  const options = {
    baseOptions: {
      modelAssetPath: '/mediapipe/pose_landmarker_lite.task',
      delegate: 'GPU' as const,
    },
    runningMode: 'VIDEO' as const,
    numPoses: 1,
  }
  try {
    poseLandmarker = await PoseLandmarker.createFromOptions(vision, options)
  } catch {
    poseLandmarker = await PoseLandmarker.createFromOptions(vision, {
      ...options,
      baseOptions: {
        modelAssetPath: options.baseOptions.modelAssetPath,
        delegate: 'CPU' as const,
      },
    })
  }
  return poseLandmarker
}

function toFrame(landmarks: NormalizedLandmark[], timestampMs: number): PostureFramePayload {
  const points: PostureFramePayload['points'] = {}
  for (const [name, index] of Object.entries(POSE_INDEXES)) {
    const landmark = landmarks[index]
    if (!landmark) continue
    points[name] = { x: landmark.x, y: landmark.y, score: landmark.visibility ?? 1 }
  }
  return { timestampMs, points }
}

function waitForMetadata(video: HTMLVideoElement): Promise<void> {
  return new Promise((resolve, reject) => {
    if (video.readyState >= 1) {
      resolve()
      return
    }
    const timer = window.setTimeout(() => {
      cleanup()
      reject(new Error('视频加载超时，请重试或换用 Chrome/Edge 打开'))
    }, 15000)
    const cleanup = () => {
      window.clearTimeout(timer)
      video.removeEventListener('loadedmetadata', onLoaded)
      video.removeEventListener('error', onError)
    }
    const onLoaded = () => {
      cleanup()
      resolve()
    }
    const onError = () => {
      cleanup()
      reject(new Error('视频无法读取，请确认已上传试讲视频'))
    }
    video.addEventListener('loadedmetadata', onLoaded, { once: true })
    video.addEventListener('error', onError, { once: true })
  })
}

function seekTo(video: HTMLVideoElement, time: number): Promise<void> {
  return new Promise((resolve, reject) => {
    const timer = window.setTimeout(() => {
      cleanup()
      reject(new Error('视频定位超时，请重试'))
    }, 8000)
    const cleanup = () => {
      window.clearTimeout(timer)
      video.removeEventListener('seeked', onSeeked)
      video.removeEventListener('error', onError)
    }
    const onSeeked = () => {
      cleanup()
      resolve()
    }
    const onError = () => {
      cleanup()
      reject(new Error('视频解码失败，请重试'))
    }
    video.addEventListener('seeked', onSeeked, { once: true })
    video.addEventListener('error', onError, { once: true })
    video.currentTime = time
  })
}

/**
 * 对本地视频（blob URL）抽帧并提取姿态关键点。
 *
 * @param url 可访问的视频地址（如试讲视频的 blob URL）
 * @param onProgress 进度回调：(已处理帧, 总帧数)
 * @returns 至少 1 帧（无人像的帧会被跳过）；可能少于总帧数
 */
export async function extractPoseFramesFromVideo(
  url: string,
  onProgress?: (done: number, total: number) => void,
): Promise<PostureFramePayload[]> {
  const video = document.createElement('video')
  video.src = url
  video.muted = true
  video.playsInline = true
  video.preload = 'auto'
  document.body.appendChild(video)
  try {
    await waitForMetadata(video)
    const duration = video.duration
    if (!Number.isFinite(duration) || duration <= 0.2) {
      throw new Error('视频时长无效，无法分析')
    }
    const landmarker = await ensurePoseLandmarker()
    const total = Math.min(
      MAX_FRAMES,
      Math.max(2, Math.ceil(duration / TARGET_INTERVAL_SECONDS)),
    )
    const frames: PostureFramePayload[] = []
    let lastTimestamp = 0
    for (let i = 0; i < total; i++) {
      // 避开首尾各一小段，时间点取每段中点
      const time = Math.min(duration - 0.08, Math.max(0, ((i + 0.5) * duration) / total))
      await seekTo(video, time)
      await new Promise<void>((resolve) => window.requestAnimationFrame(() => resolve()))
      const timestamp = Math.max(Math.round(performance.now()), lastTimestamp + 1)
      lastTimestamp = timestamp
      const result = landmarker.detectForVideo(video, timestamp)
      const landmarks = result.landmarks?.[0] ?? []
      if (landmarks.length > 0) {
        frames.push(toFrame(landmarks, Math.round(time * 1000)))
      }
      onProgress?.(i + 1, total)
    }
    return frames
  } finally {
    video.pause()
    video.removeAttribute('src')
    video.load()
    video.remove()
  }
}
