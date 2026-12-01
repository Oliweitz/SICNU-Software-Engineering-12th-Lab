<script setup lang="ts">
/**
 * 统一空状态：说明“为什么空 + 下一步做什么”
 * 有 actionLabel 时显示一个可直接执行的按钮，避免用户停在没有出路的空页面。
 */
defineProps<{
  description: string
  hint?: string
  actionLabel?: string
}>()

const emit = defineEmits<{ action: [] }>()
</script>

<template>
  <el-empty :description="description" :image-size="70">
    <p v-if="hint" class="empty-hint">{{ hint }}</p>
    <el-button v-if="actionLabel" type="primary" plain @click="emit('action')">
      {{ actionLabel }}
    </el-button>
  </el-empty>
</template>

<style scoped>
.empty-hint {
  max-width: 380px;
  margin: 0 auto 12px;
  font-size: 12px;
  line-height: 1.7;
  color: #8a99a8;
}
</style>
