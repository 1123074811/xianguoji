import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { request } from '@/api/request'

const session = vi.hoisted(() => ({ token: '', userInfo: null, logout: vi.fn(), setToken: vi.fn() }))
vi.mock('@/stores/user', () => ({ useUserStore: () => session }))
vi.mock('@/config/env', () => ({ API_BASE_URL: '/api-test' }))

const requestMock = vi.fn()
const reLaunch = vi.fn()

describe('用户端实际请求登录失效处理', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    vi.clearAllMocks()
    vi.stubGlobal('uni', { request: requestMock, reLaunch, showToast: vi.fn() })
  })
  afterEach(() => {
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })

  it.each([[200, 4010], [200, 4011], [401, 4010]])('HTTP %i / 业务码 %i 清理登录态并跳转用户登录页', async (statusCode, code) => {
    requestMock.mockImplementation(({ success }) => success({ statusCode, header: {}, data: { code, msg: '登录已失效' } }))
    await expect(request({ url: '/profile' })).rejects.toMatchObject({ code })
    expect(session.logout).toHaveBeenCalledOnce()
    await vi.runAllTimersAsync()
    expect(reLaunch).toHaveBeenCalledWith({ url: '/pages/login/login' })
  })

  it('匿名请求失败不触发登录跳转', async () => {
    requestMock.mockImplementation(({ success }) => success({ statusCode: 200, header: {}, data: { code: 4010 } }))
    await expect(request({ url: '/public', anonymous: true })).rejects.toMatchObject({ code: 4010 })
    await vi.runAllTimersAsync()
    expect(session.logout).not.toHaveBeenCalled()
    expect(reLaunch).not.toHaveBeenCalled()
  })

  it('正常请求返回业务数据，不触发登录跳转', async () => {
    requestMock.mockImplementation(({ success }) => success({ statusCode: 200, header: {}, data: { code: 0, data: { count: 3 } } }))
    await expect(request({ url: '/cart' })).resolves.toEqual({ count: 3 })
    expect(session.logout).not.toHaveBeenCalled()
    expect(reLaunch).not.toHaveBeenCalled()
  })
})
