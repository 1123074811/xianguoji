<template>
  <details class="loyalty" @toggle="toggle">
    <summary>会员等级与积分商城</summary>
    <p v-if="error">配置加载失败，请收起后重试。</p>
    <div v-else-if="rules">
      <h3>会员权益</h3>
      <form @submit.prevent="save('levels',rules.levels)">
        <div class="row" v-for="row in rules.levels" :key="row.id">
          <label>等级名称<input required maxlength="20" v-model="row.name"></label>
          <label>最低成长值<input required type="number" min="0" v-model.number="row.threshold" :disabled="row.id===1"></label>
          <label class="grow">权益说明<input required maxlength="100" v-model="row.benefit"></label>
        </div>
        <button :disabled="saving">保存会员等级</button>
      </form>
      <h3>积分兑换券</h3>
      <p>按券单独保存。可兑换数留空表示不限量，兑换后 30 天内有效。</p>
      <form v-for="item in rules.gifts" :key="item.id" @submit.prevent="save('gift',item)" class="row reward">
        <label class="grow">券名称<input required maxlength="50" v-model="item.name"></label>
        <label>所需积分<input required type="number" min="1" v-model.number="item.cost"></label>
        <label>抵扣金额（元）<input required type="number" min="1" v-model.number="item.amount"></label>
        <label>满额门槛（元）<input required type="number" min="0" v-model.number="item.minimum"></label>
        <label>最低成长值<input required type="number" min="0" v-model.number="item.threshold"></label>
        <label>可兑换数<input type="number" min="0" placeholder="不限" v-model.number="item.stock"></label>
        <select v-model="item.enabled"><option :value="1">上架</option><option :value="0">下架</option></select>
        <button :disabled="saving">保存券</button>
      </form>
      <button v-if="!rules.gifts.some(g=>!g.id)" class="add" @click="add">＋ 新增兑换券</button>
    </div>
  </details>
</template>
<script setup lang="ts">
import {ref} from 'vue'
import {request} from '@/api/request'
import {toast} from '@/utils/toast'
type Level={id:number;threshold:number;name:string;benefit:string}
type Gift={id:number;threshold:number;name:string;cost:number;minimum:number;amount:number;enabled:number;stock:number|''|null;revision:number}
type Rules={levels:Level[];gifts:Gift[]}
const rules=ref<Rules>(),error=ref(false),saving=ref(false)
const url='/api/admin/loyalty'
function add(){rules.value?.gifts.push({id:0,name:'',threshold:0,cost:1,amount:1,minimum:0,stock:0,enabled:0,revision:0})}
async function toggle(event:Event){
 if(!(event.target as HTMLDetailsElement).open)return
 error.value=false
 try{rules.value=await request<Rules>({url})}catch{error.value=true}
}
async function save(kind:string,model:Level[]|Gift){
 if(saving.value)return
 saving.value=true
 try{
  const data=Array.isArray(model)? model : {...model,stock:model.stock===''?null:model.stock}
  await request({url:url+'/'+kind,method:'POST',data})
  const updated=await request<Rules>({url})
  if(!Array.isArray(model))Object.assign(model,updated.gifts.find(g=>g.id===model.id)||updated.gifts[updated.gifts.length-1])
  toast.success('已保存')
 }finally{saving.value=false}
}
</script>
<style scoped>
.loyalty{background:white;border-radius:16px;padding:20px 24px;margin-bottom:24px;color:#214437}
summary,h3{cursor:pointer;font-size:16px;font-weight:700}
h3{margin:22px 0 10px}
.row{display:flex;gap:12px;align-items:end;margin:12px 0;flex-wrap:wrap}
label,p{font-size:13px;color:#566a63}
label{width:150px}
.reward label{width:108px}
.reward .grow{min-width:155px}
input,select{display:block;border:1px solid #d9e3de;border-radius:8px;padding:8px;margin-top:5px;color:#213932}
input{width:100%}
button{background:#00654b;color:white;border-radius:8px;padding:9px 16px;font-size:14px}
.add{background:#e4f3ec;color:#00654b}
</style>
