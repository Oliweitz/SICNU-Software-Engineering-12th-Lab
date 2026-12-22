/* 代码导读（验证码状态）：
 * - refresh(): 调 getCaptcha() 获取新的 captchaId、图片 data URL 与调试用 debugCode；
 * - 图形验证码一次性使用，校验失败后页面必须再次 refresh，不能复用旧 captchaId；
 * - Login.vue 等页面只绑定 captchaCode 和 refresh，不关心接口返回结构。
 */
import { ref } from 'vue'
import { getCaptcha } from '../api/auth'

/**
 * 图形验证码状态：每次调用返回一组独立状态（各发送通道各自 refresh、互不影响）；
 * 服务端验证码一次性使用，每次使用后调用 refresh() 换新。
 */
export function useCaptcha() {
  const captchaId = ref('')
  const captchaCode = ref('')
  const image = ref('')
  const debugCode = ref<string | null>(null)
  const loading = ref(false)

  async function refresh() {
    loading.value = true
    try {
      const data = await getCaptcha()
      captchaId.value = data.captchaId
      captchaCode.value = ''
      image.value = data.image
      debugCode.value = data.debugCode ?? null
    } finally {
      loading.value = false
    }
  }

  return { captchaId, captchaCode, image, debugCode, loading, refresh }
}
