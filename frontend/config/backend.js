// live 为接口联调，demo 为本地演示。首页可切换，两个模式不会自动互相回退。
export function isDemo() {
  return uni.getStorageSync('cinema.frontend.mode') === 'demo'
}

export function setDemo(enabled) {
  uni.setStorageSync('cinema.frontend.mode', enabled ? 'demo' : 'live')
}
