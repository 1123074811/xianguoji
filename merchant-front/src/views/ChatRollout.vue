<template>
  <div class="fixed inset-0 z-50 bg-black/30 flex items-center justify-center" @click.self="$emit('close')">
    <section class="bg-white rounded-xl p-6 w-[800px] max-w-full max-h-[90vh] overflow-auto text-sm" role="dialog" aria-label="模型与灰度">
      <header class="flex justify-between items-center mb-4">
        <h2 class="font-bold text-lg">模型与灰度</h2>
        <div class="flex gap-4 text-green-800"><button @click="refresh">刷新</button><button @click="$emit('close')">关闭</button></div>
      </header>
      <template v-if="report">
        <div class="bg-green-50 rounded-lg p-4 flex items-center justify-between">
          <div><strong class="text-green-900">当前使用{{ modes[report.policy.mode] }}</strong> · 版本 {{ report.policy.revision }}
            <p class="text-xs text-slate-600 mt-1">{{ report.planner?'本地工具规划 + 语义检索':'本地意图识别' }} · 已发布知识 {{ report.published }} 条 · 申请须买家确认</p>
          </div>
          <button v-if="report.editable && report.policy.mode!=='RULES'" @click="save(true)" :disabled="saving" class="rounded-lg bg-white border px-3 py-2">回退到规则</button>
        </div>
        <form v-if="report.editable" class="my-4" @submit.prevent="save(false)">
          <div class="flex gap-3 items-end">
            <label>接待方式<select v-model="draft.mode" aria-label="接待方式">
              <option v-for="(label,key) in modes" :value="key" :key="key" :disabled="key==='MODEL' && !report.configured">{{ label }}</option>
            </select></label>
            <template v-if="draft.mode==='MODEL'">
              <label class="flex-1">内部买家 ID<input v-model.trim="draft.testers" placeholder="多个 ID 用英文逗号分隔" maxlength="950" /></label>
              <label class="w-32">额外放量 (%)<input v-model.number="draft.percentage" type="number" min="0" max="100" required /></label>
            </template>
            <button :disabled="saving" class="bg-green-800 text-white rounded-lg px-4 py-2">应用配置</button>
          </div>
          <p class="text-xs text-slate-500 mt-2">{{ draft.mode==='MODEL'?'0% 仅限名单内账号，其他账号按固定分组放量。':draft.mode==='HUMAN'?'新咨询直接进入人工队列。':'规则与知识库继续工作，人工队列保持不变。' }}</p>
        </form>
        <h3 class="font-semibold mt-5">今日模型任务 <span class="font-normal text-xs text-slate-500 ml-2">每日上限 {{ report.dailyLimit }} 次 · 每人每分钟 {{ report.minuteLimit }} 次</span></h3>
        <div class="grid grid-cols-4 md:grid-cols-7 gap-2 my-3">
          <div v-for="(label,k) in metric" :key="k" class="bg-slate-50 rounded-lg p-3">
            <p class="text-xs text-slate-500">{{ label }}</p>
            <strong class="text-xl" :class="k==='errors' && report.today.errors?'text-red-700':''">{{ report.today[k] }}</strong>
          </div>
        </div>
        <p class="text-slate-500 text-xs">平均推理耗时 {{ report.today.latency==null?'暂无数据':report.today.latency+' ms' }} · 本地计算成本暂无数据 · 不包含规则直接回答与复用规划</p>
        <h3 class="font-semibold mt-5">最近任务</h3>
        <table class="w-full text-left mt-2 text-xs">
          <thead><tr><th>时间</th><th>消息 ID</th><th>结果</th><th>意图</th><th>模型版本</th><th>耗时</th></tr></thead>
          <tbody><tr v-for="row in report.latest" :key="row.traceId">
            <td>{{ row.time }}</td><td>{{ row.traceId }}</td><td>{{ outcomes[row.outcome]||row.outcome }}</td>
            <td>{{ row.intent||'—' }}</td><td>{{ row.model||'—' }}</td><td>{{ row.elapsed==null?'—':row.elapsed+' ms' }}</td>
          </tr></tbody>
        </table>
        <p v-if="!report.latest.length" class="py-3 text-slate-500">暂无模型任务</p>
        <h3 class="font-semibold mt-4">最近工具记录</h3>
        <table v-if="report.tools?.length" class="text-left text-xs w-full mt-2">
          <thead><tr><th>时间</th><th>消息 ID</th><th>工具</th><th>结果</th></tr></thead>
          <tbody><tr v-for="row in report.tools" :key="row.traceId+'-'+row.tool" class="border-b">
            <td class="py-2">{{ row.time }}</td><td>{{ row.traceId }}</td>
            <td>{{ labels[row.tool] || row.tool }}</td><td>{{ labels[row.outcome] || row.outcome }}</td>
          </tr></tbody>
        </table>
        <p v-else class="text-xs text-slate-500 py-3">暂无工具记录</p>
        <details class="mt-4" v-if="report.history.length"><summary class="cursor-pointer">配置记录</summary>
          <p v-for="item in report.history" :key="item.revision" class="mt-2 text-xs">版本 {{ item.revision }} · {{ item.time }} · {{ item.operatorId===0?'本机部署':'店主 #'+item.operatorId }} · {{ modes[item.mode] }} · {{ item.percentage }}%</p>
        </details>
      </template>
      <p v-else>{{ failed?'无法获取配置，请刷新重试':'正在读取配置…' }}</p>
    </section>
  </div>
</template>
<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { adminChatApi as api } from '@/api/modules/chat'
import { toast } from '@/utils/toast'
import type { Policy, RolloutReport } from '@/api/types/chat'
defineEmits(['close'])
const labels:Record<string,string>={
  ORDER:'订单',COUPON:'优惠券',MEMBER:'会员积分',HOURS:'营业时间',DELIVERY:'配送费',PICKUP:'自提点',
  REFUND:'退款进度',INVOICE:'发票',PICKUP_CHANGE:'自提改约',PARTIAL:'部分退款',faq:'知识库',sku:'商品',
  alerts:'降价与到货提醒',tickets:'服务工单',order:'订单',orders:'订单列表',coupons:'优惠券',requestStaff:'申请人工',REPLIED:'已回答',GUIDED:'已引导',CONFIRM:'已发确认卡',SUBMITTED:'已提交申请'
}
const modes={RULES:'本地规则',MODEL:'模型辅助',HUMAN:'纯人工'}
const metric={calls:'任务尝试',matched:'命中',reused:'复用规划',fallback:'降级',errors:'异常',pending:'处理中',suppressed:'已拦截'}
const outcomes:Record<string,string>={MATCH:'命中',REUSED:'复用规划',FALLBACK:'规则兜底',UNCERTAIN:'需要澄清',TIMEOUT:'超时',INVALID:'格式异常',UNAVAILABLE:'不可用',RESTRICTED:'本地处理',LIMIT:'达到上限',STALE:'会话变化',ROLLBACK:'配置变化',RUNNING:'推理中',PENDING:'等待处理',EXPIRED:'已过期'}
const report=ref<RolloutReport>()
const draft=ref<Policy>({mode:'RULES',revision:0,percentage:0,testers:''})
const saving=ref(false)
const failed=ref(false)
async function refresh(){
  try {
    report.value=await api.rollout()
    draft.value={...report.value.policy}
  } catch { failed.value=true; toast.error('读取失败，请重试') }
}
async function save(rollback:boolean){
  if(saving.value) return
  saving.value=true
  try {
    const policy={...draft.value}
    if(rollback) policy.mode='RULES'
    if(policy.mode!=='MODEL'){policy.percentage=0;policy.testers=''}
    await api.configure(policy)
    toast.success('配置已生效')
    await refresh()
  } catch { toast.error('应用失败，请刷新核对版本及名单') }
  finally {saving.value=false}
}
onMounted(refresh)
</script>
<style scoped>
input,select {display:block; width:100%; border:1px solid #dfe5e1; border-radius:8px; padding:8px; margin-top:6px; background:white;}
td,th {padding:7px 4px; border-bottom:1px solid #edf1ed;}
th {color:#64748b; font-weight:500;}
</style>
