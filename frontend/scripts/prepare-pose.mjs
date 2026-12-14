/**
 * 准备 MediaPipe Pose 浏览器端资源：
 *  - 复制 node_modules/@mediapipe/tasks-vision/wasm → public/mediapipe/wasm
 *  - 下载 pose_landmarker_lite.task 模型 → public/mediapipe/pose_landmarker_lite.task
 *
 * 运行：npm run prepare-pose
 * 网络受限时也可手动把模型文件放到上述路径。
 */
import { copyFileSync, existsSync, mkdirSync, readdirSync, writeFileSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..')
const wasmSrc = resolve(root, 'node_modules/@mediapipe/tasks-vision/wasm')
const outDir = resolve(root, 'public/mediapipe')
const wasmDest = resolve(outDir, 'wasm')
const modelPath = resolve(outDir, 'pose_landmarker_lite.task')
const modelUrl =
  'https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/1/pose_landmarker_lite.task'

if (!existsSync(wasmSrc)) {
  console.error('未找到 @mediapipe/tasks-vision，请先执行 npm install')
  process.exit(1)
}
mkdirSync(wasmDest, { recursive: true })
for (const file of readdirSync(wasmSrc)) {
  copyFileSync(resolve(wasmSrc, file), resolve(wasmDest, file))
}

if (!existsSync(modelPath)) {
  console.log('下载姿态模型：', modelUrl)
  const response = await fetch(modelUrl)
  if (!response.ok) {
    console.error(`模型下载失败 HTTP ${response.status}，请手动下载放到 ${modelPath}`)
    process.exit(1)
  }
  writeFileSync(modelPath, Buffer.from(await response.arrayBuffer()))
}
console.log('MediaPipe Pose 资源已就绪：', outDir)
