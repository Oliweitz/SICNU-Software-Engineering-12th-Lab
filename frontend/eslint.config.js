import js from '@eslint/js'
import pluginVue from 'eslint-plugin-vue'
import globals from 'globals'
import tseslint from 'typescript-eslint'

/**
 * 前端静态扫描配置（见 docs/功能测试报告.md 第七章）
 *
 * 口径：只启用「能发现缺陷」的规则集（js recommended + ts recommended + vue essential），
 * 关闭纯风格类规则，避免与 tsc / prettier 的口径重复，保证告警数可解释。
 */
const tsFiles = ['**/*.ts']

export default [
  {
    ignores: [
      'dist/**',
      'node_modules/**',
      'playwright-report/**',
      'test-results/**',
      '*.config.ts',
    ],
  },
  js.configs.recommended,
  ...tseslint.configs.recommended.map((config) => ({ ...config, files: tsFiles })),
  ...pluginVue.configs['flat/essential'],
  {
    languageOptions: {
      globals: { ...globals.browser },
    },
  },
  {
    files: ['**/*.vue'],
    plugins: {
      '@typescript-eslint': tseslint.plugin,
    },
    languageOptions: {
      parserOptions: {
        parser: tseslint.parser,
      },
    },
    rules: {
      // 核心规则无法识别 TS 语法（如回调类型里的形参名），交给 TS 规则接管
      'no-unused-vars': 'off',
      'no-undef': 'off',
      '@typescript-eslint/no-unused-vars': 'error',
    },
  },
  {
    rules: {
      // 页面组件按业务命名（Home / Login / Tasks ...），单文件名是刻意约定
      'vue/multi-word-component-names': 'off',
    },
  },
]
