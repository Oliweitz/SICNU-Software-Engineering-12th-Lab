import { getAsrTask, type AsrTask } from '../api/trial'

const POLL_INTERVAL_MS = 2000
const POLL_TIMEOUT_MS = 10 * 60 * 1000

export function isAsrTaskActive(task: AsrTask | null | undefined): boolean {
  return task?.status === 'PENDING' || task?.status === 'RUNNING'
}

export function asrTaskStatusText(task: AsrTask | null | undefined): string {
  switch (task?.status) {
    case 'PENDING':
      return '等待处理'
    case 'RUNNING':
      return '正在识别'
    case 'SUCCEEDED':
      return '识别完成'
    case 'FAILED':
      return '识别失败'
    default:
      return '尚未开始'
  }
}

/**
 * 每 2 秒查询一次任务，直到成功、失败或调用方中止。
 * AbortSignal 会同时清理等待定时器，页面卸载后不会继续轮询。
 */
export async function pollAsrTask(
  initialTask: AsrTask,
  onUpdate: (task: AsrTask) => void,
  signal: AbortSignal,
): Promise<AsrTask> {
  let task = initialTask
  onUpdate(task)
  const deadline = Date.now() + POLL_TIMEOUT_MS
  while (isAsrTaskActive(task)) {
    if (Date.now() >= deadline) {
      throw new Error('语音识别等待超时，请稍后刷新状态或重试')
    }
    await delay(POLL_INTERVAL_MS, signal)
    const latest = await getAsrTask(task.trialId)
    if (signal.aborted) throw abortError()
    if (!latest) {
      throw new Error('语音识别任务不存在或音频已替换，请刷新后重试')
    }
    task = latest
    onUpdate(task)
  }
  return task
}

function delay(milliseconds: number, signal: AbortSignal): Promise<void> {
  return new Promise((resolve, reject) => {
    if (signal.aborted) {
      reject(abortError())
      return
    }
    const timer = window.setTimeout(() => {
      signal.removeEventListener('abort', onAbort)
      resolve()
    }, milliseconds)
    const onAbort = () => {
      window.clearTimeout(timer)
      signal.removeEventListener('abort', onAbort)
      reject(abortError())
    }
    signal.addEventListener('abort', onAbort, { once: true })
  })
}

function abortError(): Error {
  const error = new Error('已停止语音识别状态轮询')
  error.name = 'AbortError'
  return error
}
