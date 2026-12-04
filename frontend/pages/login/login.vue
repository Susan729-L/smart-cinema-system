<template>
  <view class="form-page">
    <view class="form-panel">
      <text class="title">{{ registering ? '注册观众账号' : '登录智慧影院' }}</text>
      <form @submit="submit">
        <text class="label">用户名</text>
        <input v-model="username" class="field" maxlength="32" placeholder="3–32 位字母、数字或下划线" />
        <text class="label">密码</text>
        <input v-model="password" class="field" :password="true" maxlength="64" placeholder="8–64 位密码" />
        <text v-if="error" class="error">{{ error }}</text>
        <text v-if="message" class="note">{{ message }}</text>
        <button form-type="submit" class="action" :loading="busy" :disabled="busy">
          {{ registering ? '创建账号' : '登录' }}
        </button>
      </form>
      <button class="secondary" :disabled="busy" @click="toggleForm">
        {{ registering ? '已有账号，去登录' : '注册普通观众账号' }}
      </button>
      <button class="secondary" @click="goHome">返回首页</button>
    </view>
  </view>
</template>

<script>
import { login, register } from '../../api/auth.js'

export default {
  data() {
    return { username: '', password: '', registering: false, busy: false, error: '', message: '', next: '' }
  },
  onLoad(options = {}) {
    const allowed = ['/pages/index/index', '/pages/orders/orders', '/pages/dashboard/dashboard', '/pages/order/order']
    this.next = '/pages/index/index'
    if (typeof options.next !== 'string') return
    try {
      const next = decodeURIComponent(options.next)
      if (allowed.includes(next.split('?')[0])) this.next = next
    } catch {
      // Keep the home page as the fallback for invalid navigation values.
    }
  },
  onHide() {
    this.password = ''
  },
  methods: {
    toggleForm() {
      this.registering = !this.registering
      this.error = ''
      this.message = ''
      this.password = ''
    },
    async submit() {
      if (this.busy) return
      this.error = ''
      this.message = ''
      if (!/^[A-Za-z0-9_]{3,32}$/.test(this.username)) {
        this.error = '用户名需为 3–32 位字母、数字或下划线'
        return
      }
      if (this.password.length < 8 || this.password.length > 64 || new TextEncoder().encode(this.password).length > 72) {
        this.error = '密码需为 8–64 位，UTF-8 编码不能超过 72 字节'
        return
      }
      this.busy = true
      try {
        if (this.registering) {
          await register(this.username, this.password)
          this.registering = false
          this.password = ''
          this.message = '注册成功，请登录'
        } else {
          await login(this.username, this.password)
          uni.redirectTo({ url: this.next })
        }
      } catch (error) {
        this.error = error.message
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
