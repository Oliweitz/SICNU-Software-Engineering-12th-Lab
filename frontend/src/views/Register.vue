<script setup lang="ts">
import { onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import AuthShell from '../components/AuthShell.vue'
import CaptchaField from '../components/CaptchaField.vue'
import { useCaptcha } from '../composables/useCaptcha'
import { register, sendCode } from '../api/auth'
import { listDictItems, type DictItem } from '../api/dict'

const router = useRouter()
const formRef = ref<FormInstance>()
const loading = ref(false)
const smsSending = ref(false)
const emailSending = ref(false)
const smsCountdown = ref(0)
const emailCountdown = ref(0)
let smsTimer: number | undefined
let emailTimer: number | undefined

// 短信与邮箱两条发送通道各自持有独立的图形验证码状态：
// 各自刷新/消费互不影响，也不影响已填写的 smsCode / emailCode
const {
  captchaId: smsCaptchaId,
  captchaCode: smsCaptchaCode,
  image: smsCaptchaImage,
  debugCode: smsDebugCode,
  loading: smsCaptchaLoading,
  refresh: refreshSmsCaptcha,
} = useCaptcha()

const {
  captchaId: emailCaptchaId,
  captchaCode: emailCaptchaCode,
  image: emailCaptchaImage,
  debugCode: emailDebugCode,
  loading: emailCaptchaLoading,
  refresh: refreshEmailCaptcha,
} = useCaptcha()

const smsCaptchaOpen = ref(false)
const emailCaptchaOpen = ref(false)

const PHONE_PATTERN = /^1[3-9]\d{9}$/
const EMAIL_PATTERN = /^[^@\s]+@[^@\s]+\.[^@\s]+$/

const form = reactive({
  username: '',
  realName: '',
  phone: '',
  smsCode: '',
  email: '',
  emailCode: '',
  major: '',
  grade: '',
  password: '',
  confirmPassword: '',
})

// 专业 / 年级来自数据字典（GET /api/v1/dicts/{dictType}），避免前端硬编码枚举
const majors = ref<DictItem[]>([])
const grades = ref<DictItem[]>([])

const rules: FormRules = {
  username: [
    { required: true, message: '请输入学号 / 工号', trigger: 'blur' },
    {
      pattern: /^[A-Za-z0-9_]{4,50}$/,
      message: '只能包含字母、数字、下划线，长度 4-50',
      trigger: 'blur',
    },
  ],
  realName: [{ required: true, message: '请输入真实姓名', trigger: 'blur' }],
  phone: [
    { required: true, message: '请输入手机号', trigger: 'blur' },
    { pattern: /^1[3-9]\d{9}$/, message: '请输入正确的手机号', trigger: 'blur' },
  ],
  smsCode: [{ required: true, message: '请输入短信验证码', trigger: 'blur' }],
  email: [{ type: 'email', message: '邮箱格式不正确', trigger: 'blur' }],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, max: 32, message: '密码长度须为 6-32 位', trigger: 'blur' },
  ],
  confirmPassword: [
    { required: true, message: '请再次输入密码', trigger: 'blur' },
    {
      validator: (_rule: unknown, value: string, callback: (error?: Error) => void) => {
        if (value !== form.password) {
          callback(new Error('两次输入的密码不一致'))
        } else {
          callback()
        }
      },
      trigger: 'blur',
    },
  ],
}

function startCountdown(kind: 'sms' | 'email', seconds: number) {
  if (kind === 'sms') {
    smsCountdown.value = seconds
    window.clearInterval(smsTimer)
    smsTimer = window.setInterval(() => {
      smsCountdown.value -= 1
      if (smsCountdown.value <= 0) {
        window.clearInterval(smsTimer)
      }
    }, 1000)
  } else {
    emailCountdown.value = seconds
    window.clearInterval(emailTimer)
    emailTimer = window.setInterval(() => {
      emailCountdown.value -= 1
      if (emailCountdown.value <= 0) {
        window.clearInterval(emailTimer)
      }
    }, 1000)
  }
}

function openSmsCaptcha() {
  if (smsCountdown.value > 0 || smsSending.value) {
    return
  }
  const phone = form.phone.trim()
  if (!phone) {
    ElMessage.warning('请先输入手机号')
    return
  }
  if (!PHONE_PATTERN.test(phone)) {
    ElMessage.warning('请输入正确的手机号')
    return
  }
  smsCaptchaOpen.value = true
  if (!smsCaptchaImage.value) {
    void refreshSmsCaptcha()
  }
}

async function confirmSendSms() {
  if (!form.phone.trim()) {
    ElMessage.warning('请先输入手机号')
    return
  }
  if (!smsCaptchaCode.value.trim()) {
    ElMessage.warning('请输入图形验证码')
    return
  }
  smsSending.value = true
  try {
    const res = await sendCode({
      target: form.phone.trim(),
      scene: 'REGISTER',
      captchaId: smsCaptchaId.value,
      captchaCode: smsCaptchaCode.value.trim(),
    })
    startCountdown('sms', res.resendSeconds)
    ElMessage.success(
      res.debugCode ? `短信验证码已发送（开发模式：${res.debugCode}）` : res.message,
    )
    smsCaptchaOpen.value = false
  } catch {
    // 图形验证码一次性消耗：仅刷新短信通道自己的验证码，不影响邮箱通道
  } finally {
    smsSending.value = false
    // 无论成功或失败都换一张新图（旧图已被消费），但只换短信通道这一张
    smsCaptchaCode.value = ''
    void refreshSmsCaptcha().catch(() => {
      smsCaptchaImage.value = ''
    })
  }
}

function openEmailCaptcha() {
  if (emailCountdown.value > 0 || emailSending.value) {
    return
  }
  const email = form.email.trim()
  if (!email) {
    ElMessage.warning('请先输入邮箱')
    return
  }
  if (!EMAIL_PATTERN.test(email)) {
    ElMessage.warning('邮箱格式不正确')
    return
  }
  emailCaptchaOpen.value = true
  if (!emailCaptchaImage.value) {
    void refreshEmailCaptcha()
  }
}

async function confirmSendEmailCode() {
  if (!form.email.trim()) {
    ElMessage.warning('请先输入邮箱')
    return
  }
  if (!emailCaptchaCode.value.trim()) {
    ElMessage.warning('请输入图形验证码')
    return
  }
  emailSending.value = true
  try {
    const res = await sendCode({
      target: form.email.trim(),
      scene: 'REGISTER',
      captchaId: emailCaptchaId.value,
      captchaCode: emailCaptchaCode.value.trim(),
    })
    startCountdown('email', res.resendSeconds)
    ElMessage.success(
      res.debugCode ? `邮箱验证码已发送（开发模式：${res.debugCode}）` : res.message,
    )
    emailCaptchaOpen.value = false
  } catch {
    // 图形验证码一次性消耗：仅刷新邮箱通道自己的验证码，不影响短信通道
  } finally {
    emailSending.value = false
    emailCaptchaCode.value = ''
    void refreshEmailCaptcha().catch(() => {
      emailCaptchaImage.value = ''
    })
  }
}

async function submit() {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) {
    return
  }
  if (form.email.trim() && !form.emailCode.trim()) {
    ElMessage.warning('填写邮箱后需要完成邮箱验证')
    return
  }
  loading.value = true
  try {
    await register({
      username: form.username.trim(),
      realName: form.realName.trim(),
      password: form.password,
      confirmPassword: form.confirmPassword,
      phone: form.phone.trim(),
      smsCode: form.smsCode.trim(),
      email: form.email.trim() || undefined,
      emailCode: form.emailCode.trim() || undefined,
      major: form.major || undefined,
      grade: form.grade || undefined,
    })
    ElMessage.success('注册成功，请使用新账号登录')
    await router.replace('/login')
  } catch {
    // 错误提示由 http 拦截器统一展示；注册提交不消耗图形验证码，失败后无需刷新
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  try {
    const [majorItems, gradeItems] = await Promise.all([
      listDictItems('major'),
      listDictItems('grade'),
    ])
    majors.value = majorItems
    grades.value = gradeItems
  } catch {
    // 字典接口异常时保留空选项，不影响账号注册主体流程
  }
})

onBeforeUnmount(() => {
  window.clearInterval(smsTimer)
  window.clearInterval(emailTimer)
})
</script>

<template>
  <AuthShell
    title="创建账号"
    subtitle="注册后即可加入班级、领取试讲任务并查看 AI 评测报告"
    wide
  >
    <el-form
      ref="formRef"
      :model="form"
      :rules="rules"
      label-position="top"
      size="large"
      hide-required-asterisk
    >
      <div class="grid-2">
        <el-form-item label="学号 / 工号" prop="username">
          <el-input v-model="form.username" placeholder="4-50 位字母、数字或下划线" />
        </el-form-item>
        <el-form-item label="真实姓名" prop="realName">
          <el-input v-model="form.realName" placeholder="用于证书与评测报告" />
        </el-form-item>
      </div>

      <div class="grid-2">
        <el-form-item label="手机号" prop="phone">
          <el-input v-model="form.phone" placeholder="用于短信登录与找回密码" maxlength="11" />
        </el-form-item>
        <el-form-item label="短信验证码" prop="smsCode">
          <el-input v-model="form.smsCode" placeholder="6 位验证码" maxlength="6">
            <template #append>
              <el-button
                :disabled="smsCountdown > 0 || smsSending"
                :loading="smsSending"
                @click="openSmsCaptcha"
              >
                {{ smsCountdown > 0 ? `${smsCountdown}s` : '发送验证码' }}
              </el-button>
            </template>
          </el-input>
        </el-form-item>
      </div>

      <div v-if="smsCaptchaOpen" class="captcha-confirm">
        <div class="captcha-confirm-title">发送短信验证码前请填写图形验证码（仅短信通道）</div>
        <CaptchaField
          v-model="smsCaptchaCode"
          :image="smsCaptchaImage"
          :debug-code="smsDebugCode"
          :loading="smsCaptchaLoading"
          @refresh="refreshSmsCaptcha"
          @submit="confirmSendSms"
        />
        <div class="captcha-confirm-actions">
          <el-button link type="info" @click="smsCaptchaOpen = false">取消</el-button>
          <el-button type="primary" :loading="smsSending" @click="confirmSendSms">
            确认发送短信验证码
          </el-button>
        </div>
      </div>

      <div class="grid-2">
        <el-form-item label="邮箱（选填）" prop="email">
          <el-input v-model="form.email" placeholder="填写后可使用邮箱验证码登录" />
        </el-form-item>
        <el-form-item label="邮箱验证码">
          <el-input
            v-model="form.emailCode"
            placeholder="填写邮箱后必填"
            maxlength="6"
            :disabled="!form.email"
          >
            <template #append>
              <el-button
                :disabled="!form.email || emailCountdown > 0 || emailSending"
                :loading="emailSending"
                @click="openEmailCaptcha"
              >
                {{ emailCountdown > 0 ? `${emailCountdown}s` : '发送验证码' }}
              </el-button>
            </template>
          </el-input>
        </el-form-item>
      </div>

      <div v-if="emailCaptchaOpen" class="captcha-confirm">
        <div class="captcha-confirm-title">发送邮箱验证码前请填写图形验证码（仅邮箱通道）</div>
        <CaptchaField
          v-model="emailCaptchaCode"
          :image="emailCaptchaImage"
          :debug-code="emailDebugCode"
          :loading="emailCaptchaLoading"
          @refresh="refreshEmailCaptcha"
          @submit="confirmSendEmailCode"
        />
        <div class="captcha-confirm-actions">
          <el-button link type="info" @click="emailCaptchaOpen = false">取消</el-button>
          <el-button type="primary" :loading="emailSending" @click="confirmSendEmailCode">
            确认发送邮箱验证码
          </el-button>
        </div>
      </div>

      <div class="grid-2">
        <el-form-item label="专业（选填）">
          <el-select v-model="form.major" placeholder="请选择专业" clearable>
            <el-option
              v-for="item in majors"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="年级（选填）">
          <el-select v-model="form.grade" placeholder="请选择入学年份" clearable>
            <el-option
              v-for="item in grades"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </el-form-item>
      </div>

      <div class="grid-2">
        <el-form-item label="密码" prop="password">
          <el-input
            v-model="form.password"
            type="password"
            show-password
            placeholder="6-32 位"
            autocomplete="new-password"
          />
        </el-form-item>
        <el-form-item label="确认密码" prop="confirmPassword">
          <el-input
            v-model="form.confirmPassword"
            type="password"
            show-password
            placeholder="再次输入密码"
            autocomplete="new-password"
          />
        </el-form-item>
      </div>

      <div class="register-tip">
        短信与邮箱验证码各自独立：点击对应「发送验证码」后填写该通道的图形验证码即可，互不影响；提交注册时不再要求图形验证码。
      </div>

      <el-button type="primary" class="auth-submit" :loading="loading" @click="submit">
        注 册
      </el-button>
    </el-form>

    <div class="auth-links">
      <span>已有账号？<RouterLink to="/login">返回登录</RouterLink></span>
      <RouterLink to="/forgot-password">忘记密码</RouterLink>
    </div>
  </AuthShell>
</template>

<style scoped>
.grid-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 18px;
}

:deep(.el-form-item__label) {
  padding-bottom: 4px;
  font-size: 13px;
  color: #5c6b7a;
}

:deep(.el-select) {
  width: 100%;
}

.register-tip {
  margin: -4px 0 14px;
  font-size: 12px;
  line-height: 1.7;
  color: #9aa7b4;
}

.captcha-confirm {
  padding: 12px 14px;
  margin: -4px 0 14px;
  background: #f7fbfd;
  border: 1px dashed #cfe0ec;
  border-radius: 10px;
}

.captcha-confirm-title {
  margin-bottom: 8px;
  font-size: 12px;
  color: #5c6b7a;
}

.captcha-confirm-actions {
  display: flex;
  gap: 8px;
  justify-content: flex-end;
  margin-top: 8px;
}

/* sm：注册表单两列改单列，避免输入框被压到 150px 以下 */
@media (max-width: 640px) {
  .grid-2 {
    grid-template-columns: 1fr;
    gap: 0;
  }

  .register-tip {
    margin: -4px 0 12px;
  }
}
</style>
