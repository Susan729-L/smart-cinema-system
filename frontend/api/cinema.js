export const AUTH_SESSION_KEY = 'cinema-auth-session'

export function requestJson(url, { method = 'GET', data, header } = {}) {
  return new Promise((resolve, reject) => {
    uni.request({
      url,
      method,
      data,
      header,
      timeout: 10000,
      withCredentials: true,
      success({ statusCode, data: response }) {
        if (statusCode >= 200 && statusCode < 300) {
          resolve(response)
        } else {
          const error = new Error(response?.message || ('请求失败（HTTP ' + statusCode + '）'))
          error.status = statusCode
          reject(error)
        }
      },
      fail() {
        reject(new Error('无法连接影院服务，请稍后重试。'))
      }
    })
  })
}

export async function requestOrder(path, options = {}) {
  const session = uni.getStorageSync(AUTH_SESSION_KEY)
  if (!session?.accessToken) {
    const error = new Error('请先登录购票账号。')
    error.status = 401
    throw error
  }
  try {
    return await requestJson(path, {
      ...options,
      header: { ...options.header, Authorization: 'Bearer ' + session.accessToken }
    })
  } catch (error) {
    if (error.status === 401) uni.removeStorageSync(AUTH_SESSION_KEY)
    throw error
  }
}

export function goToLogin(next) {
  uni.redirectTo({ url: '/pages/login/login?next=' + encodeURIComponent(next) })
}

export async function getShowtime(id) {
  const session = await requestJson('/api/showtimes/' + encodeURIComponent(id))
  const [movie, cinemas, halls] = await Promise.all([
    requestJson('/api/movies/' + session.movieId),
    requestJson('/api/cinemas'),
    requestJson('/api/halls')
  ])
  return {
    ...session,
    movieTitle: movie.title,
    poster: movie.posterUrl,
    cinema: cinemas.find(cinema => cinema.id === session.cinemaId)?.name || '影院 #' + session.cinemaId,
    hall: halls.find(hall => hall.id === session.hallId)?.name || '影厅 #' + session.hallId,
    date: session.startTime.slice(0, 10),
    startTime: session.startTime.slice(11, 16),
    endTime: session.endTime.slice(11, 16),
    price: Number(session.price)
  }
}

export async function getSeats(showtimeId) {
  const seats = await requestJson('/api/showtimes/' + encodeURIComponent(showtimeId) + '/seats')
  return seats.map(seat => ({ ...seat, id: String(seat.seatId), column: seat.number }))
}

export function orderStatusLabel(order) {
  return { PENDING: '待支付', PAID: '已支付', CANCELLED: '已取消' }[order.status] || order.status
}
