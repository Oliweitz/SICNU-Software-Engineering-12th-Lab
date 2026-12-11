import { ref, watch } from 'vue'

/** 合成音量上限：实际总增益 = volume * 0.12，避免环境声过于刺耳 */
const MASTER_GAIN = 0.12
/** 白噪声循环片段长度（秒） */
const NOISE_BUFFER_SECONDS = 2
/** 低通截止频率，让白噪声听起来像闷闷的教室环境底噪 */
const NOISE_FILTER_HZ = 800
/** 空调 / 人声底噪的极低频振荡 */
const HUM_FREQUENCY_HZ = 90
const HUM_GAIN = 0.035
/** 开启时的淡入时间（秒） */
const FADE_IN_SECONDS = 0.15

type AudioContextConstructor = typeof AudioContext

function resolveAudioContextConstructor(): AudioContextConstructor | null {
  if (typeof window === 'undefined') return null
  const audioWindow = window as unknown as {
    AudioContext?: AudioContextConstructor
    webkitAudioContext?: AudioContextConstructor
  }
  return audioWindow.AudioContext ?? audioWindow.webkitAudioContext ?? null
}

function clampVolume(value: number) {
  if (!Number.isFinite(value)) return 0
  return Math.min(1, Math.max(0, value))
}

/**
 * 虚拟课堂氛围音：使用 Web Audio API 实时合成白噪声 + 低频底噪。
 * AudioContext 只在用户点击开启后创建，组件卸载时调用 dispose()。
 */
export function useAmbientSound() {
  const supported = ref(Boolean(resolveAudioContextConstructor()))
  const enabled = ref(false)
  const volume = ref(0.25)

  let context: AudioContext | null = null
  let masterGain: GainNode | null = null
  let noiseSource: AudioBufferSourceNode | null = null
  let noiseFilter: BiquadFilterNode | null = null
  let humOscillator: OscillatorNode | null = null
  let humGain: GainNode | null = null
  let graphReady = false
  let disposed = false

  function masterGainTarget() {
    return clampVolume(volume.value) * MASTER_GAIN
  }

  function createNoiseBuffer(audioContext: AudioContext) {
    const frameCount = Math.floor(audioContext.sampleRate * NOISE_BUFFER_SECONDS)
    const buffer = audioContext.createBuffer(1, frameCount, audioContext.sampleRate)
    const samples = buffer.getChannelData(0)
    for (let index = 0; index < samples.length; index += 1) {
      samples[index] = Math.random() * 2 - 1
    }
    return buffer
  }

  function ensureGraph() {
    if (graphReady && context) return

    const AudioContextCtor = resolveAudioContextConstructor()
    if (!AudioContextCtor) {
      supported.value = false
      throw new Error('当前浏览器不支持 Web Audio API')
    }

    try {
      context = new AudioContextCtor()
    } catch (error) {
      supported.value = false
      throw error
    }

    const audioContext = context
    masterGain = audioContext.createGain()
    masterGain.gain.value = 0
    masterGain.connect(audioContext.destination)

    noiseFilter = audioContext.createBiquadFilter()
    noiseFilter.type = 'lowpass'
    noiseFilter.frequency.value = NOISE_FILTER_HZ
    noiseFilter.Q.value = 0.7

    noiseSource = audioContext.createBufferSource()
    noiseSource.buffer = createNoiseBuffer(audioContext)
    noiseSource.loop = true
    noiseSource.connect(noiseFilter)
    noiseFilter.connect(masterGain)

    humOscillator = audioContext.createOscillator()
    humOscillator.type = 'sine'
    humOscillator.frequency.value = HUM_FREQUENCY_HZ
    humGain = audioContext.createGain()
    humGain.gain.value = HUM_GAIN
    humOscillator.connect(humGain)
    humGain.connect(masterGain)

    noiseSource.start()
    humOscillator.start()
    graphReady = true
  }

  function applyVolume() {
    if (!context || !masterGain || !enabled.value) return
    const now = context.currentTime
    masterGain.gain.cancelScheduledValues(now)
    masterGain.gain.setTargetAtTime(masterGainTarget(), now, 0.05)
  }

  async function start() {
    if (disposed) {
      throw new Error('氛围音已释放，无法继续播放')
    }
    ensureGraph()
    if (!context || !masterGain) return

    const audioContext = context
    // AudioContext 必须由用户手势触发创建 / resume，以满足浏览器自动播放策略
    await audioContext.resume()
    if (disposed || context !== audioContext || !masterGain) return

    const now = audioContext.currentTime
    masterGain.gain.cancelScheduledValues(now)
    masterGain.gain.setValueAtTime(0, now)
    masterGain.gain.linearRampToValueAtTime(masterGainTarget(), now + FADE_IN_SECONDS)
    enabled.value = true
  }

  async function stop() {
    enabled.value = false
    if (!context || !masterGain) return

    const audioContext = context
    const now = audioContext.currentTime
    masterGain.gain.cancelScheduledValues(now)
    masterGain.gain.setValueAtTime(0, now)
    if (audioContext.state === 'running') {
      try {
        await audioContext.suspend()
      } catch {
        // 即使 suspend 失败，增益已归零，不会继续发声
      }
    }
  }

  async function toggle() {
    if (enabled.value) {
      await stop()
    } else {
      await start()
    }
  }

  function dispose() {
    if (disposed) return
    disposed = true
    enabled.value = false

    if (masterGain) {
      try {
        masterGain.gain.value = 0
      } catch {
        // AudioContext 已关闭时忽略
      }
    }
    try {
      noiseSource?.stop()
    } catch {
      // 音源可能尚未启动或已停止
    }
    try {
      humOscillator?.stop()
    } catch {
      // 振荡器可能尚未启动或已停止
    }

    noiseSource?.disconnect()
    noiseFilter?.disconnect()
    humOscillator?.disconnect()
    humGain?.disconnect()
    masterGain?.disconnect()

    const audioContext = context
    context = null
    masterGain = null
    noiseSource = null
    noiseFilter = null
    humOscillator = null
    humGain = null
    graphReady = false

    if (audioContext && audioContext.state !== 'closed') {
      void audioContext.close().catch(() => {
        // 页面卸载时关闭失败无需提示
      })
    }
  }

  watch(volume, applyVolume)

  return { enabled, volume, supported, start, stop, toggle, dispose }
}
