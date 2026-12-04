<template>
  <view class="seat-page">
    <template v-if="showtime">
      <view class="booking-header">
        <view class="brand-row">
          <view class="brand"><text class="brand-mark">映</text><text>智慧影院</text></view>
          <text class="header-caption">好电影，从好座位开始</text>
        </view>
        <view class="booking-heading">
          <view>
            <text class="eyebrow">{{ showtime.cinema }}</text>
            <text class="page-title">选择你的观影位置</text>
          </view>
          <view class="steps"><text class="step-active">01 选择座位</text><text class="step-divider">—</text><text>02 确认订单</text><text class="step-divider">—</text><text>03 完成购票</text></view>
        </view>
      </view>

      <view class="booking-layout">
        <view class="hall-panel">
          <view class="panel-top">
            <view><text class="hall-title">{{ showtime.hall }}</text><text class="hall-subtitle">{{ showtime.language }} · 共 {{ seats.length }} 座</text></view>
            <view class="legend">
              <view><text class="legend-chair"></text><text>可选</text></view>
              <view><text class="legend-chair legend-selected"></text><text>已选</text></view>
              <view><text class="legend-chair legend-sold"></text><text>已售</text></view>
              <view><text class="legend-chair legend-held"></text><text>暂锁</text></view>
            </view>
          </view>

          <view class="stage">
            <view class="screen-arc"></view>
            <text class="screen-label">{{ showtime.hall }} · 银幕</text>
            <text class="screen-direction">面向银幕</text>
          </view>

          <scroll-view scroll-x class="map-scroll">
            <view class="seat-map" :style="mapStyle">
              <view v-if="demo" class="center-line"></view>
              <view class="column-row">
                <text class="row-label"></text>
                <text v-for="column in columnNumbers" :key="column" class="column-label" :class="{ 'after-aisle': demo && column === 5 }">{{ column }}</text>
              </view>
              <view v-for="row in seatRows" :key="row.row" class="seat-row">
                <text class="row-label">{{ row.row }}</text>
                <button
                  v-for="seat in row.seats"
                  :key="seat.id"
                  class="seat-button"
                  :class="[seatClass(seat), { 'after-aisle': demo && seat.column === 5 }]"
                  :disabled="seat.status !== 'AVAILABLE'"
                  :aria-label="seat.row + '排' + seat.column + '座，' + seatStatusLabel(seat)"
                  :title="seat.row + '排' + seat.column + '座 · ' + seatStatusLabel(seat)"
                  @click="selectSeat(seat)"
                >
                  <view class="chair-back"><text v-if="seat.id === selectedSeatId" class="chair-check">✓</text><text v-else-if="seat.status === 'SOLD'" class="chair-cross">×</text></view>
                  <view class="chair-base"></view>
                  <view class="chair-arm arm-left"></view><view class="chair-arm arm-right"></view>
                </button>
              </view>
              <view v-if="demo" class="map-bottom"><text class="exit-label">← 出口</text><text>中 间 过 道</text><text class="exit-label">出口 →</text></view>
            </view>
          </scroll-view>
          <view class="hall-footnote"><text class="hint-dot"></text><text>点击可选座位可更换，再次点击已选座位可取消</text></view>
        </view>

        <view class="ticket-panel">
          <view class="movie-section">
            <text class="ticket-eyebrow">本场电影</text>
            <text class="movie-title">{{ showtime.movieTitle }}</text>
            <view class="movie-tags"><text>{{ showtime.language }}</text><text>{{ showtime.hall }}</text></view>
            <view class="session-line"><text class="session-date">{{ showtime.date }}</text><text class="session-time">{{ showtime.startTime }}</text></view>
            <text class="session-end">{{ showtime.endTime }} 散场 · {{ showtime.cinema }}</text>
          </view>
          <view class="ticket-divider"><view></view></view>
          <view class="selection-section">
            <view class="selection-heading"><text>已选座位</text><text class="selection-count">{{ selectedSeat ? '1' : '0' }} / 1</text></view>
            <view v-if="selectedSeat" class="seat-ticket">
              <view><text class="ticket-seat">{{ selectedSeat.row }}排 {{ selectedSeat.column }}座</text><text class="ticket-price">¥{{ showtime.price.toFixed(2) }}</text></view>
              <button class="remove-seat" aria-label="取消所选座位" @click="selectedSeatId = ''">×</button>
            </view>
            <view v-else class="selection-empty"><text class="empty-seat-symbol">＋</text><text>选一个喜欢的位置</text><text class="empty-subtitle">座位将显示在这里</text></view>
            <view class="booking-note"><text class="note-title">购票提示</text><text>每单限选 1 个座位。</text><text>{{ demo ? '当前为模拟场次。' : '下单成功后才会占座。' }}</text></view>
          </view>
          <view class="checkout">
            <view class="price-line"><view><text class="total-label">合计</text><text class="total-price"><text class="currency">¥</text>{{ totalAmount }}</text></view><text class="ticket-unit">{{ selectedSeat ? '1 张电影票' : '尚未选座' }}</text></view>
            <button class="confirm-button" :disabled="!selectedSeat" @click="confirmSelection"><text>{{ selectedSeat ? '确认选座' : '请先选择座位' }}</text><text v-if="selectedSeat" class="button-arrow">→</text></button>
          </view>
        </view>
      </view>
      <text class="demo-footer">{{ demo ? '当前为模拟演示数据' : '未知状态的座位暂不可选' }}</text>
    </template>
    <view v-else class="invalid-state"><text class="invalid-title">{{ loading ? '正在加载座位…' : error || '暂时找不到这个场次' }}</text><button v-if="!loading" @click="loadSeats">重新加载</button><button @click="goHome">返回首页</button></view>
  </view>
</template>

<script>
import { getShowtime, getSeats } from '../../api/cinema.js'
import { isDemo } from '../../config/backend.js'
import { requireRole } from '../../api/auth.js'

export default {
  data() {
    return { showtime: null, seats: [], selectedSeatId: '', showtimeId: '', error: '', loading: false, demo: isDemo() }
  },
  computed: {
    columnNumbers() {
      const largest = Math.max(0, ...this.seats.map(seat => seat.column))
      return Array.from({ length: largest }, (_, index) => index + 1)
    },
    seatRows() {
      return [...new Set(this.seats.map(seat => seat.row))].sort((a, b) => a - b).map(row => ({
        row,
        seats: this.columnNumbers.map(column =>
          this.seats.find(seat => seat.row === row && seat.column === column)
            || { id: 'gap-' + row + '-' + column, row, column, status: 'EMPTY' }
        )
      }))
    },
    mapStyle() {
      return { minWidth: (this.columnNumbers.length * 36 + 40) + 'px', width: 'max-content' }
    },
    selectedSeat() {
      return this.seats.find(seat => seat.id === this.selectedSeatId && seat.status === 'AVAILABLE') || null
    },
    totalAmount() {
      return this.selectedSeat && this.showtime ? this.showtime.price.toFixed(2) : '0.00'
    }
  },
  onLoad(options) {
    this.showtimeId = options.showtimeId || ''
  },
  onShow() {
    this.loadSeats()
  },
  methods: {
    async loadSeats() {
      this.loading = true
      this.error = ''
      this.showtime = null
      this.seats = []
      this.selectedSeatId = ''
      try {
        const [showtime, seats] = await Promise.all([getShowtime(this.showtimeId), getSeats(this.showtimeId)])
        this.showtime = showtime
        this.seats = seats
      } catch (error) {
        this.error = error.message
      } finally {
        this.loading = false
      }
    },
    seatClass(seat) {
      if (seat.status === 'EMPTY') return 'gap'
      if (seat.status === 'SOLD') return 'sold'
      if (seat.status === 'HELD') return 'held'
      if (seat.status !== 'AVAILABLE') return 'unknown'
      return seat.id === this.selectedSeatId ? 'selected' : 'available'
    },
    seatStatusLabel(seat) {
      return { available: '可选', selected: '已选', sold: '已售', held: '暂时锁定', unknown: '状态未知，不可选', gap: '无座位' }[this.seatClass(seat)]
    },
    selectSeat(seat) {
      if (seat.status !== 'AVAILABLE') return
      this.selectedSeatId = this.selectedSeatId === seat.id ? '' : seat.id
    },
    async confirmSelection() {
      if (!this.showtime || !this.selectedSeat) return
      const next = '/pages/order/order?showtimeId=' + encodeURIComponent(this.showtime.id)
        + '&seatId=' + encodeURIComponent(this.selectedSeat.id)
      try {
        if (!this.demo) await requireRole('USER', next)
        uni.navigateTo({ url: next })
      } catch (error) {
        uni.showToast({ title: error.message, icon: 'none' })
      }
    },
    goHome() {
      uni.reLaunch({ url: '/pages/index/index' })
    }
  }
}
</script>

<style scoped>
.seat-page { min-height: calc(100vh - 44px); box-sizing: border-box; padding: 32px 44px 24px; background: #f5f6f8; color: #202432; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', 'Microsoft YaHei', sans-serif; }
.booking-header, .booking-layout, .demo-footer { max-width: 1180px; margin-left: auto; margin-right: auto; }
.brand-row, .brand, .booking-heading, .steps, .panel-top, .legend, .legend > view, .selection-heading, .price-line, .session-line, .movie-tags, .seat-ticket, .total-price, .confirm-button, .hall-footnote { display: flex; align-items: center; }
.brand-row { justify-content: space-between; padding-bottom: 30px; }
.brand { gap: 9px; font-size: 17px; font-weight: 750; letter-spacing: 1px; }
.brand-mark { display: inline-flex; align-items: center; justify-content: center; width: 28px; height: 28px; background: #e84054; color: #fff; border-radius: 8px; font-size: 16px; }
.header-caption { font-size: 12px; color: #9298a4; letter-spacing: 1px; }
.booking-heading { justify-content: space-between; gap: 20px; margin-bottom: 27px; }
.eyebrow { display: block; color: #8d929e; font-size: 12px; margin-bottom: 9px; }
.page-title { display: block; font-size: 27px; font-weight: 750; letter-spacing: 1px; }
.steps { gap: 14px; color: #9ba0ab; font-size: 12px; }
.step-active { color: #e84054; font-weight: 600; }
.step-divider { color: #d2d5dc; }
.booking-layout { display: grid; grid-template-columns: minmax(0, 1fr) 310px; gap: 24px; align-items: start; }
.hall-panel { min-width: 0; background: #fff; border: 1px solid #e9ebef; border-radius: 18px; overflow: hidden; box-shadow: 0 6px 24px rgba(32, 36, 50, .025); }
.panel-top { justify-content: space-between; padding: 25px 28px; border-bottom: 1px solid #f0f1f4; gap: 14px; }
.hall-title { display: block; font-size: 17px; font-weight: 700; }
.hall-subtitle { display: block; margin-top: 6px; color: #969ca7; font-size: 11px; }
.legend { gap: 15px; flex-wrap: wrap; color: #777e8a; font-size: 11px; }
.legend > view { gap: 5px; }
.legend-chair { display: inline-block; width: 12px; height: 11px; border: 1.5px solid #b9c2ce; border-bottom-width: 3px; border-radius: 4px 4px 3px 3px; background: #fff; }
.legend-selected { background: #36b693; border-color: #36b693; }
.legend-sold { background: #d5dbe3; border-color: #d5dbe3; }
.legend-held { background: #f8e8c9; border-color: #dcbf83; }
.stage { position: relative; height: 143px; padding-top: 36px; box-sizing: border-box; text-align: center; overflow: hidden; }
.screen-arc { width: 62%; max-width: 340px; height: 36px; border-top: 4px solid #bec8d5; border-radius: 50% 50% 0 0; margin: 0 auto; background: linear-gradient(to bottom, #edf1f7, rgba(245,247,250,0)); }
.screen-label { position: absolute; top: 51px; left: 0; right: 0; color: #7f8b9a; font-size: 11px; letter-spacing: 2px; }
.screen-direction { display: block; margin-top: 10px; color: #b7bec8; font-size: 10px; letter-spacing: 3px; }
.map-scroll { width: 100%; }
.seat-map { position: relative; box-sizing: border-box; width: 528px; margin: 0 auto; padding: 0 12px 10px; }
.center-line { position: absolute; top: -10px; bottom: 43px; left: 53.5%; border-left: 1px dashed #dce2e9; z-index: 0; }
.column-row, .seat-row { position: relative; display: flex; align-items: center; gap: 12px; z-index: 1; }
.column-row { margin-bottom: 13px; }
.row-label { flex: 0 0 28px; width: 28px; color: #a2aab7; font-size: 11px; text-align: center; }
.column-label { flex: 0 0 42px; width: 42px; color: #a2aab7; font-size: 10px; text-align: center; }
.seat-row { margin-bottom: 17px; }
.after-aisle { margin-left: 24px !important; }
.seat-button { position: relative; flex: 0 0 42px; width: 42px; height: 42px; min-height: 0; padding: 0; margin: 0; border: 0; border-radius: 6px; background: transparent; line-height: normal; overflow: visible; cursor: pointer; transition: transform .16s ease; }
.seat-button.gap { visibility: hidden; }
.unknown { opacity: .35; }
.seat-row { white-space: nowrap; }
.seat-button::after { border: 0; }
.seat-button[disabled] { background: transparent; cursor: not-allowed; }
.seat-button:focus-visible { outline: 2px solid #36b693; outline-offset: 4px; }
.seat-button.available:hover { transform: translateY(-3px); }
.chair-back { position: absolute; left: 7px; top: 4px; width: 28px; height: 25px; box-sizing: border-box; border: 1.6px solid #b4becb; background: #fff; border-radius: 7px 7px 4px 4px; display: flex; align-items: center; justify-content: center; }
.chair-base { position: absolute; left: 5px; top: 28px; width: 32px; height: 7px; box-sizing: border-box; border: 1.6px solid #b4becb; background: #fff; border-radius: 3px 3px 5px 5px; }
.chair-arm { position: absolute; top: 19px; width: 5px; height: 13px; border: 1.4px solid #b4becb; border-radius: 3px; box-sizing: border-box; background: #fff; }
.arm-left { left: 3px; }
.arm-right { right: 3px; }
.selected .chair-back, .selected .chair-base, .selected .chair-arm { background: #36b693; border-color: #2ea382; }
.selected .chair-back { box-shadow: 0 3px 9px rgba(54,182,147,.2); }
.sold .chair-back, .sold .chair-base, .sold .chair-arm { background: #dce1e8; border-color: #cfd6e0; }
.held .chair-back, .held .chair-base, .held .chair-arm { background: #faedda; border-color: #dbbf90; }
.chair-check { color: #fff; font-size: 16px; font-weight: bold; line-height: 1; }
.chair-cross { color: #b5bfcc; font-size: 15px; line-height: 1; }
.map-bottom { display: flex; justify-content: space-between; padding: 17px 10px 0 41px; color: #adb5c1; font-size: 9px; }
.exit-label { color: #aab7b4; }
.hall-footnote { justify-content: center; gap: 7px; margin: 34px 18px 27px; color: #9ca3af; font-size: 11px; text-align: center; line-height: 1.6; }
.hint-dot { flex-shrink: 0; width: 4px; height: 4px; border-radius: 50%; background: #aeb7c4; }
.ticket-panel { border: 1px solid #e9ebef; background: #fff; border-radius: 18px; overflow: hidden; box-shadow: 0 6px 24px rgba(32,36,50,.025); }
.movie-section { padding: 27px 25px 24px; }
.ticket-eyebrow { display: block; font-size: 10px; color: #9aa1ac; letter-spacing: 2px; margin-bottom: 12px; }
.movie-title { display: block; font-size: 24px; font-weight: 750; line-height: 1.4; }
.movie-tags { gap: 7px; margin-top: 14px; }
.movie-tags > text { color: #7c8592; border: 1px solid #e4e7ed; border-radius: 4px; padding: 3px 7px; font-size: 10px; }
.session-line { gap: 11px; margin-top: 25px; }
.session-date { font-size: 12px; color: #727b8a; }
.session-time { font-size: 20px; font-weight: 700; }
.session-end { display: block; font-size: 10px; color: #9ba2ae; margin-top: 9px; line-height: 1.6; }
.ticket-divider { position: relative; padding: 0 23px; height: 1px; }
.ticket-divider > view { border-top: 1px dashed #e1e5eb; }
.ticket-divider::before, .ticket-divider::after { content: ''; position: absolute; top: -7px; width: 14px; height: 14px; background: #f5f6f8; border: 1px solid #e9ebef; border-radius: 50%; }
.ticket-divider::before { left: -8px; }
.ticket-divider::after { right: -8px; }
.selection-section { padding: 23px 25px; }
.selection-heading { justify-content: space-between; font-size: 12px; font-weight: 600; }
.selection-count { color: #a7aeb9; font-size: 10px; font-weight: normal; }
.selection-empty { display: flex; flex-direction: column; align-items: center; justify-content: center; height: 112px; margin-top: 15px; border: 1px dashed #e1e5eb; border-radius: 9px; color: #969eaa; font-size: 12px; background: #fcfcfd; }
.empty-seat-symbol { font-size: 22px; color: #b8c2ce; margin-bottom: 5px; font-weight: 300; }
.empty-subtitle { font-size: 10px; color: #b0b7c1; margin-top: 7px; }
.seat-ticket { justify-content: space-between; margin-top: 15px; border: 1px solid #c8e8de; background: #f0faf6; border-radius: 9px; padding: 16px; }
.ticket-seat { display: block; color: #279777; font-size: 16px; font-weight: 700; }
.ticket-price { display: block; color: #70a593; font-size: 11px; margin-top: 7px; }
.remove-seat { margin: 0; padding: 0; width: 26px; height: 26px; line-height: 24px; font-size: 20px; color: #74ae9b; background: transparent; }
.remove-seat::after { border: 0; }
.booking-note { display: flex; flex-direction: column; gap: 7px; color: #9da4af; font-size: 10px; line-height: 1.6; margin-top: 25px; }
.note-title { color: #747e8d; font-size: 11px; margin-bottom: 2px; }
.checkout { padding: 21px 25px 25px; background: #fff; border-top: 1px solid #f0f1f4; }
.price-line { justify-content: space-between; margin-bottom: 18px; }
.price-line > view { display: flex; align-items: baseline; gap: 9px; }
.total-label { font-size: 11px; color: #828b99; }
.total-price { display: inline-flex; gap: 2px; color: #e84054; font-size: 30px; font-weight: 750; letter-spacing: -1px; }
.currency { font-size: 15px; letter-spacing: 0; }
.ticket-unit { font-size: 10px; color: #a1a8b3; }
.confirm-button { width: 100%; justify-content: space-between; padding: 0 19px; height: 48px; line-height: 48px; border-radius: 9px; background: #e84054; color: #fff; font-size: 13px; font-weight: 600; margin: 0; box-shadow: 0 5px 12px rgba(232,64,84,.13); }
.confirm-button::after { border: 0; }
.confirm-button[disabled] { background: #edf0f4; color: #a8afba; box-shadow: none; justify-content: center; }
.button-arrow { font-size: 20px; font-weight: normal; }
.demo-footer { display: block; margin-top: 22px; color: #abb1bc; text-align: center; font-size: 10px; }
.invalid-state { max-width: 500px; margin: 100px auto; text-align: center; color: #8c95a3; font-size: 13px; }
.invalid-title { display: block; font-size: 22px; color: #202432; margin-bottom: 14px; }
.invalid-state button { width: 160px; margin-top: 30px; background: #e84054; color: #fff; font-size: 14px; border-radius: 8px; }
@media (max-width: 1080px) and (min-width: 761px) {
  .seat-page { padding: 25px 20px; }
  .booking-layout { grid-template-columns: minmax(0, 1fr) 280px; gap: 16px; }
  .panel-top { padding: 20px; flex-wrap: wrap; }
  .seat-map { width: 476px; }
  .column-row, .seat-row { gap: 7px; }
  .steps { gap: 7px; font-size: 10px; }
}
@media (max-width: 760px) {
  .seat-page { padding: 20px 14px 150px; }
  .brand-row { padding-bottom: 24px; }
  .brand { font-size: 15px; }
  .header-caption { font-size: 10px; letter-spacing: 0; }
  .booking-heading { margin-bottom: 18px; }
  .page-title { font-size: 22px; }
  .steps { display: none; }
  .booking-layout { display: flex; flex-direction: column; gap: 16px; }
  .hall-panel, .ticket-panel { box-sizing: border-box; width: 100%; border-radius: 14px; }
  .panel-top { padding: 17px 16px; align-items: flex-start; }
  .hall-title { font-size: 15px; }
  .hall-subtitle { font-size: 9px; }
  .legend { gap: 8px; font-size: 9px; max-width: 200px; justify-content: flex-end; }
  .legend-chair { width: 10px; height: 9px; }
  .stage { height: 118px; padding-top: 26px; }
  .screen-label { top: 41px; }
  .screen-direction { margin-top: 4px; }
  .seat-map { width: 340px; padding: 0 9px 8px; }
  .column-row, .seat-row { gap: 8px; }
  .row-label { flex-basis: 20px; width: 20px; font-size: 10px; }
  .column-label { flex-basis: 28px; width: 28px; font-size: 9px; }
  .seat-row { margin-bottom: 14px; }
  .after-aisle { margin-left: 14px !important; }
  .seat-button { flex-basis: 28px; width: 28px; height: 32px; }
  .chair-back { left: 4px; top: 3px; width: 20px; height: 20px; border-radius: 5px 5px 3px 3px; }
  .chair-base { left: 3px; top: 22px; width: 22px; height: 6px; }
  .chair-arm { top: 16px; width: 4px; height: 10px; }
  .arm-left { left: 1px; }
  .arm-right { right: 1px; }
  .chair-check, .chair-cross { font-size: 12px; }
  .center-line { left: 53%; }
  .map-bottom { padding: 12px 2px 0 27px; font-size: 8px; }
  .hall-footnote { margin: 23px 12px 20px; font-size: 9px; }
  .movie-section { padding: 20px; }
  .ticket-eyebrow { margin-bottom: 8px; }
  .movie-title { font-size: 21px; }
  .movie-tags { margin-top: 10px; }
  .session-line { margin-top: 16px; }
  .selection-section { padding: 20px; }
  .selection-empty { height: 90px; }
  .booking-note { margin-top: 18px; }
  .checkout { position: fixed; bottom: 0; left: 0; right: 0; z-index: 20; padding: 15px 20px calc(15px + env(safe-area-inset-bottom)); display: flex; align-items: center; gap: 20px; box-shadow: 0 -4px 20px rgba(32,36,50,.05); }
  .price-line { margin: 0; min-width: 115px; }
  .price-line > view { display: block; }
  .total-label { display: block; margin-bottom: 2px; }
  .total-price { font-size: 26px; }
  .ticket-unit { display: none; }
  .confirm-button { flex: 1; width: auto; }
  .demo-footer { font-size: 9px; line-height: 1.6; }
}
</style>