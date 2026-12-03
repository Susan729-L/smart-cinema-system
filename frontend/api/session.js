const KEY = 'cinema.auth.session'

export function getSession() {
  return uni.getStorageSync(KEY) || null
}

export function saveSession(session) {
  uni.setStorageSync(KEY, session)
}

export function clearSession() {
  uni.removeStorageSync(KEY)
}

export function openLogin(next = '/pages/index/index') {
  uni.navigateTo({ url: '/pages/login/login?next=' + encodeURIComponent(next) })
}
