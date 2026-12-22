<script setup lang="ts">
/* 页面导读（登录）：
 * - 密码登录：submitPassword() 校验表单 → login()，验证码一次性提交；
 * - 图形验证码：useCaptcha() 管理 captchaId / image / debugCode，失败后 refresh；
 * - 验证码登录：submitCode() 和 requestCode()（带倒计时、区分登录/注册/重置场景）；
 * - 成功后 auth.setSession(session) 并根据 redirect 跳回来源页；
 * - 后端对应 AuthController / AuthServiceImpl；验证码和失败计数状态在 CacheStore。
 */
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import AuthShell from '../components/AuthShell.vue'
import CaptchaField from '../components/CaptchaField.vue'
import { useCaptcha } from '../composables/useCaptcha'
import { getParamKey, login, loginByCode, sendCode } from '../api/auth'
import { useAuthStore } from '../stores/auth'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()

const activeTab = ref<'password' | 'code'>('password')
const passwordRef = ref<FormInstance>()
const codeRef = ref<FormInstance>()
const loading = ref(false)
const codeLoading = ref(false)
const sending = ref(false)
const countdown = ref(0)
let timer: number | undefined

// 「账号密码」页签与「验证码登录」页签各自持有独立的图形验证码状态，互不影响
const {
  captchaId: loginCaptchaId,
  captchaCode: loginCaptchaCode,
  image: loginCaptchaImage,
  debugCode: loginDebugCode,
  loading: loginCaptchaLoading,
  refresh: refreshLoginCaptcha,
} = useCaptcha()

const {
  captchaId: sendCaptchaId,
  captchaCode: sendCaptchaCode,
  image: sendCaptchaImage,
  debugCode: sendDebugCode,
  loading: sendCaptchaLoading,
  refresh: refreshSendCaptcha,
} = useCaptcha()

const passwordForm = reactive({ username: '', password: '' })
const codeForm = reactive({ target: '', code: '' })

let paramKeyPromise: Promise<CryptoKey | null> | null = null

function base64ToBytes(base64: string): Uint8Array {
  const binary = atob(base64)
  const bytes = new Uint8Array(binary.length)
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i)
  }
  return bytes
}

function bytesToBase64(bytes: Uint8Array): string {
  let binary = ''
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i])
  }
  return btoa(binary)
}

async function loadParamKey(): Promise<CryptoKey | null> {
  if (typeof crypto === 'undefined' || !crypto.subtle) {
    return null
  }
  if (!paramKeyPromise) {
    paramKeyPromise = getParamKey()
      .then(async (keyInfo) => {
        if (!keyInfo?.publicKey) {
          return null
        }
        return crypto.subtle.importKey(
          'spki',
          base64ToBytes(keyInfo.publicKey),
          { name: 'RSA-OAEP', hash: 'SHA-256' },
          false,
          ['encrypt'],
        )
      })
      .catch(() => null)
  }
  return paramKeyPromise
}

/** 用服务端公钥加密登录密码（ENC1:<Base64>）；浏览器不支持 WebCrypto（如非 HTTPS 的局域网 IP）时退回明文 */
async function encryptPassword(plain: string): Promise<string> {
  try {
    const key = await loadParamKey()
    if (!key) {
      return plain
    }
    const encrypted = await crypto.subtle.encrypt(
      { name: 'RSA-OAEP' },
      key,
      new TextEncoder().encode(plain),
    )
    return `ENC1:${bytesToBase64(new Uint8Array(encrypted))}`
  } catch {
    return plain
  }
}

const passwordRules: FormRules = {
  username: [{ required: true, message: '请输入学号 / 工号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
}

const codeRules: FormRules = {
  target: [{ required: true, message: '请输入手机号或邮箱', trigger: 'blur' }],
  code: [{ required: true, message: '请输入验证码', trigger: 'blur' }],
}

const redirectTarget = computed(() => {
  const target = route.query.redirect
  return typeof target === 'string' && target.startsWith('/') ? target : '/'
})

function startCountdown(seconds: number) {
  countdown.value = seconds
  window.clearInterval(timer)
  timer = window.setInterval(() => {
    countdown.value -= 1
    if (countdown.value <= 0) {
      window.clearInterval(timer)
    }
  }, 1000)
}

async function submitPassword() {
  const valid = await passwordRef.value?.validate().catch(() => false)
  if (!valid) {
    return
  }
  if (!loginCaptchaCode.value.trim()) {
    ElMessage.warning('请输入图形验证码')
    return
  }
  loading.value = true
  try {
    const session = await login({
      username: passwordForm.username.trim(),
      password: await encryptPassword(passwordForm.password),
      captchaId: loginCaptchaId.value,
      captchaCode: loginCaptchaCode.value.trim(),
    })
    auth.setSession(session)
    ElMessage.success(`欢迎回来，${session.realName}`)
    await router.replace(redirectTarget.value)
  } catch {
    // 图形验证码一次性使用，失败后只换登录页签自己的这一张
    await refreshLoginCaptcha()
  } finally {
    loading.value = false
  }
}

async function submitCode() {
  const valid = await codeRef.value?.validate().catch(() => false)
  if (!valid) {
    return
  }
  codeLoading.value = true
  try {
    const session = await loginByCode({
      target: codeForm.target.trim(),
      code: codeForm.code.trim(),
    })
    auth.setSession(session)
    ElMessage.success(`欢迎回来，${session.realName}`)
    await router.replace(redirectTarget.value)
  } finally {
    codeLoading.value = false
  }
}

async function requestCode() {
  if (!codeForm.target.trim()) {
    ElMessage.warning('请先输入手机号或邮箱')
    return
  }
  if (!sendCaptchaCode.value.trim()) {
    ElMessage.warning('请输入图形验证码')
    return
  }
  sending.value = true
  try {
    const res = await sendCode({
      target: codeForm.target.trim(),
      scene: 'LOGIN',
      captchaId: sendCaptchaId.value,
      captchaCode: sendCaptchaCode.value.trim(),
    })
    startCountdown(res.resendSeconds)
    ElMessage.success(
      res.debugCode
        ? `验证码已发送（开发模式：${res.debugCode}）`
        : res.message || '验证码已发送',
    )
    await refreshSendCaptcha()
  } catch {
    await refreshSendCaptcha()
  } finally {
    sending.value = false
  }
}

function ssoLogin() {
  // 经 Vite 代理同源跳转；生产环境由网关转发 /api
  window.location.href = '/api/v1/auth/cas/login'
}

onMounted(() => {
  refreshLoginCaptcha()
  refreshSendCaptcha()
})

onBeforeUnmount(() => {
  window.clearInterval(timer)
})
</script>

<template>
  <AuthShell title="欢迎回来" subtitle="登录后继续你的 AI 试讲训练与考核">
    <el-tabs v-model="activeTab" class="login-tabs">
      <el-tab-pane label="账号密码" name="password">
        <el-form
          ref="passwordRef"
          :model="passwordForm"
          :rules="passwordRules"
          label-position="top"
          size="large"
          hide-required-asterisk
          @keyup.enter="submitPassword"
        >
          <el-form-item label="学号 / 工号" prop="username">
            <el-input
              v-model="passwordForm.username"
              placeholder="请输入学号或工号"
              autocomplete="username"
            />
          </el-form-item>
          <el-form-item label="密码" prop="password">
            <el-input
              v-model="passwordForm.password"
              type="password"
              placeholder="请输入密码"
              show-password
              autocomplete="current-password"
            />
          </el-form-item>
          <el-form-item label="图形验证码">
            <CaptchaField
              v-model="loginCaptchaCode"
              :image="loginCaptchaImage"
              :debug-code="loginDebugCode"
              :loading="loginCaptchaLoading"
              @refresh="refreshLoginCaptcha"
              @submit="submitPassword"
            />
          </el-form-item>
          <el-button
            type="primary"
            class="auth-submit"
            :loading="loading"
            @click="submitPassword"
          >
            登 录
          </el-button>
        </el-form>
      </el-tab-pane>

      <el-tab-pane label="验证码登录" name="code">
        <el-form
          ref="codeRef"
          :model="codeForm"
          :rules="codeRules"
          label-position="top"
          size="large"
          hide-required-asterisk
        >
          <el-form-item label="手机号 / 邮箱" prop="target">
            <el-input
              v-model="codeForm.target"
              placeholder="请输入注册时绑定的手机号或邮箱"
              autocomplete="username"
            />
          </el-form-item>
          <el-form-item label="图形验证码">
            <CaptchaField
              v-model="sendCaptchaCode"
              :image="sendCaptchaImage"
              :debug-code="sendDebugCode"
              :loading="sendCaptchaLoading"
              @refresh="refreshSendCaptcha"
            />
          </el-form-item>
          <el-form-item label="验证码" prop="code">
            <el-input
              v-model="codeForm.code"
              placeholder="6 位验证码"
              maxlength="6"
              autocomplete="one-time-code"
              @keyup.enter="submitCode"
            >
              <template #append>
                <el-button
                  :disabled="countdown > 0 || sending"
                  :loading="sending"
                  @click="requestCode"
                >
                  {{ countdown > 0 ? `${countdown}s 后重发` : '获取验证码' }}
                </el-button>
              </template>
            </el-input>
          </el-form-item>
          <div class="code-tip">未注册的手机号 / 邮箱不会收到验证码，请先注册。</div>
          <el-button
            type="primary"
            class="auth-submit"
            :loading="codeLoading"
            @click="submitCode"
          >
            登 录
          </el-button>
        </el-form>
      </el-tab-pane>
    </el-tabs>

    <div class="sso-divider"><span>或</span></div>
    <el-button class="sso-button" @click="ssoLogin">使用学校统一身份认证登录</el-button>
    <p class="sso-hint">统一身份认证使用独立的学校账号，与本地账号密码互不相通。</p>

    <div class="auth-links">
      <RouterLink to="/forgot-password">忘记密码</RouterLink>
      <span>
        还没有账号？
        <RouterLink to="/register">立即注册</RouterLink>
      </span>
    </div>
  </AuthShell>
</template>

<style scoped>
.login-tabs :deep(.el-tabs__header) {
  margin-bottom: 22px;
}

.login-tabs :deep(.el-tabs__item) {
  font-size: 14px;
}

.login-tabs :deep(.el-form-item__label) {
  padding-bottom: 4px;
  font-size: 13px;
  color: #5c6b7a;
}

.code-tip {
  margin: -6px 0 14px;
  font-size: 12px;
  color: #9aa7b4;
}

.sso-divider {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 22px 0 14px;
  font-size: 12px;
  color: #b3bfca;
}

.sso-divider::before,
.sso-divider::after {
  flex: 1;
  height: 1px;
  content: '';
  background: #edf1f5;
}

.sso-button {
  width: 100%;
  height: 42px;
  color: var(--brand-500);
  background: #f4f9fc;
  border-color: #d7e6ef;
}

.sso-button:hover {
  color: var(--brand-400);
  background: #eaf4fa;
  border-color: var(--brand-400);
}

.sso-hint {
  margin: 9px 0 0;
  font-size: 11px;
  line-height: 1.6;
  color: #a1adba;
  text-align: center;
}

/* sm：压缩页签内边距，统一认证按钮保持 44px 触控高度 */
@media (max-width: 640px) {
  .login-tabs :deep(.el-tabs__item) {
    padding: 0 10px;
    font-size: 13px;
  }

  .sso-button {
    height: 44px;
  }

  .sso-hint {
    text-align: left;
  }
}
</style>
