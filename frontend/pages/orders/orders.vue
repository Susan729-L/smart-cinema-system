<template>
  <view class="orders-page">
    <view class="orders-shell">
      <view class="heading">
        <view>
          <text class="title">我的订单</text>
        </view>
        <button class="secondary" @click="goHome">返回首页</button>
      </view>

      <view v-if="loading" class="empty" role="status">正在查询订单…</view>
      <view v-else-if="error" class="empty">
        <text>{{ error }}</text>
        <button class="secondary" @click="refreshOrders">重试</button>
      </view>
      <view v-else-if="!orders.length" class="empty">
        <text>还没有订单</text>
        <button class="secondary" @click="goHome">去选电影</button>
      </view>
      <view v-else class="orders">
        <view v-for="order in orders" :key="order.orderNo" class="order-card">
          <view class="order-main">
            <text class="movie">场次 #{{ order.showtimeId }}</text>
            <text class="meta">下单时间 {{ order.createdAt.replace('T', ' ').slice(0, 19) }}</text>
            <text class="meta">座位 {{ order.seatCode }} · ¥{{ Number(order.amount).toFixed(2) }}</text>
            <text class="order-number">订单号 {{ order.orderNo }}</text>
          </view>
          <view class="actions">
            <text class="status" :class="order.status.toLowerCase()">{{ orderStatusLabel(order) }}</text>
            <button class="secondary" @click="openOrder(order.orderNo)">
              {{ order.status === 'PENDING' ? '继续支付' : order.status === 'PAID' ? '查看票券' : '查看详情' }}
            </button>
          </view>
        </view>
      </view>
    </view>
  </view>
</template>

<script>
import { goToLogin, orderStatusLabel, requestOrder } from '../../api/cinema.js'

export default {
  data() {
    return { orders: [], loading: false, error: '' }
  },
  onShow() {
    this.refreshOrders()
  },
  methods: {
    orderStatusLabel,
    async refreshOrders() {
      this.loading = true
      this.error = ''
      try {
        this.orders = await requestOrder('/api/orders')
      } catch (error) {
        this.orders = []
        this.error = error.message
        if (error.status === 401) goToLogin('/pages/orders/orders')
      } finally {
        this.loading = false
      }
    },
    openOrder(orderNo) {
      uni.navigateTo({ url: '/pages/order/order?orderNo=' + encodeURIComponent(orderNo) })
    },
    goHome() {
      uni.reLaunch({ url: '/pages/index/index' })
    }
  }
}
</script>

<style scoped>
.orders-page { min-height: calc(100vh - 44px); box-sizing: border-box; padding: 36px 24px; background: #f5f6f8; color: #202432; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', 'Microsoft YaHei', sans-serif; }
.orders-shell { max-width: 760px; margin: auto; }
.heading, .order-card { display: flex; align-items: center; justify-content: space-between; gap: 14px; }
.heading { margin-bottom: 22px; }
.title, .note, .movie, .meta, .order-number { display: block; }
.title { font-size: 27px; font-weight: 700; }
.note, .meta, .order-number { margin-top: 6px; color: #626d80; font-size: 13px; }
.orders { display: grid; gap: 12px; }
.order-card, .empty { background: #fff; border: 1px solid #e2e6ed; border-radius: 14px; padding: 20px; }
.order-main { min-width: 0; }
.movie { font-size: 18px; font-weight: 700; }
.order-number { overflow-wrap: anywhere; }
.actions { flex-shrink: 0; display: grid; justify-items: end; gap: 10px; }
.status { font-size: 13px; font-weight: 700; color: #626d80; }
.status.pending { color: #9a530a; }
.status.paid { color: #16745a; }
.secondary { margin: 0; padding: 0 12px; background: #fce8ec; color: #ac2237; border-radius: 8px; font-size: 13px; line-height: 40px; white-space: nowrap; }
.secondary::after { border: 0; }
.empty { display: grid; justify-items: center; gap: 16px; padding: 48px 16px; }
@media (max-width: 550px) {
  .orders-page { padding: 22px 14px; }
  .order-card { padding: 14px; gap: 8px; }
  .secondary { padding: 0 9px; }
}
</style>
