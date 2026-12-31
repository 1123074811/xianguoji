<template>
  <main class="finance">
    <header>
      <div><h1>收款与对账</h1><p>按渠道分别统计支付流水，演示交易不计入真实收款。</p></div>
      <div class="tools">
        <button :disabled="busy" @click="load">刷新</button>
        <button class="primary" v-if="data?.mock" :disabled="busy" @click="post('/reconcile')">核对模拟账单</button>
      </div>
    </header>
    <template v-if="data">
      <section v-for="t in data.totals" :key="t.channel" class="summary">
        <h2>{{ names[t.channel] || t.channel }}</h2>
        <div>已收款<strong>{{ money(t.collected) }}</strong></div>
        <div>已退款<strong>{{ money(t.refunded) }}</strong></div>
        <div>净收款<strong>{{ money(t.collected - t.refunded) }}</strong></div>
        <div>待收款<strong>{{ money(t.outstanding) }}</strong></div>
        <div>退款中<strong>{{ money(t.pending_refund) }}</strong></div>
      </section>
      <div v-if="data.bill[0]" class="bill">
        上次模拟对账　{{ time(data.bill[0].checked_at) }}　共核对 {{ data.bill[0].checked_count }} 笔，发现 {{ data.bill[0].differences }} 笔差异
      </div>
      <section v-if="data.exceptions.length" class="issues">
        <h2>待核实记录</h2>
        <div v-for="e in data.exceptions" :key="e.id" class="issue">
          <div>{{ e.reason }} · {{ e.reference_no }}<p>本地 {{ money(e.expected_cents) }}　渠道 {{ money(e.actual_cents) }}</p></div>
          <PopInput title="登记处理结果" message="请先核对原始流水。登记仅关闭这条提示，不会改动账目。" confirm-text="登记" placeholder="请输入核实结果，限 160 字" @confirm="note=>post('/exceptions/'+e.id+'/resolve',{note})">
            <button>登记处理结果</button>
          </PopInput>
        </div>
      </section>
      <section>
        <header>
          <h2>交易流水</h2>
          <select v-model="filter" @change="page=1;load()" :disabled="busy">
            <option v-for="(label,key) in filters" :key="key" :value="key">{{label}}</option>
          </select>
        </header>
        <div class="scroll">
          <table>
            <thead><tr><th>更新时间</th><th>订单与流水号</th><th>渠道</th><th>类型</th><th>金额</th><th>状态</th><th>处理</th></tr></thead>
            <tbody>
              <tr v-for="r in data.rows" :key="r.kind+r.ref">
                <td>{{time(r.updated_at)}}</td>
                <td><router-link :to="'/orders/'+r.order_no">{{ r.order_no }}</router-link><p>{{r.ref}}</p></td>
                <td>{{names[r.channel] || r.channel}}</td>
                <td>{{r.kind === 'PAY' ? '收款' : '退款'}}</td>
                <td>{{money(r.cents)}}</td>
                <td :class="{pending:r.state==='PENDING'}">{{r.state==='PENDING'?'待确认':r.state==='CLOSED'?'已关闭':'已完成'}}</td>
                <td>
                  <Popconfirm v-if="r.state==='PENDING' && r.channel==='OFFLINE' && r.kind==='REFUND'" title="确认线下已退款" :message="'请确认已向顾客退还 '+money(r.cents)+'。此操作仅登记，不会转账。'" placement="left" confirm-text="已退款" @confirm="post('/refund/'+r.ref+'/confirm')">
                    <button :disabled="busy">登记退款</button>
                  </Popconfirm>
                  <router-link v-else :to="'/orders/'+r.order_no">查看订单</router-link>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-if="!data.rows.length" class="empty">暂无符合条件的流水</p>
        <footer>共 {{data.total}} 笔
          <button :disabled="busy || page<=1" @click="page--;load()">上一页</button>{{page}}
          <button :disabled="busy || page*20>=data.total" @click="page++;load()">下一页</button>
        </footer>
      </section>
    </template>
    <p v-else>{{ busy ? '正在查询流水…' : '账目加载失败，请刷新重试' }}</p>
  </main>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { request } from '@/api/request'
import PopInput from '@/components/PopInput.vue'
import Popconfirm from '@/components/Popconfirm.vue'

interface Ledger {
  mock: boolean
  rows: {order_no:string;ref:string;channel:string;state:string;kind:string;cents:number;updated_at:string}[]
  total: number
  totals: {channel:string;collected:number;refunded:number;outstanding:number;pending_refund:number}[]
  bill: {checked_at:string;checked_count:number;differences:number}[]
  exceptions: {id:number;reference_no:string;reason:string;expected_cents?:number;actual_cents?:number}[]
}
const names:Record<string,string> = { MOCK:'模拟支付', LEGACY_MOCK:'历史模拟', SANDBOX:'支付宝沙箱', ZERO:'零元订单', OFFLINE:'线下收款', ALIPAY:'支付宝', WECHAT:'微信支付' }
const filters = { ALL:'全部流水', PENDING:'待确认', REFUND:'退款', OFFLINE:'线下交易', PAID:'已完成', CLOSED:'已关闭' }
const page = ref(1), filter = ref('ALL'), busy = ref(false)
const data = ref<Ledger>()
const money = (value?:number) => value == null ? '—' : '¥' + (value/100).toFixed(2)
const time = (value:string) => value.replace('T',' ').slice(0,19)
const base = '/api/admin/payment'
async function load() {
  busy.value = true
  try {
    data.value = await request<Ledger>({ url:base+'/ledger', params:{page:page.value,filter:filter.value} })
  } catch {
    data.value = undefined
  } finally { busy.value = false }
}
async function post(path:string, body?:{note:string}) {
  if (busy.value) return
  busy.value = true
  try {
    await request({url:base+path, method:'POST', data:body})
    await load()
  } finally { busy.value = false }
}
onMounted(load)
</script>

<style scoped>
.finance { color:#18352e; padding:24px; font-size:14px; font-variant-numeric:tabular-nums; }
header,footer,.tools,.issue { display:flex; align-items:center; justify-content:space-between; gap:14px; flex-wrap:wrap; }
h1 { font-size:26px; font-weight:700; }
h2 { font-size:17px; font-weight:650; }
p { color:#657670; font-size:13px; margin-top:4px; overflow-wrap:anywhere; }
section { margin-top:20px; padding:24px; background:white; border:1px solid #e4e9e6; border-radius:16px; }
.summary { display:grid; grid-template-columns:repeat(auto-fit,minmax(115px,1fr)); gap:16px; align-items:center; color:#5e7169; }
.summary h2,strong { color:#11543f; }
strong { display:block; font-size:20px; margin-top:6px; overflow-wrap:anywhere; }
button,select { padding:9px 14px; border:1px solid #dbe5de; color:#13694e; border-radius:9px; background:white; }
.primary { color:white; background:#106947; }
button:disabled { opacity:.45; }
.scroll { overflow-x:auto; }
table { width:100%; text-align:left; margin:18px 0; white-space:nowrap; }
th,td { padding:14px 12px; border-bottom:1px solid #e8eeeb; }
th { color:#66776f; background:#f6f8f7; }
a { color:#076947; font-weight:600; }
.pending,.issues { color:#865504; }
.issue,.bill { margin-top:16px; }
.issues { background:#fffbf1; }
.empty { text-align:center; padding:32px 0; }
footer { justify-content:flex-end; }
</style>
