<template>
  <view class="login-page">
    <view class="login-panel">
      <button class="back" @click="goHome">← 返回电影列表</button>
      <text class="title">{{ isCheckin ? '检票员登录' : registering ? '注册购票账号' : '账号登录' }}</text>
      <form v-if="!signedInUser" class="credentials" @submit="submit">
        <label for="cinema-username">用户名</label>
        <input id="cinema-username" v-model="username" aria-label="用户名" placeholder="请输入用户名" />
        <label for="cinema-password">密码</label>
        <input id="cinema-password" v-model="password" type="password" aria-label="密码" placeholder="请输入密码" />
        <button class="submit" form-type="submit" :disabled="submitting" :loading="submitting">{{ registering ? '注册并登录' : '登录' }}</button>
        <button v-if="!isCheckin" type="button" class="back" :disabled="submitting" @click="registering = !registering">{{ registering ? '返回登录' : '注册购票账号' }}</button>
      </form>
      <text v-if="error" class="error" role="alert">{{ error }}</text>
      <view v-if="signedInUser" class="success" role="status">
        <text>{{ signedInUser }} 已登录</text>
        <form v-if="isCheckin" class="credentials" @submit="verifyTicket">
          <label for="ticket-code">票券码</label>
          <input id="ticket-code" v-model="ticketCode" aria-label="票券码" placeholder="输入已支付订单的票券码" />
          <label for="ticket-showtime">场次编号（选填）</label>
          <input id="ticket-showtime" v-model="ticketShowtime" type="number" aria-label="场次编号" />
          <button class="submit" form-type="submit" :disabled="verifying">核销票券</button>
        </form>
        <text v-if="checkinMessage" class="detail" role="status">{{ checkinMessage }}</text>
      </view>
    </view>
  </view>
</template>

<script>
import { AUTH_SESSION_KEY, requestJson } from '../../api/cinema.js'

export default {
  data() {
    return {
      isCheckin: false,
      username: '',
      password: '',
      error: '',
      submitting: false,
      registering: false,
      next: '',
      verifying: false,
      ticketCode: '',
      ticketShowtime: '',
      checkinMessage: '',
      signedInUser: ''
    }
  },
  onLoad({ mode, next } = {}) {
    this.isCheckin = mode === 'checkin'
    if (!this.isCheckin && typeof next === 'string') {
      try {
        const route = decodeURIComponent(next)
        if (/^\/pages\/(orders\/orders|order\/order)(\?|$)/.test(route)) this.next = route
      } catch {
        this.next = ''
      }
    }
    uni.setNavigationBarTitle({ title: this.isCheckin ? '检票员登录' : '账号登录' })
  },
  methods: {
    goHome() {
      uni.reLaunch({ url: '/pages/index/index' })
    },
    async submit() {
      if (this.submitting) return
      this.error = ''
      const username = this.username.trim()
      const password = this.password
      if (!username || !password) {
        this.error = '请输入用户名和密码。'
        return
      }
      this.submitting = true
      try {
        if (this.isCheckin) {
          const data = 'username=' + encodeURIComponent(username) + '&password=' + encodeURIComponent(password)
          const login = await requestJson('/ticket-admin/api/login', {
            method: 'POST',
            data,
            header: { 'Content-Type': 'application/x-www-form-urlencoded' }
          })
          if (!login?.authenticated || login.username !== username) throw new Error('检票员登录失败。')
          const search = await requestJson('/ticket-admin/api/search?size=1')
          if (!Array.isArray(search?.hits)) throw new Error('无法验证检票会话，请重新登录。')
          this.signedInUser = login.username
        } else {
          if (this.registering) {
            await requestJson('/api/auth/register', { method: 'POST', data: { username, password } })
            this.registering = false
          }
          const login = await requestJson('/api/auth/login', {
            method: 'POST',
            data: { username, password },
            header: { 'Content-Type': 'application/json' }
          })
          if (!login?.accessToken) throw new Error('认证服务未返回登录凭证。')
          const identity = await requestJson('/api/auth/me', {
            header: { Authorization: 'Bearer ' + login.accessToken }
          })
          if (identity?.username !== username) throw new Error('无法确认登录身份。')
          uni.setStorageSync(AUTH_SESSION_KEY, { username, accessToken: login.accessToken })
          this.signedInUser = identity.username
          if (this.next) uni.redirectTo({ url: this.next })
        }
        this.password = ''
      } catch (error) {
        this.error = error.message
      } finally {
        this.submitting = false
      }
    },
    async verifyTicket() {
      if (this.verifying) return
      const ticketCode = this.ticketCode.trim()
      const showtimeId = this.ticketShowtime ? Number(this.ticketShowtime) : null
      this.checkinMessage = ''
      if (!ticketCode || (showtimeId !== null && (!Number.isSafeInteger(showtimeId) || showtimeId <= 0))) {
        this.checkinMessage = '请输入票券码和有效的场次编号。'
        return
      }
      this.verifying = true
      try {
        const result = await requestJson('/ticket-admin/api/checkin', {
          method: 'POST',
          data: { ticketCode, showtimeId }
        })
        if (!result?.status) throw new Error('检票会话已失效，请重新登录。')
        this.checkinMessage = result.checkinNo ? result.message + '（' + result.checkinNo + '）' : result.message
      } catch (error) {
        this.checkinMessage = error.message
      } finally {
        this.verifying = false
      }
    }
  }
}
</script>

<style scoped>
.login-page { min-height: calc(100vh - 44px); background: #f5f6f8; padding: 36px 16px; box-sizing: border-box; color: #202432; }
.login-panel { max-width: 410px; margin: 0 auto; padding: 28px; border: 1px solid #e6eaf0; border-radius: 14px; background: #fff; }
.back { width: fit-content; margin: 0 0 16px; padding: 0; background: transparent; color: #697589; font-size: 13px; line-height: 30px; }
.title { display: block; margin-bottom: 20px; font-size: 24px; font-weight: 700; }
.credentials { display: grid; gap: 8px; }
.credentials input { min-height: 42px; margin-bottom: 8px; padding: 0 12px; border: 1px solid #d8dee6; border-radius: 7px; }
.submit { width: 100%; margin-top: 8px; border-radius: 8px; color: #fff; background: #c42e44; }
.error { display: block; margin-top: 14px; color: #a52637; }
.success { color: #17653d; line-height: 1.7; }
.detail { display: block; }
button::after { border: 0; }
</style>
