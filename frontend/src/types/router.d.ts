import 'vue-router'

declare module 'vue-router' {
  interface RouteMeta {
    /** 是否需要登录 */
    requiresAuth?: boolean
    /** 进入该路由所需的权限码（仅做前端引导，后端 @PreAuthorize 才是权威判据） */
    permission?: string
    /** 浏览器标题 */
    title?: string
  }
}
