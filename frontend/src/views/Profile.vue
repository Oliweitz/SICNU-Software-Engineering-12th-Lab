<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import AppHeader from '../components/AppHeader.vue'
import { useAuthStore } from '../stores/auth'
import { listDictItems, toLabelMap, type DictItem } from '../api/dict'
import { getProfile, updateProfile, type UserProfile } from '../api/user'

const auth = useAuthStore()

const loading = ref(false)
const saving = ref(false)
const profile = ref<UserProfile | null>(null)
const majorDict = ref<DictItem[]>([])
const gradeDict = ref<DictItem[]>([])
const majorLabels = computed(() => toLabelMap(majorDict.value))
const gradeLabels = computed(() => toLabelMap(gradeDict.value))

const form = reactive({
  realName: '',
  major: '',
  grade: '',
})

async function loadDicts() {
  try {
    const [majors, grades] = await Promise.all([
      listDictItems('major'),
      listDictItems('grade'),
    ])
    majorDict.value = majors
    gradeDict.value = grades
  } catch {
    // 字典异常时仍可修改姓名
  }
}

async function loadProfile() {
  loading.value = true
  try {
    profile.value = await getProfile()
    form.realName = profile.value.realName
    form.major = profile.value.major ?? ''
    form.grade = profile.value.grade ?? ''
  } finally {
    loading.value = false
  }
}

async function save() {
  if (!form.realName.trim()) {
    ElMessage.warning('真实姓名不能为空')
    return
  }
  saving.value = true
  try {
    profile.value = await updateProfile({
      realName: form.realName.trim(),
      major: form.major || null,
      grade: form.grade || null,
    })
    await auth.refreshMe()
    ElMessage.success('个人资料已保存')
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  try {
    await auth.refreshMe()
  } catch {
    return
  }
  await Promise.all([loadDicts(), loadProfile()])
})
</script>

<template>
  <div class="page">
    <AppHeader subtitle="个人资料 · 专业与年级" />

    <main v-loading="loading" class="page-main">
      <section class="page-head">
        <div>
          <p class="eyebrow">UC-S01 · 绑定专业与年级</p>
          <h1>个人资料</h1>
          <p class="page-desc">
            专业与年级取自数据字典，将用于任务推荐、班级统计与达标证书。手机号与邮箱为敏感信息，
            此处只显示脱敏结果。
          </p>
        </div>
      </section>

      <div class="profile-grid">
        <section class="panel">
          <div class="panel-head"><h2>基本信息</h2></div>
          <el-form label-width="90px">
            <el-form-item label="登录名">
              <el-input :model-value="profile?.username" disabled />
            </el-form-item>
            <el-form-item label="真实姓名" required>
              <el-input v-model="form.realName" maxlength="50" />
            </el-form-item>
            <el-form-item label="专业">
              <el-select v-model="form.major" clearable placeholder="选择专业" class="full">
                <el-option
                  v-for="item in majorDict"
                  :key="item.value"
                  :label="item.label"
                  :value="item.value"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="年级">
              <el-select v-model="form.grade" clearable placeholder="选择入学年份" class="full">
                <el-option
                  v-for="item in gradeDict"
                  :key="item.value"
                  :label="item.label"
                  :value="item.value"
                />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="saving" @click="save">保存资料</el-button>
            </el-form-item>
          </el-form>
        </section>

        <section class="panel">
          <div class="panel-head"><h2>账号信息</h2></div>
          <dl class="info-list">
            <div><dt>用户 ID</dt><dd>#{{ profile?.id }}</dd></div>
            <div><dt>手机号</dt><dd>{{ profile?.phoneMasked || '未绑定' }}</dd></div>
            <div><dt>邮箱</dt><dd>{{ profile?.emailMasked || '未绑定' }}</dd></div>
            <div><dt>专业</dt><dd>{{ majorLabels[profile?.major ?? ''] ?? profile?.major ?? '未绑定' }}</dd></div>
            <div><dt>年级</dt><dd>{{ gradeLabels[profile?.grade ?? ''] ?? profile?.grade ?? '未绑定' }}</dd></div>
            <div><dt>注册时间</dt><dd>{{ profile?.createdAt }}</dd></div>
          </dl>
          <el-alert
            class="tip"
            type="info"
            :closable="false"
            title="联系方式变更"
            description="手机号/邮箱涉及验证码归属校验，暂不在本页直接修改；如需更换请联系管理员。"
          />
        </section>
      </div>
    </main>
  </div>
</template>

<style scoped>
.page {
  min-height: 100vh;
  background: #f4f7fa;
}

.page-main {
  width: min(1000px, calc(100% - 64px));
  padding: 30px 0 56px;
  margin: 0 auto;
}

.page-head {
  margin-bottom: 20px;
}

.eyebrow {
  margin: 0 0 6px;
  font-size: 12px;
  font-weight: 600;
  color: #2fa5a5;
  letter-spacing: 0.16em;
  text-transform: uppercase;
}

.page-head h1 {
  margin: 0 0 8px;
  font-size: 28px;
  color: #142d43;
}

.page-desc {
  max-width: 820px;
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: #6a8095;
}

.profile-grid {
  display: grid;
  grid-template-columns: 1.1fr 0.9fr;
  gap: 16px;
  align-items: start;
}

.panel {
  padding: 18px 22px;
  background: #fff;
  border: 1px solid #e6eef5;
  border-radius: 14px;
}

.panel-head {
  margin-bottom: 14px;
}

.panel-head h2 {
  margin: 0;
  font-size: 16px;
  color: #1f3a52;
}

.full {
  width: 100%;
}

.info-list {
  display: grid;
  gap: 10px;
  margin: 0;
}

.info-list div {
  display: flex;
  justify-content: space-between;
  font-size: 13px;
}

.info-list dt {
  color: #7d93a8;
}

.info-list dd {
  margin: 0;
  color: #35516b;
}

.tip {
  margin-top: 18px;
}

@media (max-width: 900px) {
  .profile-grid {
    grid-template-columns: 1fr;
  }
}
</style>
