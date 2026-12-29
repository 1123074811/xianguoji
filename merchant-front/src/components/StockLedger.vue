<template>
  <dialog ref="panel" class="ledger" @close="seq++">
    <header>
      <div><small>商品管理　/　库存台账</small><h2>{{name}}</h2></div>
      <button @click="panel?.close()">关闭</button>
    </header>
    <p v-if="message" role="status">{{message}}</p>
    <template v-if="data">
      <aside v-if="data.alerts.length">
        <b>效期核查</b>　请按实存批次复核，入库记录不代表剩余库存
        <div v-for="(x,i) in data.alerts" :key="i">{{x.name}} · {{x.batch}}　{{x.expiry}} {{x.days<0?'已过期':x.days===0?'今天到期':'即将到期'}}</div>
      </aside>
      <form @submit.prevent="save">
        <label>商品规格<select v-model="skuId" required>
          <option v-for="s in data.skus" :key="s.id" :value="s.id">{{s.name}} · 可售 {{s.stock}}</option>
        </select></label>
        <label>业务类型<select v-model="kind">
          <option value="receipt">采购验收入库</option><option value="loss">损耗报废</option><option value="count">可售库存盘点</option>
        </select></label>
        <label>{{kind==='count'?'盘后可售件数':'数量（件）'}}<input v-model.number="quantity" type="number" :min="kind==='count'?0:1" max="1000000" required /></label>
        <label>批次{{kind==='receipt'?'（必填）':''}}<input v-model.trim="batch" maxlength="64" :required="kind==='receipt'" /></label>
        <label v-if="kind==='receipt'">有效期至<input v-model="expiry" type="date" required /></label>
        <label>验收单号或调整原因<input v-model.trim="note" required maxlength="160" /></label>
        <button :disabled="loading||!sku">确认登记</button>
      </form>
      <h3>可售库存流水</h3>
      <table><thead><tr><th>时间</th><th>规格</th><th>类型</th><th>变动</th><th>结存</th><th>批次 / 备注</th></tr></thead>
        <tbody><tr v-for="x in data.entries" :key="x.id">
          <td>{{x.stamp}}</td><td>{{x.name}}</td><td>{{labels[x.kind]}}</td>
          <td>{{x.delta>0?'+':''}}{{x.delta}}</td><td>{{x.balance}}</td><td>{{x.batch}} {{x.note}}</td>
        </tr></tbody>
      </table>
      <p v-if="!data.entries.length">暂无流水，当前可售库存作为期初数量</p>
      <button v-if="more" :disabled="loading" @click="load(true)">加载更早记录</button>
    </template>
    <button :disabled="loading" @click="load(false)">刷新</button>
  </dialog>
</template>
<script setup lang="ts">
import {computed,ref} from 'vue'
import {request} from '@/api/request'
type Ledger={
  skus:{id:number;name:string;stock:number}[]
  alerts:{name:string;batch:string;expiry:string;days:number}[]
  entries:{id:number;name:string;kind:string;stamp:string;delta:number;balance:number;batch?:string;note?:string}[]
}
const labels:Record<string,string>={receipt:'验收',loss:'报废',count:'盘点',order:'下单',group:'拼团',replace:'补换',release:'释放'}
const emit=defineEmits(['changed'])
const data=ref<Ledger>(),panel=ref<HTMLDialogElement>(),skuId=ref<number>()
const sku=computed(()=>data.value?.skus.find(s=>s.id===skuId.value))
const kind=ref('receipt'),quantity=ref<number>(),batch=ref(''),expiry=ref(''),note=ref('')
const loading=ref(false),more=ref(false),message=ref(''),name=ref('')
const url='/api/admin/inventory'
let seq=0,productId=0
function reset(){
  quantity.value=undefined
  batch.value=expiry.value=note.value=''
}
function open(id:number,title:string){
  productId=id
  name.value=title
  data.value=skuId.value=undefined
  kind.value='receipt'
  reset()
  panel.value?.showModal()
  load(false)
}
async function load(append:boolean){
  const rev=++seq
  message.value=''
  loading.value=true
  try{
    const before=append?data.value?.entries.slice(-1)[0]?.id:0
    const result=await request<Ledger>({url,params:{productId,before}})
    if(rev!==seq)return
    more.value=result.entries.length===20
    if(append && data.value)data.value.entries.push(...result.entries)
    else{
      data.value=result
      if(!sku.value)skuId.value=result.skus[0]?.id
    }
  }catch{if(rev===seq)message.value='库存加载失败，请刷新重试'}
  finally{if(rev===seq)loading.value=false}
}
async function save(){
  if(loading.value||!sku.value)return
  const rev=seq
  loading.value=true
  try{
    await request({url,method:'POST',data:{kind:kind.value,skuId:skuId.value,quantity:quantity.value,
      expected:sku.value.stock,batch:batch.value,expiry:kind.value==='receipt'?expiry.value:null,
      note:note.value,requestId:Array.from(crypto.getRandomValues(new Uint32Array(4))).join('-')}})
    emit('changed')
    if(rev!==seq)return
    reset()
    await load(false)
    if(!message.value)message.value='登记成功'
  }catch(e:any){
    if(rev===seq)message.value=e.response?.data?.msg||e.msg||'请刷新并核对流水后重试'
  }finally{if(rev===seq)loading.value=false}
}
defineExpose({open})
</script>
<style scoped>
.ledger{width:min(94vw,870px);max-height:88vh;margin:auto;padding:28px;border-radius:22px;color:#163f32;font-size:14px}
.ledger::backdrop{background:#07251e73}
header{display:flex;justify-content:space-between;align-items:center}
h2{font-weight:700;font-size:22px}h3{font-weight:700;margin-top:24px}
small,label{color:#5c716a}
form{display:grid;grid-template-columns:repeat(auto-fit,minmax(165px,1fr));gap:14px;align-items:end;background:#f3f7f4;padding:18px;border-radius:14px;margin-top:18px}
input,select{display:block;width:100%;margin-top:6px;border-radius:8px;border:1px solid #d0ded6;padding:8px;background:white;color:#153629;height:40px}
aside,p{margin:14px 0;padding:12px;border-radius:10px;background:#fff4dd;color:#80530b}
table{width:100%;text-align:left;margin:12px 0}th,td{padding:9px 5px;border-bottom:1px solid #e5eee8;overflow-wrap:anywhere;max-width:200px}
button{padding:8px 12px;color:#176244;font-weight:600}form button{background:#176244;color:white;border-radius:10px;height:40px}button:disabled{opacity:.45}
</style>
