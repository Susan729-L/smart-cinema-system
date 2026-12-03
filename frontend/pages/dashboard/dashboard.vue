<template>
  <view class="dashboard">
    <view v-if="!canView" class="shell"><text class="title">运营看板</text><text class="description">{{ accessError || '正在验证权限…' }}</text><button class="home-button" @click="goHome">返回首页</button></view><view v-else class="shell">
      <view class="page-heading">
        <view>
          <text class="title">运营看板</text>
          <text class="description">近 7 日运营表现 · 模拟数据</text>
        </view>
        <button class="home-button" @click="goHome">返回首页</button>
      </view>

      <view class="metrics">
        <view class="metric">
          <text class="label">近 7 日订单</text>
          <text class="value">{{ totalOrders }} <text class="unit">单</text></text>
        </view>
        <view class="metric">
          <text class="label">近 7 日模拟票房</text>
          <text class="value">¥{{ totalRevenue }}</text>
        </view>
        <view class="metric">
          <text class="label">示例场次座位占用率</text>
          <text class="value">{{ occupancyRate }}<text class="unit">%</text></text>
        </view>
      </view>

      <view class="chart-grid">
        <view class="panel">
          <text class="panel-title">每日订单量</text>
          <view id="daily-orders-chart" class="chart" role="img" aria-label="近 7 日每日订单量柱状图"></view>
        </view>
        <view class="panel">
          <text class="panel-title">每日模拟票房</text>
          <view id="daily-revenue-chart" class="chart" role="img" aria-label="近 7 日每日模拟票房折线图"></view>
        </view>
        <view class="panel occupancy-panel">
          <text class="panel-title">场次座位状态</text>
          <text class="description">{{ showtime.movieTitle }} · {{ showtime.date }} {{ showtime.startTime }} · {{ showtime.hall }}</text>
          <view class="occupancy-layout">
            <view id="seat-occupancy-chart" class="chart occupancy" role="img" aria-label="场次座位状态环形图"></view>
            <view class="legend">
              <view v-for="item in seatCounts" :key="item.name" class="legend-row">
                <text class="dot" :style="{ backgroundColor: item.itemStyle.color }"></text>
                <text>{{ item.name }}</text><text class="legend-count">{{ item.value }} 座</text>
              </view>
            </view>
          </view>
        </view>
      </view>
    </view>
  </view>
</template>

<script>
import { markRaw } from 'vue'
import { isDemo } from '../../config/backend.js'
import { requireRole } from '../../api/auth.js'
import { init, use } from 'echarts/core'
import { BarChart, LineChart, PieChart } from 'echarts/charts'
import { GridComponent, TooltipComponent } from 'echarts/components'
import { SVGRenderer } from 'echarts/renderers'
import { getShowtime, getSeats } from '../../mock/cinema.js'

use([BarChart, LineChart, PieChart, GridComponent, TooltipComponent, SVGRenderer])

const DEMO_WEEK = [
  { orders: 18, revenue: 676 },
  { orders: 23, revenue: 893 },
  { orders: 20, revenue: 752 },
  { orders: 28, revenue: 1042 },
  { orders: 36, revenue: 1398 },
  { orders: 49, revenue: 1867 },
  { orders: 41, revenue: 1591 }
]

function weekLabels() {
  const formatter = new Intl.DateTimeFormat('zh-CN', {
    timeZone: 'Asia/Shanghai', month: 'numeric', day: 'numeric'
  })
  const now = Date.now()
  return DEMO_WEEK.map((_, index) =>
    formatter.format(now - (DEMO_WEEK.length - 1 - index) * 86400000)
  )
}

function trendOptions(labels, data, type, color, unit) {
  return {
    color: [color],
    grid: { top: 20, left: unit === '元' ? 55 : 36, right: 15, bottom: 33 },
    tooltip: { trigger: 'axis', confine: true, valueFormatter: value => value + unit },
    xAxis: {
      type: 'category',
      data: labels,
      axisTick: { show: false },
      axisLabel: { color: '#626d80', hideOverlap: true },
      axisLine: { lineStyle: { color: '#dbe1eb' } }
    },
    yAxis: {
      type: 'value',
      minInterval: 1,
      splitNumber: 4,
      axisLabel: { color: '#626d80', formatter: unit === '元' ? '¥{value}' : '{value}' },
      splitLine: { lineStyle: { color: '#edf0f4' } }
    },
    series: [{
      name: unit === '元' ? '票房' : '订单',
      type,
      data,
      ...(type === 'bar'
        ? { barMaxWidth: 30, itemStyle: { borderRadius: [5, 5, 0, 0] } }
        : { smooth: true, symbolSize: 7, areaStyle: { opacity: 0.12 } })
    }]
  }
}

export default {
  data() {
    const showtime = getShowtime('1-1')
    const seats = getSeats(showtime.id)
    const statuses = [
      { code: 'SOLD', name: '已售', color: '#ce2941' },
      { code: 'HELD', name: '暂锁', color: '#be7a1a' },
      { code: 'AVAILABLE', name: '可售', color: '#329b80' }
    ]
    const seatCounts = statuses.map(({ code, name, color }) => ({
      name,
      value: seats.filter(seat => seat.status === code).length,
      itemStyle: { color }
    }))
    const occupied = seats.filter(seat => seat.status === 'SOLD' || seat.status === 'HELD').length
    return {
      showtime,
      seatCounts,
      occupancyRate: Math.round(occupied / seats.length * 100),
      totalOrders: DEMO_WEEK.reduce((sum, day) => sum + day.orders, 0),
      totalRevenue: DEMO_WEEK.reduce((sum, day) => sum + day.revenue, 0).toLocaleString('zh-CN'),
      canView: false,
      accessError: '',
      charts: [],
      observer: null
    }
  },
  async onReady() {
    if (!isDemo()) {
      try {
        await requireRole('ADMIN', '/pages/dashboard/dashboard')
        this.accessError = '统计接口的返回格式尚未提供，请成员6确认提供方。可在首页切换模拟演示查看图表。'
      } catch (error) {
        this.accessError = error.message
      }
      return
    }
    this.canView = true
    await this.$nextTick()
    const labels = weekLabels()
    this.drawChart('daily-orders-chart',
      trendOptions(labels, DEMO_WEEK.map(day => day.orders), 'bar', '#ce2941', '单'))
    this.drawChart('daily-revenue-chart',
      trendOptions(labels, DEMO_WEEK.map(day => day.revenue), 'line', '#217c65', '元'))
    this.drawChart('seat-occupancy-chart', {
      tooltip: { trigger: 'item', confine: true, formatter: '{b}：{c} 座（{d}%）' },
      series: [{
        type: 'pie',
        radius: ['52%', '75%'],
        data: this.seatCounts,
        label: { show: false },
        itemStyle: { borderColor: '#fff', borderWidth: 3 }
      }]
    })
    if (typeof ResizeObserver !== 'undefined') {
      this.observer = markRaw(new ResizeObserver(() => {
        this.charts.forEach(chart => chart.resize())
      }))
      this.charts.forEach(chart => this.observer.observe(chart.getDom()))
    } else {
      window.addEventListener('resize', this.resizeCharts)
    }
  },
  onUnload() {
    this.observer?.disconnect()
    window.removeEventListener('resize', this.resizeCharts)
    this.charts.forEach(chart => chart.dispose())
    this.charts = []
  },
  methods: {
    drawChart(id, options) {
      const host = document.getElementById(id)
      if (!host) return
      const chart = markRaw(init(host, null, { renderer: 'svg' }))
      chart.setOption(options)
      this.charts.push(chart)
    },
    resizeCharts() {
      this.charts.forEach(chart => chart.resize())
    },
    goHome() {
      uni.reLaunch({
        url: '/pages/index/index',
        fail: () => uni.showToast({ title: '暂时无法返回首页，请重试', icon: 'none' })
      })
    }
  }
}
</script>

<style scoped>
.dashboard { min-height: calc(100vh - 44px); box-sizing: border-box; padding: 36px 24px; background: #f5f6f8; color: #202432; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', 'Microsoft YaHei', sans-serif; }
.shell { max-width: 1080px; margin: auto; }
.page-heading, .legend-row { display: flex; align-items: center; gap: 12px; }
.page-heading { justify-content: space-between; margin-bottom: 24px; }
.title, .description, .panel-title, .label, .value { display: block; }
.title { font-size: 28px; font-weight: 700; }
.description, .label { margin-top: 7px; font-size: 13px; color: #626d80; line-height: 1.5; }
.home-button { flex-shrink: 0; margin: 0; padding: 0 12px; background: #fce8ec; color: #ac2237; font-size: 13px; line-height: 40px; border-radius: 8px; }
.home-button::after { border: 0; }
.metrics, .chart-grid { display: grid; gap: 16px; }
.metrics { grid-template-columns: repeat(3, minmax(0, 1fr)); margin-bottom: 16px; }
.chart-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
.metric, .panel { min-width: 0; padding: 18px; background: #fff; border: 1px solid #e2e6ed; border-radius: 14px; }
.value { margin-top: 8px; color: #ac2237; font-size: 29px; font-weight: 750; font-variant-numeric: tabular-nums; }
.unit { color: #626d80; font-size: 14px; font-weight: 500; }
.panel-title { font-size: 17px; font-weight: 700; }
.chart { width: 100%; height: 225px; }
.occupancy-panel { grid-column: 1 / -1; }
.occupancy-layout { display: grid; grid-template-columns: 220px minmax(0, 230px); gap: 10px; align-items: center; }
.occupancy { height: 185px; }
.legend { display: grid; gap: 14px; }
.legend-row { font-size: 14px; }
.dot { display: inline-block; width: 9px; height: 9px; border-radius: 50%; }
.legend-count { margin-left: auto; color: #626d80; }
@media (max-width: 620px) {
  .dashboard { padding: 24px 14px; }
  .metrics, .chart-grid { gap: 10px; }
  .chart-grid { grid-template-columns: minmax(0, 1fr); }
  .metric { padding: 10px; }
  .label { font-size: 12px; }
  .value { font-size: clamp(16px, 5vw, 23px); }
  .occupancy-layout { grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); }
  .legend-row { gap: 6px; }
}
</style>
