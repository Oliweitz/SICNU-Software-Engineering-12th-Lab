<script setup lang="ts">
defineProps<{ modelValue: boolean }>()

const emit = defineEmits<{ 'update:modelValue': [value: boolean] }>()
</script>

<template>
  <el-drawer
    :model-value="modelValue"
    title="使用指南与术语"
    size="460px"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div class="guide">
      <section>
        <h3>一次完整的训练流程</h3>
        <ol>
          <li><strong>加入班级</strong>：教师建班并添加学生，班级课程决定任务可选的学科。</li>
          <li><strong>领取任务</strong>：教师按班级发布任务，设置学段、教材、训练模式与评分权重。</li>
          <li>
            <strong>提交试讲</strong>：用 [导入] [新授] [练习] [小结] [作业] 标记环节，用 [板书]
            标记板书内容。
          </li>
          <li>
            <strong>查看反馈</strong>：提交后生成维度报告与改进建议；教师批阅后补充评分和文字点评。
          </li>
          <li>
            <strong>获得证书</strong>：教学表达、课堂互动（含控场）、时间管理达到 85 分自动颁发证书。
          </li>
        </ol>
      </section>

      <section>
        <h3>常用术语</h3>
        <dl>
          <dt>五维评测</dt>
          <dd>
            教学内容、教学表达、课堂互动、板书呈现、时间管理；教姿教态将在接入音视频评测后纳入。
          </dd>
          <dt>评分权重</dt>
          <dd>各维度在总分中的相对重要性：维度分 × 权重后归一化，数值越大影响越大。</dd>
          <dt>课堂控场</dt>
          <dd>证书中的控场项按课堂互动维度的得分计算。</dd>
          <dt>RUBRIC</dt>
          <dd>评分细则模板：维度、权重与知识点清单，发布任务时可直接参考。</dd>
          <dt>GRANT / DENY</dt>
          <dd>管理员在角色权限之外，对单个用户额外授予或单独收回的权限。</dd>
        </dl>
      </section>

      <section>
        <h3>按身份上手</h3>
        <p><strong>师范生</strong>：任务列表 → 去试讲 → 查看报告 → 对照建议改进 → 达标后下载证书。</p>
        <p><strong>教师</strong>：建班 → 发布任务 → 批阅试讲 → 在统计页查看班级进展。</p>
        <p><strong>管理员</strong>：维护权限与字典，通过系统日志排查异常，关注登录失败与 ERROR 告警。</p>
      </section>
    </div>
  </el-drawer>
</template>

<style scoped>
.guide {
  display: flex;
  flex-direction: column;
  gap: 26px;
}

.guide section h3 {
  margin: 0 0 10px;
  font-size: 15px;
  color: #17324d;
}

.guide ol {
  padding-left: 20px;
  margin: 0;
}

.guide li {
  margin-bottom: 8px;
  font-size: 13px;
  line-height: 1.8;
  color: #4a647b;
}

.guide dl {
  margin: 0;
}

.guide dt {
  margin-top: 10px;
  font-size: 13px;
  font-weight: 600;
  color: #2f4f68;
}

.guide dd {
  margin: 4px 0 0;
  font-size: 12px;
  line-height: 1.7;
  color: #7d93a8;
}

.guide p {
  margin: 0 0 8px;
  font-size: 13px;
  line-height: 1.8;
  color: #4a647b;
}
</style>
