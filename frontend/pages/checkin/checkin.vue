<template>
  <view class="form-page">
    <view class="form-panel">
      <text class="title">检票管理</text>
      <template v-if="!checker">
        <text class="note">请使用检票员账号登录</text>
        <form @submit="signIn">
          <text class="label">检票员账号</text>
          <input v-model="username" class="field" maxlength="32" />
          <text class="label">密码</text>
          <input v-model="password" class="field" :password="true" maxlength="64" />
          <button class="action" form-type="submit" :loading="busy" :disabled="busy">登录检票端</button>
        </form>
      </template>
      <template v-else>
        <text class="note">当前检票员 {{ checker.username }}</text>
        <form @submit="checkTicket">
          <text class="label">票券码</text>
          <input v-model="ticketCode" class="field" maxlength="200" placeholder="输入票券码" />
          <text class="label">当前场次（可选）</text><input v-model="showtimeId" class="field" placeholder="输入场次编号以校验场次一致性" maxlength="18"/>
          <text class="note">开场前30分钟至开场后15分钟可检票，均按北京时间。</text>
          <button class="action" form-type="submit" :loading="busy" :disabled="busy">核销票券</button>
        </form>
      </template>
      <text v-if="error" class="error">{{ error }}</text>
      <view v-if="result" class="result" :class="result.status === 'SUCCESS' ? 'success' : 'failed'">
        <text>{{ resultText }}</text>
        <text v-if="result.checkinNo" class="note">核销单号 {{ result.checkinNo }}</text>
      </view>
      <button class="secondary" @click="goHome">返回首页</button>
    </view>
  </view>
</template>
<script>
import { request } from '../../api/request.js'

export default {
  data() {
    return { username: '', password: '', ticketCode: '', showtimeId: '', checker: null, busy: false, error: '', result: null }
  },
  computed: {
    resultText() {
      return {
        SUCCESS: '检票成功',
        ALREADY_CHECKED_IN: '这张票已核销',
        ORDER_NOT_PAID: '订单尚未支付',
        WRONG_SHOWTIME: '票券与场次不匹配',
        INVALID_TICKET: '票券不存在',
        CHECKIN_TOO_EARLY:'还未到检票时间，请在开场前30分钟内检票', CHECKIN_TOO_LATE:'已超过开场后15分钟的检票时限', TICKET_VOIDED:'票券已作废，请查询订单退款记录', SHOWTIME_NOT_CHECKINABLE:'场次正在取消、已取消或已结束，不能检票', SHOWTIME_NOT_FOUND:'场次不存在'
      }[this.result?.status] || this.result?.message || '检票结果异常，请联系成员5'
    }
  },
  onHide() {
    this.password = ''
  },
  methods: {
    async signIn() {
      if (this.busy) return
      this.error = ''
      if (!this.username || !this.password) {
        this.error = '请输入检票员账号和密码'
        return
      }
      this.busy = true
      try {
        const data = await request('/ticket-admin/api/login', {
          method: 'POST', form: true, shiro: true,
          data: { username: this.username, password: this.password }
        })
        if (!data.authenticated) throw new Error('检票登录失败，请确认账号及权限')
        this.checker = data
        this.password = ''
      } catch (error) {
        this.error = error.message
      } finally {
        this.busy = false
      }
    },
    async checkTicket() {
      if (this.busy) return
      this.error = ''
      this.result = null
      if (!this.ticketCode.trim()) {
        this.error = '请输入票券码'
        return
      }
      if(this.showtimeId.trim() && !/^[1-9][0-9]{0,17}$/.test(this.showtimeId.trim())) {this.error='请输入有效的场次编号';return}
      this.busy = true
      try {
        this.result = await request('/ticket-admin/api/checkin', {
          method: 'POST', shiro: true, data: { ticketCode: this.ticketCode.trim(), ...(this.showtimeId.trim() ? { showtimeId: this.showtimeId.trim() } : {}) }
        })
      } catch (error) {
        this.error = error.message
        if (error.status === 401) this.checker = null
      } finally {
        this.busy = false
      }
    },
    goHome() {
      uni.reLaunch({ url: '/pages/index/index' })
    }
  }
}
</script>
<style scoped>
.form-page { min-height: calc(100vh - 44px); padding: 32px 16px; box-sizing: border-box; background: #f5f6f8; color: #202432; font-family: 'Microsoft YaHei', sans-serif; }
.form-panel { max-width: 480px; margin: 0 auto; padding: 26px; background: #fff; border: 1px solid #e2e6ed; border-radius: 16px; box-sizing: border-box; }
.title { display: block; margin-bottom: 20px; font-size: 24px; font-weight: 700; }
.label { display: block; font-size: 14px; margin: 16px 0 8px; }
.field { box-sizing: border-box; height: 44px; width: 100%; padding: 0 12px; border: 1px solid #bfc7d3; border-radius: 8px; font-size: 15px; }
.action, .secondary { margin: 18px 0 0; width: 100%; border-radius: 8px; font-size: 15px; line-height: 44px; }
.action { background: #ce2941; color: #fff; }
.secondary { background: #f3f5f8; color: #42506a; }
.action::after, .secondary::after { border: 0; }
.error { display: block; margin-top: 14px; color: #ac2237; font-size: 14px; line-height: 1.7; overflow-wrap: anywhere; }
.note { display: block; color: #626d80; font-size: 13px; line-height: 1.7; }
.result { padding: 16px; margin-top: 20px; border: 1px solid #d9dfe7; border-radius: 10px; }
.result.success { color: #16745a; background: #eef9f5; }
.result.failed { color: #ac2237; background: #fff4f6; }
</style>
