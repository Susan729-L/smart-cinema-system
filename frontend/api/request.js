import { getSession, clearSession, openLogin } from './session.js'

export function request(path, { method = 'GET', data, auth = false, form = false, shiro = false, headers = {} } = {}) {
  const token = auth ? getSession()?.accessToken : null
  if (auth && !token) {
    openLogin()
    return Promise.reject(new Error('请先登录'))
  }
  const header = {
    'Content-Type': form ? 'application/x-www-form-urlencoded' : 'application/json',
    'X-Trace-Id': 'web-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2),
    ...headers
  }
  if (token) header.Authorization = 'Bearer ' + token
  return new Promise((resolve, reject) => {
    uni.request({
      url: path,
      method,
      data,
      header,
      withCredentials: shiro,
      timeout: 12000,
      success(response) {
        const status = response.statusCode
        if (status >= 200 && status < 300) {
          resolve(response.data)
          return
        }
        const body = response.data || {}
        const fallback = {
          401: '登录信息无效，请重新登录',
          403: '当前账号没有操作权限',
          404: '该资源不存在或当前不可售',
          409: '状态冲突，请刷新后重试',
          429: '请求较多，请稍后重试',
          501: '真实座位占用服务尚未接入',
          502: '后端服务暂未启动或地址尚未配置',
          503: '服务暂不可用，请联系对应模块负责人'
        }
        const message = body.message || fallback[status] || '请求失败（HTTP ' + status + '）'
        const trace = body.traceId || response.header?.['X-Trace-Id'] || response.header?.['x-trace-id']
        const error = new Error(message + (trace ? '（排查编号 ' + trace + '）' : ''))
        error.status = status
        if (status === 401 && auth) {
          clearSession()
          openLogin()
        }
        reject(error)
      },
      fail() {
        reject(new Error('无法连接后端，请检查服务是否启动及 Nginx 转发配置'))
      }
    })
  })
}
