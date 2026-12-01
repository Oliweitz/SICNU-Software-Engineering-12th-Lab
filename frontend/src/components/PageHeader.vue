<script setup lang="ts">
/**
 * 统一页面头：eyebrow + 标题 + 说明 + 右侧操作区
 * 各业务页只传内容，不再各写一套页头样式。
 */
defineProps<{
  eyebrow: string
  title: string
  description?: string
}>()
</script>

<template>
  <section class="page-head">
    <div class="page-head-copy">
      <nav class="breadcrumb" aria-label="面包屑导航">
        <RouterLink to="/">工作台</RouterLink>
        <span class="breadcrumb-sep">/</span>
        <span class="breadcrumb-current" aria-current="page">{{ title }}</span>
      </nav>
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

.breadcrumb {
  display: flex;
  gap: 6px;
  align-items: center;
  margin-bottom: 6px;
  font-size: 12px;
  color: #8aa0b3;
}

.breadcrumb a {
  color: var(--brand-500);
}

.breadcrumb a:hover {
  color: var(--brand-400);
}

.breadcrumb-current {
  max-width: 560px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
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

@media (max-width: 720px) {
  .page-head {
    flex-direction: column;
  }

  .head-actions {
    width: 100%;
  }
}
</style>
