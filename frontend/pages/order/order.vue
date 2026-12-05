<template>
  <view class="order-page">
    <view v-if="seat" class="order-shell">
      <view class="order-header">
        <text class="cinema-name">{{ showtime.cinema }}</text>
        <text class="title">{{ order ? '订单详情' : '核对购票信息' }}</text>
        <text class="demo-note">{{ demo ? '模拟购票' : '在线购票' }}</text>
      </view>

      <view class="order-layout">
        <view class="ticket">
          <view class="movie">
            <image v-if="movie" class="poster" :src="movie.poster" mode="aspectFill" />
            <view class="movie-info">
              <text class="movie-title">{{ showtime.movieTitle }}</text>
              <text class="muted">{{ showtime.language }}</text>
              <text v-if="showtime.date" class="movie-time">{{ showtime.date }} {{ showtime.startTime }}</text>
            </view>
          </view>
          <view class="details">
            <view v-if="showtime.hall" class="detail-row"><text>影院及影厅</text><text>{{ showtime.cinema }} · {{ showtime.hall }}</text></view>
            <view class="detail-row"><text>座位</text><text class="seat-label">{{ seat.label || `${seat.row}排 ${seat.column}座` }}</text></view>
            <view class="detail-row"><text>票数</text><text>1 张</text></view>
          </view>
        </view>

        <view class="summary">
          <view v-if="order" class="order-details">
            <text class="status" :class="statusClass">{{ statusLabel }}</text>
            <text class="muted">订单号</text>
            <text class="order-number">{{ order.orderNo }}</text>
            <view v-if="order.status === 'PENDING'" class="payment-window">
              <view>
                <text class="muted">支付截止时间</text>
                <text class="deadline">{{ deadline }}</text>
              </view>
              <text class="countdown">{{ countdown }}</text>
            </view>
          </view>
          <view v-if="order?.status !== 'CANCELLED'" class="total">
            <text>{{ order?.status === 'REFUNDED' ? '已模拟退款金额' : order?.status === 'PAID' ? '已付金额（模拟）' : '应付金额' }}</text>
            <text class="price">¥{{ amount }}</text>
          </view>
          <text v-if="error" class="message error">{{ error }}</text>
          <template v-if="order?.status === 'PENDING'">
            <text class="message">模拟支付无需付款。</text>
            <button class="primary-button" :loading="busy" :disabled="busy" @click="payOrder">模拟支付</button>
            <button class="back-button" :disabled="busy" @click="cancelOrder">取消订单</button>
            <button class="back-button" @click="goHome">返回首页</button>
          </template>
          <template v-else-if="order?.status === 'PAID'">
            <view class="demo-pass">
              <text>{{ demo ? '电子票 · 演示' : order.ticketCode ? '电子票' : '支付成功' }}</text>
              <text v-if="order.ticketCode" class="ticket-code">{{ order.ticketCode }}</text>
              <button v-if="order.ticketCode" class="back-button copy-ticket" @click="copyTicketCode">复制票码</button>
              <text v-else>票券码待同步，请保留订单号，稍后查询。</text>
              <text v-if="!demo && !order.ticketCode">当前订单信息可供查询，入场需出示有效票券。</text>
              <button v-if="!demo && !order.ticketCode" class="back-button" :disabled="loading" @click="loadOrder">刷新订单</button>
            </view>
            <button class="primary-button" @click="openOrders">查看订单列表</button>
            <button class="back-button" @click="goHome">返回首页</button>
          </template>
          <template v-else-if="order?.status === 'REFUNDED'">
            <view class="demo-pass"><text>已全额模拟退款</text><text class="message">原电子票已作废，不能继续用于入场。订单与退款记录已保留。</text></view>
            <button class="primary-button" @click="openOrders">查看订单列表</button><button class="back-button" @click="goHome">重新选电影</button>
          </template>
          <template v-else-if="order">
            <text class="message">{{ order.expired ? '支付超时，订单已自动取消。' : '订单已取消。' }}</text>
            <button class="primary-button" @click="returnToSeats">重新选座</button>
          </template>
          <template v-else>
            <button class="primary-button" :loading="busy" :disabled="busy" @click="submitOrder">{{ demo ? '提交模拟订单' : '提交订单' }}</button>
            <button class="back-button" @click="returnToSeats">返回选座</button>
          </template>
        </view>
      </view>
    </view>
    <view v-else class="empty">
      <text class="title">{{ loading ? '正在加载订单…' : error || (orderNo ? '找不到这笔订单' : '座位信息无效或不可用') }}</text>
      <button v-if="orderNo" class="primary-button" @click="goHome">返回首页</button>
      <button v-else class="primary-button" @click="returnToSeats">返回选座</button>
    </view>
  </view>
</template>

<script>
import { getMovie, getShowtime, getSeats } from '../../api/cinema.js'
import { findOrder, orderStatusLabel, placeOrder, updateOrderStatus, expiryTime } from '../../api/orders.js'
import { isDemo } from '../../config/backend.js'
import { requireRole } from '../../api/auth.js'

export default {
  data() {
    return { showtime: null, seat: null, movie: null, order: null, now: Date.now(), timer: null, orderNo: '', error: '', loading: false, busy: false, demo: isDemo(), refreshing: false, lastCheck: 0, showtimeId: '', seatId: '' }
  },
  computed: {
    amount() {
      return (this.order?.amount ?? this.showtime?.price ?? 0).toFixed(2)
    },
    statusLabel() {
      return this.order ? orderStatusLabel(this.order) : ''
    },
    statusClass() {
      return this.order?.status.toLowerCase()
    },
    countdown() {
      if (!this.order) return ''
      const seconds = Math.max(0, Math.ceil((expiryTime(this.order.expireAt) - this.now) / 1000))
      return String(Math.floor(seconds / 60)).padStart(2, '0') + ':' + String(seconds % 60).padStart(2, '0')
    },
    deadline() {
      return this.order ? new Date(expiryTime(this.order.expireAt)).toLocaleString('zh-CN', {
        timeZone: 'Asia/Shanghai', hour12: false
      }) : ''
    }
  },
  onLoad(options = {}) {
    this.orderNo = options.orderNo || ''
    this.showtimeId = options.showtimeId || ''
    this.seatId = options.seatId || ''
  },
  async onShow() {
    if (this.orderNo) {
      await this.loadOrder()
    } else {
      this.loading = true
      try {
        const [showtime, seats] = await Promise.all([getShowtime(this.showtimeId), getSeats(this.showtimeId)])
        this.showtime = showtime
        this.seat = seats.find(seat => String(seat.id) === this.seatId && seat.status === 'AVAILABLE') || null
        this.movie = await getMovie(showtime.movieId)
      } catch (error) {
        this.error = error.message
      } finally {
        this.loading = false
      }
    }
  },
  onHide() {
    this.stopTimer()
  },
  onUnload() {
    this.stopTimer()
  },
  methods: {
    copyTicketCode() {
      if (!this.order?.ticketCode || this.order.status !== 'PAID') return
      uni.setClipboardData({
        data: this.order.ticketCode,
        showToast: false,
        success: () => uni.showToast({ title: '票码已复制', icon: 'success' }),
        fail: () => uni.showToast({ title: '复制失败，请长按选择票码复制', icon: 'none' })
      })
    },
    openOrders() {
      uni.navigateTo({ url: '/pages/orders/orders' })
    },
    async submitOrder() {
      if (!this.seat || this.order || this.busy) return
      this.busy = true
      this.error = ''
      try {
        if (!this.demo) await requireRole('USER', '/pages/order/order?showtimeId=' + encodeURIComponent(this.showtime.id) + '&seatId=' + encodeURIComponent(this.seat.id))
        const order = await placeOrder(this.showtime, this.seat)
        if (!order) {
          this.seat = null
          return
        }
        this.orderNo = order.orderNo
        this.order = order
        uni.redirectTo({
          url: '/pages/order/order?orderNo=' + encodeURIComponent(order.orderNo),
          fail: () => this.startTimer()
        })
      } catch (error) {
        this.error = error.message
      } finally {
        this.busy = false
      }
    },
    async loadOrder() {
      this.error = ''
      this.loading = true
      try {
        this.order = await findOrder(this.orderNo)
        this.showtime = this.order?.showtime ?? null
        this.seat = this.order?.seat ?? null
        this.movie = this.showtime?.movieId ? await getMovie(this.showtime.movieId).catch(() => null) : null
        this.startTimer()
      } catch (error) {
        this.error = error.message
      } finally {
        this.loading = false
      }
    },
    startTimer() {
      this.stopTimer()
      this.checkExpiry()
      if (this.order?.status === 'PENDING') this.timer = setInterval(() => this.checkExpiry(), 1000)
    },
    stopTimer() {
      if (this.timer === null) return
      clearInterval(this.timer)
      this.timer = null
    },
    async checkExpiry() {
      if (this.order?.status !== 'PENDING') return
      this.now = Date.now()
      if (this.now < expiryTime(this.order.expireAt)) return
      if (this.demo) {
        this.order = { ...this.order, status: 'CANCELLED', expired: true }
        this.stopTimer()
        return
      }
      if (this.refreshing || this.now - this.lastCheck < 5000) return
      this.refreshing = true
      this.lastCheck = this.now
      try {
        this.order = await findOrder(this.orderNo)
        if (this.order?.status !== 'PENDING') this.stopTimer()
      } catch (error) {
        this.error = error.message
      } finally {
        this.refreshing = false
      }
    },
    async payOrder() {
      await this.checkExpiry()
      if (this.order?.status === 'PENDING') await this.saveStatus('PAID')
    },
    async saveStatus(status) {
      if (this.busy) return
      this.busy = true
      this.error = ''
      try {
        this.order = await updateOrderStatus(this.orderNo, status)
        if (!this.order) this.seat = null
        this.startTimer()
      } catch (error) {
        this.error = error.message
      } finally {
        this.busy = false
      }
    },
    async cancelOrder() {
      await this.checkExpiry()
      if (this.order?.status !== 'PENDING') return
      uni.showModal({
        title: '取消订单', content: '确定取消这笔订单吗？',
        success: async ({ confirm }) => {
          if (!confirm) return
          await this.checkExpiry()
          if (this.order?.status === 'PENDING') await this.saveStatus('CANCELLED')
        }
      })
    },
    returnToSeats() {
      if (!this.showtime?.movieId) return this.goHome()
      uni.redirectTo({ url: '/pages/seats/seats?showtimeId=' + encodeURIComponent(this.showtime.id) })
    },
    goHome() {
      uni.reLaunch({ url: '/pages/index/index' })
    }
  }
}
</script>

<style scoped>
.order-page {
  min-height: calc(100vh - 44px);
  box-sizing: border-box;
  padding: 42px 24px;
  background: #f5f6f8;
  color: #202432;
  font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', 'Microsoft YaHei', sans-serif;
}
.order-shell { max-width: 960px; margin: 0 auto; }
.order-header { margin-bottom: 26px; }
.cinema-name, .title, .demo-note, .movie-title, .movie-time { display: block; }
.cinema-name, .muted, .message { color: #626d80; font-size: 14px; }
.title { margin: 8px 0 12px; font-size: 28px; font-weight: 700; }
.demo-note { color: #626d80; font-size: 13px; }
.order-layout { display: grid; grid-template-columns: minmax(0, 1fr) 320px; gap: 20px; align-items: start; }
.ticket, .summary { padding: 24px; background: #fff; border: 1px solid #e2e6ed; border-radius: 16px; }
.movie { display: flex; align-items: center; gap: 18px; }
.poster { width: 84px; height: 118px; flex-shrink: 0; border-radius: 8px; }
.movie-info { min-width: 0; }
.movie-title { margin-bottom: 8px; font-size: 23px; font-weight: 700; }
.movie-time { margin-top: 12px; font-size: 14px; }
.details { margin-top: 20px; border-top: 1px dashed #d9dfe8; }
.detail-row, .total { display: flex; justify-content: space-between; align-items: center; gap: 12px; }
.detail-row { padding-top: 15px; font-size: 14px; }
.detail-row > text:first-child { color: #626d80; flex-shrink: 0; }
.detail-row > text:last-child { text-align: right; }
.seat-label { color: #16745a; font-weight: 700; }
.order-details { display: grid; gap: 8px; padding-bottom: 18px; margin-bottom: 18px; border-bottom: 1px dashed #d9dfe8; font-size: 14px; }
.status { color: #9a530a; font-weight: 700; margin-bottom: 4px; }
.status.paid { color: #16745a; }
.status.cancelled { color: #626d80; }
.order-number, .ticket-code { overflow-wrap: anywhere; }
.payment-window { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-top: 8px; padding: 12px; border-radius: 8px; background: #fff6e8; }
.deadline { display: block; margin-top: 4px; font-size: 13px; }
.countdown { color: #9a530a; font-weight: 700; font-variant-numeric: tabular-nums; white-space: nowrap; }
.demo-pass { display: grid; gap: 8px; margin-top: 16px; padding: 14px; border: 1px dashed #82c1ae; border-radius: 8px; background: #eef9f5; color: #16745a; font-size: 14px; }
.ticket-code { font-family: monospace; font-weight: 700; user-select: text; }
.total { font-size: 15px; font-weight: 600; }
.price { color: #ce2941; font-size: 28px; font-weight: 750; }
.message { display: block; margin-top: 12px; line-height: 1.5; }
.error { color: #ac2237; }
.primary-button, .back-button { width: 100%; margin: 16px 0 0; border-radius: 9px; font-size: 15px; line-height: 44px; }
.primary-button { background: #ce2941; color: #fff; font-weight: 600; }
.back-button { margin-top: 8px; background: #f5f6f8; color: #3b4759; }
.primary-button::after, .back-button::after { border: 0; }
.empty { max-width: 360px; margin: 36px auto; text-align: center; }
@media (max-width: 700px) {
  .order-page { padding: 26px 16px; }
  .title { font-size: 24px; }
  .order-layout { grid-template-columns: minmax(0, 1fr); gap: 14px; }
  .ticket, .summary { padding: 18px; }
}
.status.refunded { color: #9a530a; }
</style>
