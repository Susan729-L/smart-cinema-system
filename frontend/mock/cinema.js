// 所有数据均用于前端演示；后续由真实接口替换。
export const movies = [
  { id: 1, title: '星际归途', genre: '科幻 / 冒险', category: '科幻', duration: 128, price: 39, icon: '🚀', poster: '/static/posters/space.svg', synopsis: '当故乡成为星图上的一个坐标，一场跨越银河的归途就此开始。', tagline: '穿越星海，只为归来。' },
  { id: 2, title: '夏日来信', genre: '剧情 / 青春', category: '青春', duration: 108, price: 35, icon: '✉️', poster: '/static/posters/summer.svg', synopsis: '一封没有寄出的信，将海边小城的夏日与久别重逢的故事连接起来。', tagline: '有些相遇，值得被记住。' },
  { id: 3, title: '森林奇遇', genre: '动画 / 奇幻', category: '动画', duration: 96, price: 29, icon: '🌳', poster: '/static/posters/forest.svg', synopsis: '跟着森林里的微光，小小探险家与新朋友一同寻找被遗忘的秘密。', tagline: '跟随微光，走进奇妙世界。' }
]

function formatTime(minutes) {
  return `${String(Math.floor(minutes / 60) % 24).padStart(2, '0')}:${String(minutes % 60).padStart(2, '0')}`
}

export function getShowtimes(movieId) {
  const movie = movies.find(item => String(item.id) === String(movieId))
  if (!movie) return []
  const tomorrow = new Date()
  tomorrow.setDate(tomorrow.getDate() + 1)
  const date = `${tomorrow.getFullYear()}-${String(tomorrow.getMonth() + 1).padStart(2, '0')}-${String(tomorrow.getDate()).padStart(2, '0')}`
  return [600, 870, 1140].map((minutes, index) => ({
    id: `${movie.id}-${index + 1}`,
    movieId: movie.id,
    movieTitle: movie.title,
    date,
    startTime: formatTime(minutes),
    endTime: formatTime(minutes + movie.duration),
    cinema: '智慧影院示范店',
    hall: `${index + 1}号厅`,
    language: '国语 · 2D',
    price: movie.price + [0, 6, 10][index]
  }))
}

export function getShowtime(showtimeId) {
  return movies.flatMap(movie => getShowtimes(movie.id))
    .find(item => item.id === String(showtimeId)) || null
}

export function getSeats(showtimeId) {
  if (!getShowtime(showtimeId)) return []
  // 每场分别生成座位数据；选中只是本页状态，不代表服务端占座。
  return Array.from({ length: 40 }, (_, index) => ({
    id: `${showtimeId}-seat-${index + 1}`,
    row: Math.floor(index / 8) + 1,
    column: index % 8 + 1,
    status: [2, 3, 18, 27].includes(index) ? 'SOLD'
      : [10, 21].includes(index) ? 'HELD' : 'AVAILABLE'
  }))
}
export function createMockOrder({ showtimeId, seatId }) {
  const showtime = getShowtime(showtimeId)
  if (!showtime) return null

  const seat = getSeats(showtimeId).find(item => item.id === seatId)
  if (!seat || seat.status !== 'AVAILABLE') return null

  const now = Date.now()
  return {
    orderNo: 'DEMO-' + now.toString(36).toUpperCase(),
    amount: showtime.price,
    status: 'PENDING',
    expireAt: new Date(now + 15 * 60 * 1000).toISOString()
  }
}

