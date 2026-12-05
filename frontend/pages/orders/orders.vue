<template>
  <view class="orders-page">
    <view class="orders-shell">
      <view class="heading">
        <view>
          <text class="title">{{ admin ? '订单管理' : '我的订单' }}</text>
          <text class="note">{{ demo ? '当前浏览器中的模拟购票记录' : admin ? '管理员可查询全部订单' : '当前账号的购票记录' }}</text>
        </view>
        <view class="heading-actions">
          <button class="secondary refresh-orders" :disabled="loading" @click="refreshOrders">刷新</button>
          <button class="secondary" @click="goHome">返回首页</button>
        </view>
      </view>

      <view v-if="!demo" class="lookup-panel">
        <text class="lookup-title">按订单号查询</text>
        <text class="note">列表暂不可用时，也可以输入订单号查询详情。</text>
        <view class="lookup-form">
          <input v-model="orderNo" class="order-input" placeholder="输入订单号" maxlength="128" confirm-type="search" @confirm="openOrder(orderNo)" />
          <button class="secondary lookup-button" @click="openOrder(orderNo)">查询订单</button>
        </view>
      </view>
      <view v-if="loading && !orders.length" class="empty">正在加载订单…</view>
      <view v-else-if="error" class="error-panel">
        <text>{{ error }}</text>
        <button class="secondary retry-orders" :disabled="loading" @click="retry">重试</button>
      </view>
      <view v-else-if="!orders.length" class="empty">
        <text>还没有订单</text>
        <button class="secondary" @click="goHome">去选电影</button>
      </view>
      <view v-if="orders.length" class="orders">
        <view v-for="order in orders" :key="order.orderNo" class="order-card">
          <view class="order-main">
            <text class="movie">{{ order.showtime.movieTitle }}</text>
            <text v-if="order.showtime.date" class="meta">{{ order.showtime.date }} {{ order.showtime.startTime }} · {{ order.showtime.hall }}</text>
            <text class="meta">{{ order.seat.label || `${order.seat.row}排 ${order.seat.column}座` }} · ¥{{ order.amount.toFixed(2) }}</text>
            <text class="order-number">订单号 {{ order.orderNo }}</text>
          </view>
          <view class="actions">
            <text class="status" :class="order.status.toLowerCase()">{{ orderStatusLabel(order) }}</text>
            <button class="secondary detail-button" @click="openOrder(order.orderNo)">
              {{ order.status === 'PENDING' ? '继续支付' : order.status === 'PAID' ? '查看票券' : '查看详情' }}
            </button>
          </view>
        </view>
        <view class="pagination">
          <text class="note">已显示 {{ orders.length }} 笔订单</text>
          <button v-if="hasMore" class="secondary load-more" :loading="loading" :disabled="loading" @click="loadMore">加载更多</button>
          <text v-else class="note">已显示全部订单</text>
        </view>
      </view>
    </view>
  </view>
</template>

<script>
import { listOrders, orderStatusLabel } from '../../api/orders.js'
import { isDemo } from '../../config/backend.js'
import { currentUser } from '../../api/auth.js'

export default {
  data() {
    return { orders: [], error: '', loading: false, demo: isDemo(), orderNo: '', admin: false, offset: 0, pageSize: 20, hasMore: false, requestId: 0, retryAppend: false }
  },
  onShow() {
    this.demo = isDemo()
    this.refreshOrders()
  },
  onHide() {
    this.requestId++
    this.loading = false
  },
  methods: {
    orderStatusLabel,
    refreshOrders() {
      return this.loadPage(false)
    },
    loadMore() {
      if (this.loading || !this.hasMore) return
      return this.loadPage(true)
    },
    retry() {
      return this.loadPage(this.retryAppend)
    },
    async loadPage(append) {
      if (this.loading) return
      const requestId = ++this.requestId
      this.loading = true
      this.error = ''
      this.retryAppend = append
      if (!append) {
        this.orders = []
        this.offset = 0
        this.hasMore = false
        this.admin = false
      }
      try {
        if (!append && !this.demo) {
          const user = await currentUser()
          if (requestId !== this.requestId) return
          this.admin = user.roles?.includes('ADMIN') || false
        }
        const rows = await listOrders({ limit: this.pageSize, offset: append ? this.offset : 0 })
        if (requestId !== this.requestId) return
        const combined = append ? [...this.orders, ...rows] : rows
        this.orders = [...new Map(combined.map(order => [order.orderNo, order])).values()]
        this.offset = (append ? this.offset : 0) + rows.length
        this.hasMore = rows.length === this.pageSize
      } catch (error) {
        if (requestId !== this.requestId) return
        this.error = error.status === 403
          ? '暂时无法访问订单列表。你仍可按订单号查询；请联系管理员确认列表访问权限。'
          : error.message
      } finally {
        if (requestId === this.requestId) this.loading = false
      }
    },
    openOrder(orderNo) {
      if (!orderNo?.trim()) {
        uni.showToast({ title: '请先输入订单号', icon: 'none' })
        return
      }
      uni.navigateTo({ url: '/pages/order/order?orderNo=' + encodeURIComponent(orderNo.trim()) })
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
.heading { margin-bottom: 22px; flex-wrap: wrap; }
.heading-actions { display: flex; gap: 8px; }
.title, .note, .movie, .meta, .order-number, .lookup-title { display: block; }
.title { font-size: 27px; font-weight: 700; }
.note, .meta, .order-number { margin-top: 6px; color: #626d80; font-size: 13px; line-height: 1.6; }
.orders { display: grid; gap: 12px; }
.order-card, .empty, .lookup-panel, .error-panel { background: #fff; border: 1px solid #e2e6ed; border-radius: 14px; padding: 20px; }
.lookup-panel, .error-panel { margin-bottom: 16px; }
.lookup-title { font-size: 16px; font-weight: 600; }
.lookup-form { display: flex; gap: 10px; margin-top: 14px; }
.order-input { flex: 1; min-width: 0; height: 42px; border: 1px solid #bfc7d3; border-radius: 8px; padding: 0 10px; box-sizing: border-box; font-size: 14px; }
.error-panel { display: grid; justify-items: start; gap: 12px; color: #ac2237; font-size: 14px; line-height: 1.7; overflow-wrap: anywhere; }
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
.pagination { display: grid; justify-items: center; gap: 10px; padding: 12px 0 24px; }
@media (max-width: 550px) {
  .orders-page { padding: 22px 14px; }
  .order-card { padding: 14px; gap: 8px; }
  .secondary { padding: 0 9px; }
  .lookup-panel { padding: 16px; }
}
.status.refunded { color: #9a530a; }
</style>
