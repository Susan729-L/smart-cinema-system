import * as demo from '../mock/cinema.js'
import { isDemo } from '../config/backend.js'
import { request } from './request.js'
import catalog from '../data/catalog.json'

function normalizeId(value) {
  if (value == null || (typeof value === 'number' && !Number.isSafeInteger(value))) {
    throw new Error('后端 ID 缺失或超出整数精度，请以十进制字符串返回 ID')
  }
  return String(value)
}

function normalizeMovie(movie) {
  const poster = movie.posterUrl || ''
  const details = catalog.find(item => item.title === movie.title) || {}
  return {
    ...movie,
    id: normalizeId(movie.id),
    poster: /^(https?:\/\/|\/(?!\/))/.test(poster) ? poster : '/static/logo.png',
    synopsis: movie.description || '',
    category: movie.genre?.split(/[/、,，]/)[0].trim() || '其他',
    tagline: details.tagline || '',
    year: details.year || '',
    price: null
  }
}

export async function getMovies() {
  if (isDemo()) return demo.movies
  const movies = await request('/api/movies')
  if (!Array.isArray(movies)) throw new Error('电影列表格式不匹配，请稍后重试或联系管理员')
  return movies.map(normalizeMovie)
}

export async function getMovie(id) {
  if (isDemo()) return demo.movies.find(movie => normalizeId(movie.id) === String(id)) || null
  return normalizeMovie(await request('/api/movies/' + encodeURIComponent(id)))
}

async function normalizeShowtimes(rows) {
  const [cinemas, halls] = await Promise.all([
    request('/api/cinemas'), request('/api/halls')
  ])
  return rows.map(item => ({
    ...item,
    id: normalizeId(item.id),
    movieId: normalizeId(item.movieId),
    hallId: normalizeId(item.hallId),
    date: item.startTime.slice(0, 10),
    startTime: item.startTime.slice(11, 16),
    endTime: item.endTime.slice(11, 16),
    price: Number(item.price),
    cinema: cinemas.find(cinema => String(cinema.id) === String(item.cinemaId))?.name || '影院信息待补充',
    hall: halls.find(hall => String(hall.id) === String(item.hallId))?.name || '影厅信息待补充',
    language: ''
  }))
}

export async function getShowtimes(movieId) {
  if (isDemo()) return demo.getShowtimes(movieId)
  const rows = await request('/api/showtimes?movieId=' + encodeURIComponent(movieId))
  if (!Array.isArray(rows)) throw new Error('场次列表格式不匹配，请稍后重试或联系管理员')
  return normalizeShowtimes(rows)
}

export async function getShowtime(id) {
  if (isDemo()) return demo.getShowtime(id)
  const item = await request('/api/showtimes/' + encodeURIComponent(id))
  const [showtime] = await normalizeShowtimes([item])
  const movie = await getMovie(item.movieId)
  return { ...showtime, movieTitle: movie.title }
}

// 订单详情只需物理布局，不依赖允许副本延迟的座位可售状态。
export async function getSeatLayout(id) {
  if (isDemo()) return demo.getSeats(id)
  const showtime = await request('/api/showtimes/' + encodeURIComponent(id))
  const layout = await request('/api/halls/' + encodeURIComponent(showtime.hallId) + '/seats')
  if (!Array.isArray(layout)) throw new Error('影厅座位数据格式不匹配，请稍后重试或联系管理员')
  return layout.map(seat => ({ id: normalizeId(seat.seatId), row: seat.row, column: seat.number }))
}

export async function getSeats(id) {
  if (isDemo()) return demo.getSeats(id)
  const showtime = await request('/api/showtimes/' + encodeURIComponent(id))
  const [layout, occupancy] = await Promise.all([
    request('/api/halls/' + encodeURIComponent(showtime.hallId) + '/seats'),
    request('/api/showtimes/' + encodeURIComponent(id) + '/seats')
  ])
  if (!Array.isArray(layout) || !Array.isArray(occupancy)) {
    throw new Error('座位数据格式不匹配，请稍后重试或联系管理员')
  }
  const states = new Map(occupancy.filter(seat => seat.seatId != null)
    .map(seat => [normalizeId(seat.seatId), seat.status]))
  return layout.map(seat => ({
    id: normalizeId(seat.seatId),
    row: seat.row,
    column: seat.number,
    status: ['AVAILABLE', 'HELD', 'SOLD'].includes(states.get(normalizeId(seat.seatId)))
      ? states.get(normalizeId(seat.seatId)) : 'UNKNOWN'
  }))
}
