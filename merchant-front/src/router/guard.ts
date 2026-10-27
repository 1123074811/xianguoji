import type { Router } from 'vue-router'
import { useAdminStore } from '@/stores/admin'

export function installAuthGuard(router: Router) {
  router.beforeEach((to) => {
    const adminStore = useAdminStore()
    const publicPages = ['/login', '/forgot-password']
    if (publicPages.includes(to.path)) {
      return adminStore.isLogin && to.path === '/login' ? '/dashboard' : true
    }
    return adminStore.isLogin ? true : '/login'
  })
}
