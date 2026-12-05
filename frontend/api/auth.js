import { request } from './request.js'
import { saveSession, getSession, openLogin } from './session.js'

export async function login(username, password) {
  const session = await request('/api/auth/login', {
    method: 'POST', data: { username, password }
  })
  if (!session.accessToken || !Array.isArray(session.user?.roles)) {
    throw new Error('登录响应缺少 accessToken 或 user.roles，请稍后重试或联系管理员')
  }
  saveSession(session)
  return session.user
}

export function register(username, password) {
  return request('/api/auth/register', { method: 'POST', data: { username, password } })
}

export async function currentUser() {
  const user = await request('/api/auth/me', { auth: true })
  const session = getSession()
  saveSession({ ...session, user })
  return user
}

export async function requireRole(role, next) {
  if (!getSession()?.accessToken) {
    openLogin(next)
    throw new Error('请先登录')
  }
  const user = await currentUser()
  if (!user.roles?.includes(role)) {
    throw new Error(role === 'ADMIN' ? '运营看板需要管理员账号' : '购票需要普通用户账号')
  }
  return user
}
