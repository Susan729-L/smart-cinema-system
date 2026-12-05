import * as demoOrders from '../mock/orders.js'
import { isDemo } from '../config/backend.js'
import { request } from './request.js'
import { getShowtime, getSeatLayout } from './cinema.js'
import { getSession } from './session.js'

export function orderStatusLabel(order) { return {PENDING:'待支付',PAID:'已支付',CANCELLED:order.expired?'已超时':'已取消',REFUNDED:'已模拟退款'}[order.status] || order.status }

export function expiryTime(value) {
  if (typeof value === 'number') return value
  if (typeof value !== 'string') return NaN
  const iso = value.replace(' ', 'T')
  return Date.parse(/(Z|[+-]\d{2}:?\d{2})$/.test(iso) ? iso : iso + '+08:00')
}

async function normalizeOrder(raw, contexts = new Map()) {
  const required = ['orderNo', 'status', 'showtimeId', 'seatId', 'amount']
  if (required.some(key => raw?.[key] == null)) {
    throw new Error('订单详情字段尚未齐全，请稍后重试或联系管理员')
  }
  if (!['PENDING', 'PAID', 'CANCELLED', 'REFUNDED'].includes(raw.status)) {
    throw new Error('订单状态暂不支持，请稍后重试或联系管理员')
  }
  if (raw.status === 'PENDING' && !Number.isFinite(expiryTime(raw.expireAt))) {
    throw new Error('待支付订单缺少有效的 expireAt，请稍后重试或联系管理员')
  }
  const contextKey = String(raw.showtimeId)
  if (!contexts.has(contextKey)) {
    // Public showtime data can disappear after sales close; the order remains readable.
    contexts.set(contextKey, Promise.all([
      getShowtime(raw.showtimeId).catch(() => ({ id: contextKey, movieTitle: '场次 #' + contextKey })),
      getSeatLayout(raw.showtimeId).catch(() => [])
    ]))
  }
  const [showtime, seats] = await contexts.get(contextKey)
  const seat = seats.find(seat => String(seat.id) === String(raw.seatId)) || {
    id: String(raw.seatId), label: raw.seatCode || '座位 #' + raw.seatId
  }
  const amount = Number(raw.amount)
  if (!Number.isFinite(amount) || amount < 0) throw new Error('订单金额格式不匹配，请稍后重试或联系管理员')
  return { ...raw, amount, showtime, seat }
}

export async function findOrder(orderNo) {
  if (isDemo()) return demoOrders.findOrder(orderNo)
  const raw = await request('/api/orders/' + encodeURIComponent(orderNo), { auth: true })
  return normalizeOrder(raw)
}

export async function listOrders({ limit = 20, offset = 0 } = {}) {
  const pageSize = Math.min(200, Math.max(1, Math.trunc(Number(limit)) || 20))
  const pageOffset = Math.max(0, Math.trunc(Number(offset)) || 0)
  if (isDemo()) return demoOrders.listOrders().slice(pageOffset, pageOffset + pageSize)
  const rows = await request('/api/orders?limit=' + pageSize + '&offset=' + pageOffset, { auth: true })
  if (!Array.isArray(rows)) throw new Error('订单列表返回格式不匹配，请稍后重试')
  const contexts = new Map()
  return Promise.all(rows.map(row => normalizeOrder(row, contexts)))
}

export async function placeOrder(showtime, seat) {
  if (isDemo()) return demoOrders.placeOrder(showtime, seat)
  const draftKey = 'cinema.live.draft.' + getSession()?.user?.id + '.' + showtime.id + '.' + seat.id
  let key = uni.getStorageSync(draftKey)
  if (!key) {
    key = 'web-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2)
    uni.setStorageSync(draftKey, key)
  }
  const result = await request('/api/orders', {
    method: 'POST',
    auth: true,
    headers: { 'Idempotency-Key': key },
    data: { showtimeId: showtime.id, seatId: seat.id }
  })
  if (!result?.orderNo) throw new Error('创建订单响应缺少 orderNo，请稍后重试或联系管理员')
  const order = await normalizeOrder(result)
  uni.removeStorageSync(draftKey)
  return order
}

export async function updateOrderStatus(orderNo, status) {
  if (isDemo()) return demoOrders.updateOrderStatus(orderNo, status)
  if (!['PAID', 'CANCELLED'].includes(status)) throw new Error('不支持的订单操作')
  const action = status === 'PAID' ? 'simulate-payment' : 'cancel'
  let result
  try {
    result = await request('/api/orders/' + encodeURIComponent(orderNo) + '/' + action, { method: 'POST', auth: true })
  } catch (error) {
    if (error.status !== 409) throw error
    uni.showToast({ title: '订单状态已变化，已重新查询', icon: 'none' })
    return findOrder(orderNo)
  }
  return normalizeOrder(result)
}
