<template>
<view class="report-page"><view class="report-shell"><view class="report-heading"><view><text class="report-title">运营看板</text><text class="report-sub">{{ demo ? '离线演示数据' : '近7日真实订单统计 · 模拟支付与退款' }}</text></view><view class="report-actions"><button @click="loadReport" :disabled="loading">{{ loading?'更新中…':'刷新数据' }}</button><button @click="home">返回首页</button></view></view>
<view v-if="error" class="report-error"><text>{{ error }}</text><button @click="loadReport">重新获取</button></view><view v-else-if="!report" class="report-empty">正在核对统计数据…</view>
<template v-else><view class="range-bar"><text>{{ report.rangeStart.slice(0,10) }} — {{ lastDay }} · 北京时间</text><text>{{ demo?'演示快照':'更新于 '+updated }}</text></view>
<view class="metric-grid"><view class="metric dark"><text class="metric-label">期间创建订单</text><text class="metric-number">{{ report.totals.orders }}<small> 笔</small></text><text class="metric-caption">包含所有订单状态</text></view><view class="metric"><text class="metric-label">模拟收款</text><text class="metric-number">¥{{ money(report.totals.paidAmount) }}</text><text class="metric-caption">按支付发生日期</text></view><view class="metric"><text class="metric-label">模拟退款</text><text class="metric-number">¥{{ money(report.totals.refundedAmount) }}</text><text class="metric-caption">按退款发生日期</text></view><view class="metric"><text class="metric-label">模拟净额</text><text class="metric-number">¥{{ money(report.totals.netAmount) }}</text><text class="metric-caption">期间收款减期间退款</text></view><view class="metric"><text class="metric-label">成功核销</text><text class="metric-number">{{ report.totals.checkedIn }}<small> 张</small></text><text class="metric-caption">按实际核销日期</text></view></view>
<view class="chart-grid"><view class="chart-panel"><view class="panel-top"><text>每日订单</text><text>创建量 / 笔</text></view><view id="orders-chart" class="chart"></view></view><view class="chart-panel"><view class="panel-top"><text>每日模拟收支</text><text>收款与退款 / 元</text></view><view id="money-chart" class="chart"></view></view><view class="chart-panel"><view class="panel-top"><text>订单当前状态</text><text>期间创建的订单</text></view><view id="states-chart" class="chart"></view></view><view class="chart-panel"><view class="panel-top"><text>座位当前状态</text><text>全部已初始化场次座位</text></view><view id="seats-chart" class="chart"></view></view></view>
<view class="report-foot"><text>统计口径：订单按创建日期，收款、退款、核销分别按各自发生日期。模拟净额可能因跨期退款为负。</text><text>{{ demo?'本页当前为离线模拟，不代表实际业务记录。':'数据来自已入库业务记录；款项均为课程模拟，不发生真实转账。' }}</text></view></template></view></view>
</template>
<script>
import { markRaw } from 'vue'
import { requireRole } from '../../api/auth.js'
import { request } from '../../api/request.js'
import { isDemo } from '../../config/backend.js'
import { init,use } from 'echarts/core'
import { BarChart,LineChart,PieChart } from 'echarts/charts'
import { GridComponent,TooltipComponent,LegendComponent } from 'echarts/components'
import { SVGRenderer } from 'echarts/renderers'
use([BarChart,LineChart,PieChart,GridComponent,TooltipComponent,LegendComponent,SVGRenderer])
export default {
 data(){return {report:null,error:'',loading:false,demo:isDemo(),charts:[],ready:false,observer:null}},
 computed:{lastDay(){return this.report.daily.at(-1)?.date||''},updated(){return this.report.generatedAt.replace('T',' ').slice(11,19)}},
 onShow(){this.loadReport()},onReady(){this.ready=true;if(this.report)this.draw()},onUnload(){this.dispose()},
 methods:{
  money(value){return Number(value||0).toLocaleString('zh-CN',{minimumFractionDigits:2,maximumFractionDigits:2})},home(){uni.reLaunch({url:'/pages/index/index'})},
  async loadReport(){if(this.loading)return;this.loading=true;this.error='';this.demo=isDemo();try{if(!this.demo)await requireRole('ADMIN','/pages/dashboard/dashboard');this.report=this.demo?this.sample():await request('/api/admin/statistics?days=7',{auth:true});await this.$nextTick();if(this.ready)this.draw()}catch(e){this.error=e.message}finally{this.loading=false}},
  sample(){const end=new Date();const daily=[3,5,8,4,6,9,7].map((orders,i)=>{const d=new Date(end.getTime()-(6-i)*86400000);return {date:d.toLocaleDateString('sv-SE',{timeZone:'Asia/Shanghai'}),orders,paidAmount:orders*35,refundedAmount:i===4?35:0}});return {rangeStart:daily[0].date+'T00:00',generatedAt:end.toISOString(),daily,totals:{orders:42,paidAmount:1470,refundedAmount:35,netAmount:1435,checkedIn:18},orderStates:{PENDING:3,PAID:35,CANCELLED:3,REFUNDED:1},seatStates:{AVAILABLE:120,HELD:3,SOLD:35}}},
  dispose(){this.observer?.disconnect();this.charts.forEach(c=>c.dispose());this.charts=[]},
  draw(){this.dispose();const r=this.report,labels=r.daily.map(d=>d.date.slice(5));const colors=['#ce2941','#217c65','#be7a1a','#a1aab7'];const axis={axisLine:{lineStyle:{color:'#dbe1eb'}},axisLabel:{color:'#626d80',fontSize:10},axisTick:{show:false}};const base={color:colors,grid:{top:30,left:48,right:18,bottom:30},tooltip:{trigger:'axis',confine:true},xAxis:{...axis,type:'category',data:labels},yAxis:{...axis,type:'value',minInterval:1,splitLine:{lineStyle:{color:'#edf0f4'}}}};
   const options=[['orders-chart',{...base,series:[{name:'订单',type:'bar',data:r.daily.map(d=>d.orders),barMaxWidth:28,itemStyle:{borderRadius:[4,4,0,0]}}]}],['money-chart',{...base,legend:{top:0,right:8,textStyle:{fontSize:10}},series:[{name:'模拟收款',type:'line',smooth:true,data:r.daily.map(d=>Number(d.paidAmount)),symbolSize:5},{name:'模拟退款',type:'bar',data:r.daily.map(d=>Number(d.refundedAmount)),barMaxWidth:15}]}]];
   const pie=(map,names)=>({color:colors,tooltip:{trigger:'item'},legend:{bottom:5,textStyle:{fontSize:11,color:'#626d80'}},series:[{type:'pie',radius:['42%','67%'],center:['50%','45%'],itemStyle:{borderColor:'#fff',borderWidth:3},label:{fontSize:11,color:'#626d80'},data:Object.entries(map).map(([key,value])=>({name:names[key]||key,value}))}]});
   options.push(['states-chart',pie(r.orderStates,{PENDING:'待支付',PAID:'已支付',CANCELLED:'已取消',REFUNDED:'已模拟退款'})],['seats-chart',pie(r.seatStates,{AVAILABLE:'可选',HELD:'暂锁',SOLD:'已售'})]);
   for(const [id,option] of options){const el=document.getElementById(id);if(el){const chart=markRaw(init(el,null,{renderer:'svg'}));chart.setOption(option);this.charts.push(chart)}}
   if(typeof ResizeObserver!=='undefined'){this.observer=markRaw(new ResizeObserver(()=>this.charts.forEach(c=>c.resize())));this.charts.forEach(c=>this.observer.observe(c.getDom()))}
  }
 }
}
</script>
<style scoped>

.report-page { min-height: calc(100vh - 44px); box-sizing: border-box; padding: 36px 24px; background: #f5f6f8; color: #202432; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', 'Microsoft YaHei', sans-serif; }
.report-shell { max-width: 1080px; margin: auto; }
.report-heading, .legend-row { display: flex; align-items: center; gap: 12px; }
.report-heading { justify-content: space-between; margin-bottom: 24px; }
.report-title, .report-sub, .panel-top, .metric-label, .metric-number { display: block; }
.report-title { font-size: 28px; font-weight: 700; }
.report-sub, .metric-label { margin-top: 7px; font-size: 13px; color: #626d80; line-height: 1.5; }
.report-actions button { flex-shrink: 0; margin: 0; padding: 0 12px; background: #fce8ec; color: #ac2237; font-size: 13px; line-height: 40px; border-radius: 8px; }
.report-actions button::after { border: 0; }
.metric-grid, .chart-grid { display: grid; gap: 16px; }
.metric-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); margin-bottom: 16px; }
.chart-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
.metric, .chart-panel { min-width: 0; padding: 18px; background: #fff; border: 1px solid #e2e6ed; border-radius: 14px; }
.metric-number { margin-top: 8px; color: #ac2237; font-size: 29px; font-weight: 750; font-variant-numeric: tabular-nums; }
.unit { color: #626d80; font-size: 14px; font-weight: 500; }
.panel-top { font-size: 17px; font-weight: 700; }
.chart { width: 100%; height: 225px; }
.occupancy-panel { grid-column: 1 / -1; }
.occupancy-layout { display: grid; grid-template-columns: 220px minmax(0, 230px); gap: 10px; align-items: center; }
.occupancy { height: 185px; }
.legend { display: grid; gap: 14px; }
.legend-row { font-size: 14px; }
.dot { display: inline-block; width: 9px; height: 9px; border-radius: 50%; }
.legend-count { margin-left: auto; color: #626d80; }
@media (max-width: 620px) {
  .report-page { padding: 24px 14px; }
  .metric-grid, .chart-grid { gap: 10px; }
  .chart-grid { grid-template-columns: minmax(0, 1fr); }
  .metric { padding: 10px; }
  .metric-label { font-size: 12px; }
  .metric-number { font-size: clamp(16px, 5vw, 23px); }
  .occupancy-layout { grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); }
  .legend-row { gap: 6px; }
}

.report-title { margin: 0 0 8px; }
.report-actions { display: flex; gap: 8px; }
.report-actions button { margin: 0; }
.metric-number small { color: #626d80; font-size: 14px; font-weight: 500; }
.metric-caption { display: block; font-size: 12px; color: #626d80; margin-top: 7px; }
.range-bar { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 8px; margin-bottom: 16px; color: #626d80; font-size: 12px; }
.panel-top { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.panel-top text + text { font-size: 11px; font-weight: 400; color: #626d80; }
.report-foot { margin-top: 24px; font-size: 12px; color: #626d80; line-height: 1.7; }
.report-foot text { display: block; }
.report-empty,.report-error { padding: 48px 20px; text-align: center; color: #626d80; }
.report-error { color: #ac2237; }
.report-error button { margin-top: 18px; font-size: 13px; background: #fce8ec; color: #ac2237; }
</style>
