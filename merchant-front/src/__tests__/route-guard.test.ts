import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { installAuthGuard } from '@/router/guard'

const session = vi.hoisted(() => ({ isLogin: false }))
vi.mock('@/stores/admin', () => ({ useAdminStore: () => session }))

function createTestRouter() {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: ['/login', '/forgot-password', '/dashboard', '/orders'].map(path => ({
      path, component: { render: () => null },
    })),
  })
  installAuthGuard(router)
  return router
}

describe('商家端实际路由守卫', () => {
  beforeEach(() => { session.isLogin = false })

  it.each(['/dashboard', '/orders'])('未登录导航到 %s 时跳转登录页', async path => {
    const router = createTestRouter()
    await router.push(path)
    expect(router.currentRoute.value.path).toBe('/login')
  })

  it.each(['/login', '/forgot-password'])('允许访问公共页面 %s', async path => {
    const router = createTestRouter()
    await router.push(path)
    expect(router.currentRoute.value.path).toBe(path)
  })

  it('已登录访问登录页跳转工作台', async () => {
    session.isLogin = true
    const router = createTestRouter()
    await router.push('/login')
    expect(router.currentRoute.value.path).toBe('/dashboard')
  })

  it('登录态失效后的下一次导航跳转登录页', async () => {
    session.isLogin = true
    const router = createTestRouter()
    await router.push('/dashboard')
    session.isLogin = false
    await router.push('/orders')
    expect(router.currentRoute.value.path).toBe('/login')
  })
})
