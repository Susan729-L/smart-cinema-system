<template>
  <view class="cinema-page"><view class="shell">
    <view class="topbar"><view class="brand"><text class="brand-mark">映</text><text>智慧影院</text><text class="location">示范影院</text></view><button class="back-home" @click="goHome">← 返回电影列表</button></view>
    <view v-if="movie" class="movie-hero">
      <image v-if="movie.posterUrl" class="feature-poster" :src="movie.posterUrl" mode="aspectFill"/>
      <view class="feature-info"><text class="feature-title">{{ movie.title }}</text><view class="feature-tags"><text>{{ movie.genre }}</text><text>{{ movie.duration }} 分钟</text></view><text class="feature-description">{{ movie.description }}</text></view>
    </view>
    <view class="schedule-heading"><text class="section-title">放映场次</text><text class="schedule-count">共 {{ showtimes.length }} 场</text></view>
    <view class="schedule-panel">
      <view v-if="loading" class="empty-sessions" role="status">正在查询场次…</view>
      <view v-else-if="error" class="empty-sessions" role="alert"><text>{{ error }}</text><button class="retry-button" @click="loadShowtimes">重试</button></view>
      <view v-else-if="!showtimes.length" class="empty-sessions">暂无放映场次</view>
      <template v-else>
        <view class="schedule-filters"><view class="time-filters"><button v-for="period in periods" :key="period" class="period-button" :class="{ active: activePeriod === period }" @click="activePeriod = period">{{ period }}</button></view></view>
        <view class="table-heading"><text>放映时间</text><text>电影 / 影厅</text><text>票价</text><text>订票</text></view>
        <view v-for="item in filteredShowtimes" :key="item.id" class="session-row">
          <view class="time-cell"><text class="start-time">{{ item.start }}</text><text class="end-time">{{ item.date }} · {{ item.end }} 散场</text></view>
          <view class="hall-cell"><text class="language">{{ item.title }}</text><text class="hall-name">{{ item.cinema }} · {{ item.hall }}</text></view>
          <view class="price-cell"><text class="session-currency">¥</text><text>{{ item.price }}</text><text class="per-ticket">/ 张</text></view>
          <button class="select-button" :disabled="!item.open" @click="openSeats(item.id)">{{ item.open ? '选座购票' : '暂无售票' }}</button>
        </view>
        <view v-if="!filteredShowtimes.length" class="empty-sessions">这个时段暂无场次。</view>
      </template>
    </view>
  </view></view>
</template>
<script>
import { requestJson } from '../../api/cinema.js'
export default {
  data() {
    return { movieId: '', movie: null, showtimes: [], loading: true, error: '', activePeriod: '全部', periods: ['全部', '上午', '下午', '晚间'] }
  },
  computed: {
    filteredShowtimes() {
      return this.showtimes.filter(item => {
        const hour = Number(item.start.split(':')[0])
        return this.activePeriod === '全部' || (this.activePeriod === '上午' && hour < 12) || (this.activePeriod === '下午' && hour >= 12 && hour < 18) || (this.activePeriod === '晚间' && hour >= 18)
      })
    }
  },
  onLoad({ movieId } = {}) {
    this.movieId = movieId || ''
    this.loadShowtimes()
  },
  methods: {
    goHome() { uni.reLaunch({ url: '/pages/index/index' }) },
    openSeats(id) { uni.navigateTo({ url: '/pages/seats/seats?showtimeId=' + encodeURIComponent(id) }) },
    async loadShowtimes() {
      this.loading = true
      this.error = ''
      try {
        const filter = this.movieId ? '?movieId=' + encodeURIComponent(this.movieId) : ''
        const [sessions, movies, cinemas, halls] = await Promise.all([
          requestJson('/api/showtimes' + filter),
          requestJson('/api/movies'),
          requestJson('/api/cinemas'),
          requestJson('/api/halls')
        ])
        if (![sessions, movies, cinemas, halls].every(Array.isArray)) {
          throw new Error('影院服务返回了无法识别的场次数据。')
        }
        const films = new Map(movies.map(movie => [String(movie.id), movie]))
        const cinemaNames = new Map(cinemas.map(cinema => [cinema.id, cinema.name]))
        const hallNames = new Map(halls.map(hall => [hall.id, hall.name]))
        this.movie = films.get(String(this.movieId)) || null
        this.showtimes = sessions.map(session => ({
          id: session.id,
          title: films.get(String(session.movieId))?.title || '电影 #' + session.movieId,
          cinema: cinemaNames.get(session.cinemaId) || '影院 #' + session.cinemaId,
          hall: hallNames.get(session.hallId) || '影厅 #' + session.hallId,
          date: session.startTime.slice(0, 10),
          start: session.startTime.slice(11, 16),
          end: session.endTime.slice(11, 16),
          open: session.saleStatus === 'OPEN' && Date.parse(session.saleCutoff + '+08:00') > Date.now(),
          price: Number(session.price).toFixed(2)
        }))
      } catch (error) {
        this.error = error.message
      } finally {
        this.loading = false
      }
    }
  }
}
</script>
<style scoped>
.cinema-page { min-height: calc(100vh - 44px); background: #f5f6f8; color: #202432; padding: 28px 40px 30px; box-sizing: border-box; font-family: -apple-system,BlinkMacSystemFont,'Segoe UI','Microsoft YaHei',sans-serif; }
.shell { max-width: 1180px; margin: auto; }
.topbar,.brand { display: flex; align-items: center; }
.topbar { justify-content: space-between; gap: 20px; margin-bottom: 28px; }
.brand { gap: 9px; font-size: 17px; font-weight: 750; letter-spacing: 1px; }
.brand-mark { display: inline-flex; align-items: center; justify-content: center; width: 28px; height: 28px; color: #fff; background: #e84054; border-radius: 8px; font-size: 16px; }
.location { font-size: 11px; color: #8b94a2; padding-left: 20px; margin-left: 15px; border-left: 1px solid #dfe3e9; font-weight: normal; }
button::after { border: 0; }
.back-home { padding: 0; margin: 0; height: 28px; line-height: 28px; background: transparent; color: #8f99a7; font-size: 11px; }
.movie-hero { display: flex; align-items: center; gap: 29px; padding: 30px 38px; background: linear-gradient(115deg,#172638,#354a60); border-radius: 18px; color: #fff; overflow: hidden; }
.theme-2 { background: linear-gradient(115deg,#493f3b,#9e8474); }
.theme-3 { background: linear-gradient(115deg,#1b3a34,#4e7561); }
.feature-poster { flex-shrink: 0; width: 140px; height: 196px; border-radius: 7px; box-shadow: 0 10px 25px rgba(0,0,0,.25); }
.feature-info { flex: 1; min-width: 0; }
.feature-kicker { display: block; font-size: 10px; color: #c4ced7; letter-spacing: 2px; margin-bottom: 15px; }
.feature-title { display: block; font-size: 34px; font-weight: 750; letter-spacing: 2px; }
.feature-tagline { display: block; font-size: 12px; color: #d5dce2; margin-top: 12px; }
.feature-tags { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 19px; }
.feature-tags > text { font-size: 9px; border: 1px solid rgba(255,255,255,.22); color: #d5dce2; padding: 4px 7px; border-radius: 4px; }
.feature-description { display: block; max-width: 480px; font-size: 10px; color: #c0ccd7; line-height: 1.9; margin-top: 16px; }
.hero-price { padding-left: 38px; border-left: 1px solid rgba(255,255,255,.15); text-align: right; margin-left: 10px; }
.hero-price > text { display: block; color: #b7c5d2; font-size: 10px; }
.hero-price > view { display: flex; align-items: baseline; gap: 4px; font-size: 44px; font-weight: 700; color: #f0e0c5; margin: 10px 0; }
.hero-currency { font-size: 19px; }
.hero-unit { font-size: 11px; font-weight: normal; margin-left: 3px; }
.hero-price .hero-price-note { font-size: 9px; }
.schedule-heading { display: flex; align-items: center; justify-content: space-between; margin: 34px 0 23px; }
.section-title { display: block; font-size: 23px; font-weight: 750; }
.section-subtitle { display: block; font-size: 11px; color: #97a0ae; margin-top: 8px; }
.schedule-count { font-size: 11px; color: #939eac; }
.schedule-panel { background: #fff; border: 1px solid #e6eaf0; border-radius: 14px; overflow: hidden; }
.cinema-info { display: flex; align-items: center; justify-content: space-between; padding: 25px 30px; border-bottom: 1px solid #eff1f5; }
.cinema-name { display: block; font-size: 17px; font-weight: 700; }
.cinema-note { display: block; color: #9ba4b1; font-size: 10px; margin-top: 8px; }
.cinema-tag { color: #8a97a6; padding: 4px 8px; border: 1px solid #e5e9ef; border-radius: 4px; font-size: 9px; }
.schedule-filters { display: flex; align-items: center; justify-content: space-between; padding: 23px 30px; border-bottom: 1px solid #eff1f5; }
.date-tag { display: flex; align-items: center; gap: 10px; padding: 10px 16px; border: 1px solid #f5cbd1; border-radius: 7px; background: #fff6f7; color: #e84054; }
.date-label { font-size: 12px; font-weight: 600; }
.date-value { font-size: 10px; }
.time-filters { display: flex; gap: 5px; }
.period-button { height: 28px; line-height: 28px; padding: 0 13px; margin: 0; color: #8b96a6; font-size: 10px; background: transparent; border-radius: 5px; }
.period-button.active { background: #f0f3f6; color: #36455b; font-weight: 600; }
.table-heading,.session-row { display: grid; grid-template-columns: 1.2fr 1.4fr 1fr 140px; gap: 20px; align-items: center; padding-left: 30px; padding-right: 30px; }
.table-heading { color: #a4acb8; font-size: 10px; background: #fcfcfd; padding-top: 14px; padding-bottom: 14px; }
.table-heading > text:last-child { text-align: right; padding-right: 26px; }
.session-row { padding-top: 25px; padding-bottom: 25px; border-top: 1px solid #f0f2f5; }
.session-row:hover { background: #fffdfd; }
.start-time { display: block; font-size: 29px; color: #243149; font-weight: 750; letter-spacing: -.5px; }
.end-time { display: block; color: #a2aab5; font-size: 10px; margin-top: 7px; }
.language { display: block; color: #546176; font-size: 12px; }
.hall-name { display: block; color: #a2aab5; font-size: 10px; margin-top: 9px; }
.hall-dot { padding: 0 6px; }
.price-cell { display: flex; align-items: baseline; gap: 3px; color: #e84054; font-size: 26px; font-weight: 700; }
.session-currency { font-size: 13px; }
.per-ticket { font-size: 10px; color: #a6aebb; font-weight: normal; margin-left: 5px; }
.select-button { display: flex; align-items: center; justify-content: space-between; gap: 20px; justify-self: end; margin: 0; padding: 0 18px; height: 36px; line-height: 36px; color: #e84054; border: 1px solid #f2b7c0; background: #fff; font-size: 11px; border-radius: 7px; }
.select-button:hover { background: #e84054; color: #fff; border-color: #e84054; }
.schedule-bottom { display: flex; align-items: center; gap: 8px; padding: 17px 30px; color: #a3abb7; font-size: 10px; border-top: 1px solid #f0f2f5; background: #fcfcfd; }
.bottom-dot { width: 4px; height: 4px; border-radius: 50%; background: #b0bac8; }
.booking-guide { display: flex; gap: 25px; padding: 24px 5px; color: #a1aab7; font-size: 10px; line-height: 1.9; }
.guide-title { color: #7e8b9d; font-weight: 600; }
.booking-guide > view { display: flex; flex-direction: column; }
.empty-sessions { padding: 50px 20px; text-align: center; color: #9aa4b2; font-size: 12px; }
.retry-button { width: fit-content; margin-top: 12px; font-size: 12px; }
.empty-movie { text-align: center; padding: 100px 10px; color: #8995a5; font-size: 15px; }
.empty-movie button { width: 150px; background: #e84054; color: #fff; margin-top: 25px; font-size: 12px; }
.footer { display: block; margin-top: 28px; font-size: 10px; color: #a1a9b5; text-align: center; line-height: 1.7; }
@media (max-width: 900px) { .movie-hero { padding: 25px; gap: 23px; } .hero-price { padding-left: 20px; } .feature-title { font-size: 29px; } .feature-poster { width: 125px; height: 175px; } .table-heading,.session-row { grid-template-columns: 1fr 1fr .8fr 125px; gap: 15px; } }
@media (max-width: 760px) {
.cinema-page { padding: 20px 16px 28px; } .topbar { margin-bottom: 23px; } .brand { font-size: 15px; } .location { padding-left: 12px; margin-left: 5px; font-size: 10px; } .back-home { font-size: 10px; }
.movie-hero { padding: 20px 16px; gap: 16px; border-radius: 13px; align-items: flex-start; } .feature-poster { width: 95px; height: 140px; } .feature-kicker { font-size: 8px; letter-spacing: 1px; margin-bottom: 11px; } .feature-title { font-size: 24px; letter-spacing: 1px; } .feature-tagline { font-size: 10px; margin-top: 10px; line-height: 1.6; } .feature-tags { gap: 5px; margin-top: 12px; } .feature-tags > text { font-size: 8px; padding: 3px 5px; } .feature-description,.hero-price { display: none; }
.schedule-heading { margin: 28px 0 19px; } .section-title { font-size: 21px; } .section-subtitle { font-size: 10px; } .cinema-info { padding: 20px 17px; } .cinema-name { font-size: 15px; } .cinema-note { font-size: 9px; } .schedule-filters { padding: 17px 14px; gap: 8px; } .date-tag { flex-direction: column; gap: 5px; padding: 8px 11px; } .date-label { font-size: 11px; } .date-value { font-size: 9px; } .time-filters { gap: 0; } .period-button { padding: 0 10px; font-size: 10px; }
.table-heading { display: none; } .session-row { grid-template-columns: 1fr 1fr auto; padding: 20px 17px; gap: 14px 12px; } .start-time { font-size: 27px; } .language { font-size: 10px; } .hall-name,.end-time { font-size: 9px; } .price-cell { justify-self: end; font-size: 23px; } .per-ticket { display: none; } .select-button { grid-column: 2 / 4; justify-self: stretch; justify-content: center; gap: 18px; height: 32px; line-height: 32px; font-size: 10px; } .schedule-bottom { padding: 15px 17px; font-size: 9px; line-height: 1.6; } .booking-guide { gap: 14px; padding: 20px 2px; font-size: 9px; } .guide-title { flex-shrink: 0; }
}
</style>
