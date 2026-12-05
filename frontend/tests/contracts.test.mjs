import test from 'node:test'
import assert from 'node:assert/strict'
import { build } from 'esbuild'
import vm from 'node:vm'
import path from 'node:path'

async function load(entry,handler) {
 const result=await build({entryPoints:[path.resolve(entry)],bundle:true,write:false,platform:'node',format:'cjs',logLevel:'silent'})
 const storage=new Map([['cinema.auth.session',{accessToken:'unit-test-only',user:{id:7,roles:['USER']}}]])
 const uni={getStorageSync:key=>storage.get(key),setStorageSync:(k,v)=>storage.set(k,v),removeStorageSync:k=>storage.delete(k),navigateTo:()=>{},showToast:()=>{},request:options=>{const [statusCode,data]=handler(options.url,options);options.success({statusCode,data,header:{}})}}
 const module={exports:{}};vm.runInNewContext(result.outputFiles[0].text,{module,exports:module.exports,uni,console,Date,Map,Promise,setTimeout})
 return module.exports
}
const historical=status=>({orderNo:'O-'+status,status,showtimeId:10,seatId:101,seatCode:'1-1',amount:'35.00',ticketCode:'historical-only'})
test('refunded order remains readable when public showtime is no longer available',async()=>{
 const api=await load('api/orders.js',url=>url.startsWith('/api/orders/')?[200,historical('REFUNDED')]:[404,{message:'not selling'}])
 const order=await api.findOrder('O-REFUNDED');assert.equal(order.status,'REFUNDED');assert.equal(order.amount,35);assert.equal(api.orderStatusLabel(order),'已模拟退款')
})
test('mixed paid and refunded history does not reject the complete list',async()=>{
 const api=await load('api/orders.js',url=>url.startsWith('/api/orders?')?[200,[historical('PAID'),historical('REFUNDED')]]:[404,{}])
 const orders=await api.listOrders();assert.equal(orders.length,2);assert.equal(orders[1].status,'REFUNDED')
})
test('unknown occupancy stays unavailable instead of becoming an available seat',async()=>{
 const api=await load('api/cinema.js',url=>url.endsWith('/showtimes/10')?[200,{id:10,hallId:3}]:url.includes('/halls/')?[200,[{seatId:101,row:1,number:1},{seatId:102,row:1,number:2}]]:[200,[{seatId:101,status:'SOLD'}]])
 const seats=await api.getSeats(10);assert.equal(seats[0].status,'SOLD');assert.equal(seats[1].status,'UNKNOWN')
})
test('time without offset is interpreted as Shanghai local time',async()=>{
 const api=await load('api/orders.js',()=>[404,{}]);assert.equal(api.expiryTime('2026-12-04T17:00:00'),Date.parse('2026-12-04T17:00:00+08:00'))
})
test('live movie query failure never silently changes to offline movie data',async()=>{
 const api=await load('api/cinema.js',()=>[503,{message:'temporarily unavailable'}]);await assert.rejects(api.getMovies(),/temporarily unavailable/)
})
