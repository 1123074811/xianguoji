import type { Router } from 'vue-router'
import { useAdminStore } from '@/stores/admin'

export function installAuthGuard(router: Router) {
  router.beforeEach((to) => {
    const adminStore = useAdminStore()
    const publicPages = ['/login', '/forgot-password']
    if (publicPages.includes(to.path)) {
      return adminStore.isLogin && to.path === '/login' ? '/dashboard' : true
    }
    if (to.path === '/finance' && adminStore.isLogin && !['owner','admin','finance'].includes(adminStore.staffRole)) return '/dashboard'
    if (to.path==='/chat' && adminStore.isLogin && !['owner','admin'].includes(adminStore.staffRole)) return '/dashboard'
    return adminStore.isLogin ? true : '/login'
  })
}
