<template>
  <div class="flex justify-center gap-5 mt-2 text-sm text-slate-500">
    <button v-for="(_body,key) in topics" :key="key" @click="current=key;dialog?.showModal()">{{key}}</button>
  </div>
  <dialog ref="dialog" class="rounded-2xl shadow-lg p-7 max-w-md m-auto text-left">
    <h2 class="font-bold mb-3">{{current}}</h2>
    <p class="text-sm leading-7 text-slate-600">{{topics[current]}}</p>
    <a v-if="current==='系统反馈' && phone" class="text-primary" :href="'tel:'+phone">拨打门店电话 {{phone}}</a>
    <button class="block mt-5 text-primary font-bold" @click="dialog?.close()">关闭</button>
  </dialog>
</template>
<script setup lang="ts">
import {ref,watch} from 'vue'
import {request} from '@/api/request'
const topics={
 隐私政策:'工作台使用员工账号和登录记录识别操作人。勾选记住我后，本机关闭浏览器后仍可能保留登录状态。共用设备请勿勾选，用完请退出。资料纠正或账号停用请联系门店管理员。',
 服务条款:'工作台仅供本店授权人员处理订单、配送、客服和门店经营。请按岗位权限操作，核实商品、交易与售后记录，不得将顾客资料用于履约之外的用途。',
 系统反馈:'登录后可在帮助中心提交反馈。如无法登录，请联系门店管理员并提供发生时间、页面和问题描述，请勿发送密码、验证码或顾客资料。'
}
const current=ref<keyof typeof topics>('隐私政策')
const dialog=ref<HTMLDialogElement>()
const phone=ref('')
watch(current,async key=>{
 if(key==='系统反馈'&&!phone.value){
  try{const shop=await request<{supportPhone?:string;phone?:string}>({url:'/api/pub/shop/info'});phone.value=shop.supportPhone||shop.phone||''}catch{}
 }
})
</script>
