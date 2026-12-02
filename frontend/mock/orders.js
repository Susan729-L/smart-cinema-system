import { createMockOrder } from './cinema.js'

const STORAGE_KEY = 'cinema.demo.orders.v1'

function readOrders() {
  const orders = uni.getStorageSync(STORAGE_KEY)
  return Array.isArray(orders) ? orders : []
}

function withCurrentStatus(order) {
  if (order.status === 'PENDING' && Date.now() >= Date.parse(order.expireAt)) {
    return { ...order, status: 'CANCELLED', expired: true }
  }
  return order
}

export function listOrders() {
  return readOrders().map(withCurrentStatus)
}

export function findOrder(orderNo) {
  return listOrders().find(order => order.orderNo === orderNo) || null
}

export function orderStatusLabel(order) {
  if (order.status === 'PAID') return '已支付'
  if (order.status === 'CANCELLED') return order.expired ? '已超时' : '已取消'
  return '待支付'
}

export function placeOrder(showtime, seat) {
  const order = createMockOrder({ showtimeId: showtime.id, seatId: seat.id })
  if (!order) return null

  const orders = readOrders()
  const base = order.orderNo
  let suffix = 1
  while (orders.some(item => item.orderNo === order.orderNo)) {
    order.orderNo = base + '-' + suffix++
  }
  const record = { ...order, showtime, seat }
  uni.setStorageSync(STORAGE_KEY, [record, ...orders])
  return record
}

export function updateOrderStatus(orderNo, status) {
  const orders = readOrders()
  const index = orders.findIndex(order => order.orderNo === orderNo)
  if (index < 0) return null
  const order = withCurrentStatus(orders[index])
  if (order.status !== 'PENDING') return order

  const updated = { ...order, status }
  if (status === 'PAID') updated.ticketCode = 'TKT-' + orderNo

  orders[index] = updated
  uni.setStorageSync(STORAGE_KEY, orders)
  return updated
}
