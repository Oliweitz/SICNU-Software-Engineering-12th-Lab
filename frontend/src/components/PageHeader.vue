<script setup lang="ts">
import { useRouter } from 'vue-router'

/**
 * 统一页面头：返回按钮 + eyebrow + 标题 + 说明 + 右侧操作区
 * 返回优先使用浏览器历史（回到来源页），无历史时回到工作台。
 */
defineProps<{
  eyebrow: string
  title: string
  description?: string
}>()

const router = useRouter()

function goBack() {
  if (window.history.state?.back) {
    router.back()
  } else {
    router.push('/')
  }
}
</script>

<template>
  <section class="page-head">
    <div class="page-head-copy">
      <button
        type="button"
        class="back-button"
        title="返回上一页"
        aria-label="返回上一页"
        @click="goBack"
      >
        <svg viewBox="0 0 24 24" width="16" height="16" aria-hidden="true">
          <path
            d="M15 18l-6-6 6-6"
            fill="none"
            stroke="currentColor"
            stroke-width="2"
            stroke-linecap="round"
            stroke-linejoin="round"
          />
        </svg>
        <span>返回</span>
      </button>
      <p class="eyebrow">{{ eyebrow }}</p>
      <h1>{{ title }}</h1>
      <p v-if="description" class="page-desc">{{ description }}</p>
    </div>
    <div v-if="$slots.actions" class="head-actions">
      <slot name="actions" />
    </div>
  </section>
</template>

<style scoped>
.page-head {
  display: flex;
  gap: 24px;
  align-items: flex-start;
  justify-content: space-between;
  margin-bottom: 20px;
}

.page-head-copy {
  min-width: 0;
}

.back-button {
  display: inline-flex;
  gap: 4px;
  align-items: center;
  padding: 0;
  margin: 0 0 10px;
  font-family: inherit;
  font-size: 13px;
  color: #7d93a8;
  cursor: pointer;
  background: none;
  border: 0;
  transition: color 0.18s ease;
}

.back-button:hover,
.back-button:focus-visible {
  color: var(--brand-500);
  outline: none;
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
  max-width: 860px;
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: #6a8095;
}

.head-actions {
  display: flex;
  flex: none;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

/* md：标题与操作区改为上下排，操作按钮整行换行 */
@media (max-width: 900px) {
  .page-head {
    flex-direction: column;
    gap: 14px;
  }

  .head-actions {
    width: 100%;
  }
}

/* sm：压缩标题字号，避免长标题在 320px 下撑破 */
@media (max-width: 640px) {
  .page-head h1 {
    font-size: 24px;
    line-height: 1.35;
  }

  .page-desc {
    font-size: 12px;
  }

  .head-actions {
    gap: 8px;
  }
}
</style>
