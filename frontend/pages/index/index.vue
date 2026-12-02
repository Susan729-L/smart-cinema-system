<template>
  <view class="cinema-page"><view class="shell">
    <view class="topbar">
      <view class="brand"><text class="brand-mark">映</text><text>智慧影院</text></view>
      <view class="home-links">
        <button class="orders-button" @click="openLogin()">{{ authUsername || '账号登录' }}</button>
        <button class="orders-button" @click="openLogin('checkin')">检票员登录</button>
        <button class="orders-button" @click="openDashboard">看板演示</button>
        <button class="orders-button" @click="openOrders">我的订单</button>
      </view>
    </view>
    <view class="hero"><view class="hero-copy"><text class="hero-kicker">光影相伴 · 即刻出发</text><text class="hero-title">下一场好电影，<br/>从这里开始。</text><text class="hero-description">科幻、青春与奇幻，找到属于你的那一场。</text><button class="hero-button" @click="openShowtimes()">查看放映场次 ↗</button></view><view class="hero-art"><view class="orbit"></view><image class="hero-poster poster-back" src="/static/posters/summer.svg" mode="aspectFill"/><image class="hero-poster poster-front" src="/static/posters/space.svg" mode="aspectFill"/></view></view>
    <view class="section-heading"><view><text class="section-title">正在热映<text class="movie-count">{{ filteredMovies.length }} 部</text></text><text class="section-subtitle">选一部喜欢的电影，把时间交给故事</text></view><view class="search-box"><text class="search-icon">⌕</text><input v-model="keyword" class="search-input" placeholder="搜索电影名称" aria-label="搜索电影名称"/><button v-if="keyword" class="clear-search" aria-label="清空搜索" @click="keyword = ''">×</button></view></view>
    <view class="filters"><button v-for="category in categories" :key="category" class="filter-pill" :class="{ active: activeCategory === category }" @click="activeCategory = category">{{ category }}</button></view>
    <view v-if="loading" class="no-movies" role="status">正在查询电影…</view>
    <view v-else-if="error" class="no-movies" role="alert"><text>{{ error }}</text><button @click="loadMovies">重试</button></view>
    <view v-else-if="filteredMovies.length" class="movie-grid"><view v-for="movie in filteredMovies" :key="movie.id" class="movie-card"><view class="poster-wrap"><image v-if="movie.posterUrl" class="movie-poster" :src="movie.posterUrl" mode="aspectFill"/><text class="poster-badge">{{ movie.genre }}</text></view><view class="movie-body"><view class="movie-heading"><text class="movie-title">{{ movie.title }}</text><text class="movie-duration">{{ movie.duration }} 分钟</text></view><text class="movie-description">{{ movie.description }}</text><view class="movie-bottom"><button class="buy-button" @click="openShowtimes(movie.id)">查看场次<text>→</text></button></view></view></view></view>
    <view v-else class="no-movies"><text>{{ movies.length ? '没有找到匹配的电影' : '暂未发布电影' }}</text><button v-if="movies.length" @click="resetFilters">清除筛选，查看全部</button></view>
  </view></view>
</template>
<script>
import { AUTH_SESSION_KEY, requestJson } from '../../api/cinema.js'
export default {
  data() {
    return { movies: [], keyword: '', activeCategory: '全部', authUsername: '', loading: true, error: '' }
  },
  computed: {
    categories() { return ['全部', ...new Set(this.movies.map(movie => movie.genre).filter(Boolean))] },
    filteredMovies() {
      const keyword = this.keyword.trim().toLowerCase()
      return this.movies.filter(movie => (this.activeCategory === '全部' || movie.genre === this.activeCategory) && movie.title.toLowerCase().includes(keyword))
    }
  },
  onLoad() { this.loadMovies() },
  onShow() { this.authUsername = uni.getStorageSync(AUTH_SESSION_KEY)?.username || '' },
  methods: {
    async loadMovies() {
      this.loading = true
      this.error = ''
      try {
        const movies = await requestJson('/api/movies')
        if (!Array.isArray(movies)) throw new Error('影院服务返回了无法识别的电影数据。')
        this.movies = movies
      } catch (error) {
        this.error = error.message
      } finally {
        this.loading = false
      }
    },
    openDashboard() {
      uni.navigateTo({ url: '/pages/dashboard/dashboard' })
    },
    openOrders() {
      uni.navigateTo({ url: '/pages/orders/orders' })
    },
    resetFilters() { this.keyword = ''; this.activeCategory = '全部' },
    openLogin(mode) {
      uni.navigateTo({ url: '/pages/login/login' + (mode === 'checkin' ? '?mode=checkin' : '') })
    },
    openShowtimes(movieId) {
      uni.navigateTo({
        url: '/pages/showtimes/showtimes' + (movieId ? '?movieId=' + encodeURIComponent(movieId) : ''),
        fail: error => uni.showModal({ title: '跳转失败', content: error.errMsg || '请稍后再试', showCancel: false })
      })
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
.home-links { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 8px; }
.orders-button { margin: 0; padding: 0 12px; background: #fce8ec; color: #ac2237; border-radius: 8px; font-size: 13px; line-height: 40px; white-space: nowrap; }
button::after { border: 0; }
.hero { position: relative; display: flex; justify-content: space-between; height: 260px; background: #142238; border-radius: 18px; overflow: hidden; box-shadow: 0 8px 30px rgba(20,34,56,.08); }
.hero-copy { position: relative; z-index: 2; padding: 33px 45px; }
.hero-kicker { display: block; color: #92abc2; font-size: 10px; letter-spacing: 3px; margin-bottom: 13px; }
.hero-title { display: block; font-size: 35px; font-weight: 750; color: #fff; line-height: 1.4; letter-spacing: 2px; }
.hero-description { display: block; font-size: 11px; color: #a5b4c6; margin-top: 12px; }
.hero-button { display: inline-flex; align-items: center; height: 35px; line-height: 35px; margin: 20px 0 0; padding: 0 14px; background: #f0e6d4; color: #29354a; font-size: 10px; border-radius: 6px; }
.hero-art { position: absolute; right: 60px; top: -15px; width: 470px; height: 320px; }
.orbit { position: absolute; width: 530px; height: 530px; border: 1px solid rgba(164,189,208,.1); border-radius: 50%; left: -30px; top: -100px; }
.hero-poster { position: absolute; width: 155px; height: 217px; border-radius: 7px; box-shadow: 0 18px 30px rgba(0,0,0,.4); border: 1px solid rgba(255,255,255,.15); }
.poster-back { left: 215px; top: 30px; transform: rotate(13deg); }
.poster-front { left: 85px; top: 43px; transform: rotate(-11deg); }
.section-heading { display: flex; align-items: center; justify-content: space-between; gap: 20px; margin-top: 35px; }
.section-title { display: flex; align-items: center; gap: 12px; font-size: 23px; font-weight: 750; }
.movie-count { color: #a0a8b5; font-size: 11px; font-weight: normal; }
.section-subtitle { display: block; color: #97a0ae; font-size: 11px; margin-top: 8px; }
.search-box { display: flex; align-items: center; width: 230px; height: 39px; padding: 0 13px; background: #fff; border: 1px solid #e6e9ef; border-radius: 8px; box-sizing: border-box; gap: 7px; }
.search-icon { color: #a0a9b5; font-size: 23px; }
.search-input { flex: 1; min-width: 0; font-size: 11px; height: 36px; }
.clear-search { padding: 0; margin: 0; line-height: 24px; width: 20px; font-size: 17px; color: #9aa4b1; background: transparent; }
.filters { display: flex; gap: 8px; margin: 23px 0 22px; }
.filter-pill { margin: 0; padding: 0 19px; height: 30px; line-height: 30px; color: #8b94a2; background: transparent; border-radius: 6px; font-size: 11px; }
.filter-pill.active { color: #e84054; background: #fce8ec; font-weight: 600; }
.movie-grid { display: grid; grid-template-columns: repeat(3,minmax(0,1fr)); gap: 25px; }
.movie-card { min-width: 0; overflow: hidden; background: #fff; border: 1px solid #e6eaf0; border-radius: 13px; box-shadow: 0 4px 16px rgba(29,39,55,.025); transition: transform .2s,box-shadow .2s; }
.movie-card:hover { transform: translateY(-4px); box-shadow: 0 10px 22px rgba(29,39,55,.07); }
.poster-wrap { position: relative; height: 300px; overflow: hidden; background: #243b48; }
.movie-poster { width: 100%; height: 100%; }
.poster-shade { position: absolute; left: 0; bottom: 0; right: 0; height: 65px; background: linear-gradient(transparent,rgba(0,0,0,.45)); }
.poster-badge { position: absolute; top: 15px; left: 15px; color: #fff; background: rgba(8,20,30,.35); border: 1px solid rgba(255,255,255,.2); padding: 4px 8px; border-radius: 4px; font-size: 9px; }
.poster-tagline { position: absolute; bottom: 15px; left: 20px; color: #fff; font-size: 10px; letter-spacing: 1px; }
.movie-body { padding: 22px; }
.movie-heading { display: flex; align-items: baseline; justify-content: space-between; gap: 10px; }
.movie-title { font-size: 21px; font-weight: 750; }
.movie-duration { color: #a1a9b5; font-size: 10px; }
.movie-genre { display: block; color: #8c96a5; font-size: 10px; margin-top: 9px; }
.movie-description { display: block; margin-top: 13px; color: #a1a8b3; font-size: 10px; line-height: 1.8; min-height: 36px; }
.movie-bottom { display: flex; align-items: center; justify-content: space-between; gap: 8px; padding-top: 18px; margin-top: 15px; border-top: 1px solid #f0f2f5; }
.starting-price { display: flex; align-items: baseline; color: #e84054; font-size: 26px; font-weight: 750; gap: 2px; }
.currency { font-size: 13px; }
.price-unit { color: #a5adba; font-size: 10px; font-weight: normal; margin-left: 4px; }
.buy-button { display: flex; align-items: center; justify-content: space-between; gap: 22px; margin: 0; padding: 0 15px; height: 36px; line-height: 36px; background: #e84054; color: #fff; font-size: 11px; border-radius: 7px; }
.service-strip { margin-top: 30px; padding: 24px; display: grid; grid-template-columns: repeat(3,1fr); background: #eceff3; border-radius: 12px; }
.service-strip > view { display: flex; gap: 14px; align-items: center; justify-content: center; }
.service-number { font-size: 25px; font-weight: 300; color: #bdc6d3; }
.service-title { display: block; font-size: 11px; color: #6e7b8e; }
.service-detail { display: block; font-size: 9px; color: #a1aab7; margin-top: 6px; }
.no-movies { text-align: center; padding: 70px 20px; color: #8b95a3; font-size: 13px; background: #fff; border-radius: 12px; }
.no-movies button { margin-top: 20px; width: 160px; font-size: 11px; background: #fce8ec; color: #e84054; border-radius: 6px; }
.footer { display: block; margin-top: 28px; font-size: 10px; color: #a1a9b5; text-align: center; line-height: 1.7; }
@media (max-width: 900px) { .hero-art { right: -60px; opacity: .8; } .hero-copy { padding-left: 30px; } .movie-grid { gap: 16px; } .movie-body { padding: 15px; } .buy-button { gap: 10px; padding: 0 12px; } .movie-title { font-size: 19px; } .poster-wrap { height: 260px; } }
@media (max-width: 760px) {
.cinema-page { padding: 20px 16px 28px; } .topbar { margin-bottom: 23px; } .brand { font-size: 15px; } .location { padding-left: 12px; margin-left: 5px; font-size: 10px; }
.hero { height: 225px; border-radius: 13px; } .hero-copy { padding: 27px 21px; } .hero-kicker { font-size: 8px; letter-spacing: 2px; } .hero-title { font-size: 26px; letter-spacing: 1px; } .hero-description { max-width: 170px; font-size: 9px; line-height: 1.7; } .hero-button { margin-top: 15px; font-size: 9px; height: 30px; line-height: 30px; } .hero-art { right: -210px; top: 15px; transform: scale(.78); opacity: .42; }
.section-heading { flex-wrap: wrap; margin-top: 28px; gap: 18px; } .section-title { font-size: 21px; } .section-subtitle { font-size: 10px; } .search-box { width: 100%; } .filters { margin: 17px 0; } .filter-pill { font-size: 10px; padding: 0 17px; }
.movie-grid { grid-template-columns: 1fr; gap: 16px; } .movie-card { display: flex; padding: 12px; gap: 15px; border-radius: 12px; } .movie-card:hover { transform: none; } .poster-wrap { width: 112px; height: 162px; flex-shrink: 0; border-radius: 6px; } .poster-badge { top: 7px; left: 6px; padding: 2px 4px; font-size: 8px; } .poster-tagline,.poster-shade { display: none; } .movie-body { flex: 1; min-width: 0; padding: 3px 0 0; display: flex; flex-direction: column; } .movie-heading { display: block; } .movie-title { font-size: 18px; } .movie-duration { display: block; margin-top: 6px; font-size: 9px; } .movie-genre { margin-top: 6px; font-size: 9px; } .movie-description { margin-top: 8px; font-size: 9px; line-height: 1.7; min-height: 0; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; } .movie-bottom { margin-top: auto; padding-top: 10px; border: 0; } .starting-price { font-size: 23px; } .buy-button { height: 31px; line-height: 31px; font-size: 10px; gap: 8px; padding: 0 10px; }
.service-strip { padding: 19px 9px; margin-top: 22px; } .service-strip > view { gap: 6px; } .service-number { font-size: 18px; } .service-title { font-size: 9px; } .service-detail { display: none; }
}
</style>
