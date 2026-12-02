<template>
  <view class="order-page">
    <view v-if="loading" class="empty" role="status">正在查询购票信息…</view>
    <view v-else-if="seat" class="order-shell">
      <view class="order-header">
        <text class="cinema-name">{{ showtime.cinema }}</text>
        <text class="title">{{ order ? '订单详情' : '核对购票信息' }}</text>
      </view>

      <view class="order-layout">
        <view class="ticket">
          <view class="movie">
            <image v-if="showtime.poster" class="poster" :src="showtime.poster" mode="aspectFill" />
            <view class="movie-info">
              <text class="movie-title">{{ showtime.movieTitle }}</text>
              <text class="movie-time">{{ showtime.date }} {{ showtime.startTime }}</text>
            </view>
          </view>
          <view class="details">
            <view class="detail-row"><text>影院及影厅</text><text>{{ showtime.cinema }} · {{ showtime.hall }}</text></view>
            <view class="detail-row"><text>座位</text><text class="seat-label">{{ seat.row ? `${seat.row} 排 ${seat.column} 座` : seat.seatCode }}</text></view>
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
            <text>{{ order?.status === 'PAID' ? '已付金额（模拟）' : '应付金额' }}</text>
            <text class="price">¥{{ amount }}</text>
          </view>
          <text v-if="error" class="message error">{{ error }}</text>
          <template v-if="order?.status === 'PENDING'">
            <text class="message">{{ expired ? '已到支付截止时间，正在查询订单状态。' : '模拟支付无需付款。' }}</text>
            <button class="primary-button" :disabled="busy || expired" @click="payOrder">模拟支付</button>
            <button class="back-button" :disabled="busy" @click="cancelOrder">取消订单</button>
            <button class="back-button" @click="goHome">返回首页</button>
          </template>
          <template v-else-if="order?.status === 'PAID'">
            <view class="demo-pass">
              <text>电子票</text>
              <text class="ticket-code">{{ order.ticketCode }}</text>
            </view>
            <button class="primary-button" @click="goHome">返回首页</button>
          </template>
          <template v-else-if="order">
            <text class="message">订单已取消。</text>
            <button class="primary-button" @click="returnToSeats">重新选座</button>
          </template>
          <template v-else>
            <button class="primary-button" :disabled="busy" @click="submitOrder">提交订单</button>
            <button class="back-button" @click="returnToSeats">返回选座</button>
          </template>
        </view>
      </view>
    </view>
    <view v-else class="empty">
      <text class="title">{{ error || (orderNo ? '找不到这笔订单' : '座位信息无效或不可用') }}</text>
      <button v-if="orderNo" class="primary-button" @click="goHome">返回首页</button>
      <button v-else class="primary-button" @click="returnToSeats">返回选座</button>
    </view>
  </view>
</template>

<script>
import { getSeats, getShowtime, goToLogin, orderStatusLabel, requestOrder } from '../../api/cinema.js'

const detailPath = '/pages/order/order'
const shanghaiTime = value => Date.parse(value + '+08:00')

export default {
  data() {
    return {
      showtime: null,
      showtimeId: '',
      seatId: '',
      seat: null,
      order: null,
      orderNo: '',
      idempotencyKey: '',
      now: Date.now(),
      nextRefresh: 0,
      timer: null,
      loading: false,
      busy: false,
      error: ''
    }
  },
  computed: {
    amount() {
      return Number(this.order?.amount ?? this.showtime?.price ?? 0).toFixed(2)
    },
    statusLabel() { return this.order ? orderStatusLabel(this.order) : '' },
    statusClass() { return this.order?.status.toLowerCase() },
    expired() {
      return this.order?.status === 'PENDING' && shanghaiTime(this.order.expireAt) <= this.now
    },
    countdown() {
      if (!this.order) return ''
      const remaining = Math.max(0, Math.ceil((shanghaiTime(this.order.expireAt) - this.now) / 1000))
      return String(Math.floor(remaining / 60)).padStart(2, '0') + ':' + String(remaining % 60).padStart(2, '0')
    },
    deadline() {
      return this.order?.expireAt.replace('T', ' ').slice(0, 19) || ''
    },
    returnUrl() {
      if (this.orderNo) return detailPath + '?orderNo=' + encodeURIComponent(this.orderNo)
      return detailPath + '?showtimeId=' + encodeURIComponent(this.showtimeId) + '&seatId=' + encodeURIComponent(this.seatId)
    }
  },
  onLoad({ showtimeId = '', seatId = '', orderNo = '' } = {}) {
    this.showtimeId = showtimeId
    this.seatId = seatId
    this.orderNo = orderNo
  },
  onShow() { this.loadDetails() },
  onHide() { this.stopTimer() },
  onUnload() { this.stopTimer() },
  methods: {
    async loadDetails() {
      this.loading = true
      this.error = ''
      try {
        if (this.orderNo) {
          this.order = await requestOrder(this.orderEndpoint())
          this.showtimeId = String(this.order.showtimeId)
          this.showtime = await getShowtime(this.showtimeId).catch(() => ({
            movieTitle: '场次 #' + this.showtimeId,
            cinema: '影院',
            hall: '影厅'
          }))
          this.seat = { seatCode: this.order.seatCode }
          this.startTimer()
        } else if (this.showtimeId && this.seatId) {
          const [showtime, seats] = await Promise.all([getShowtime(this.showtimeId), getSeats(this.showtimeId)])
          this.showtime = showtime
          this.seat = seats.find(seat => seat.id === this.seatId && seat.status === 'AVAILABLE') || null
        }
      } catch (error) {
        this.handleError(error)
      } finally {
        this.loading = false
      }
    },
    async submitOrder() {
      if (this.busy || !this.seat || this.order) return
      if (!this.idempotencyKey) {
        this.idempotencyKey = globalThis.crypto?.randomUUID?.()
          || ('booking-' + Date.now() + '-' + Math.random().toString(36).slice(2))
      }
      this.busy = true
      this.error = ''
      try {
        this.order = await requestOrder('/api/orders', {
          method: 'POST',
          header: { 'Idempotency-Key': this.idempotencyKey },
          data: { showtimeId: Number(this.showtimeId), seatId: Number(this.seatId) }
        })
        this.orderNo = this.order.orderNo
        this.startTimer()
        uni.redirectTo({ url: this.returnUrl })
      } catch (error) {
        this.handleError(error)
      } finally {
        this.busy = false
      }
    },
    orderEndpoint() { return '/api/orders/' + encodeURIComponent(this.orderNo) },
    async updateOrder(action) {
      if (this.busy || this.order?.status !== 'PENDING') return
      this.busy = true
      this.error = ''
      try {
        this.order = await requestOrder(this.orderEndpoint() + '/' + action, { method: 'POST' })
        this.startTimer()
      } catch (error) {
        this.handleError(error)
        if (error.status === 409) await this.refreshStatus()
      } finally {
        this.busy = false
      }
    },
    async refreshStatus() {
      try {
        this.order = await requestOrder(this.orderEndpoint())
        if (this.order.status !== 'PENDING') this.stopTimer()
      } catch (error) {
        this.handleError(error)
      }
    },
    startTimer() {
      this.stopTimer()
      this.now = Date.now()
      this.nextRefresh = this.now
      if (this.order?.status === 'PENDING') {
        this.timer = setInterval(() => {
          this.now = Date.now()
          if (this.expired && this.now >= this.nextRefresh && !this.busy) {
            this.nextRefresh = this.now + 5000
            this.refreshStatus()
          }
        }, 1000)
      }
    },
    stopTimer() {
      if (this.timer !== null) clearInterval(this.timer)
      this.timer = null
    },
    handleError(error) {
      this.error = error.message
      if (error.status === 401) goToLogin(this.returnUrl)
    },
    payOrder() {
      if (!this.expired) this.updateOrder('simulate-payment')
    },
    cancelOrder() {
      uni.showModal({
        title: '取消订单',
        content: '确定取消这笔待支付订单吗？',
        success: ({ confirm }) => { if (confirm) this.updateOrder('cancel') }
      })
    },
    returnToSeats() {
      if (!this.showtimeId) return this.goHome()
      uni.redirectTo({ url: '/pages/seats/seats?showtimeId=' + encodeURIComponent(this.showtimeId) })
    },
    goHome() { uni.reLaunch({ url: '/pages/index/index' }) }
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
.ticket-code { font-family: monospace; font-weight: 700; }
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
</style>
