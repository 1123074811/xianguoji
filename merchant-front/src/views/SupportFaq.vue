<template>
  <div class="fixed inset-0 z-50 bg-black/30 flex items-center justify-center" @click.self="$emit('close')">
    <section class="bg-white rounded-xl p-6 w-[720px] max-w-full max-h-[85vh] overflow-auto" role="dialog" aria-label="消费者知识库">
      <header class="flex justify-between mb-4">
        <h2 class="font-bold text-lg">消费者知识库</h2>
        <button @click="$emit('close')">关闭</button>
      </header>
      <p class="text-sm text-slate-500">政策说明使用已发布问答。实际价格、库存、订单和退款金额由业务系统计算。</p>
      <form class="grid grid-cols-2 gap-3 my-4 text-sm" @submit.prevent="save">
        <input required v-model.trim="draft.question" maxlength="120" placeholder="买家问题" />
        <input v-model.trim="draft.aliases" maxlength="255" placeholder="其他问法，用逗号分隔" />
        <textarea required v-model.trim="draft.answer" maxlength="1000" class="col-span-2" placeholder="面向买家的回答" />
        <input required v-model.trim="draft.source" maxlength="150" placeholder="核实依据或来源" />
        <label>有效期至 <input v-model="draft.validUntil" type="date" /></label>
        <button class="bg-green-700 text-white rounded-lg py-2" :disabled="saving">保存草稿</button>
      </form>
      <div class="flex gap-3 items-center text-sm mb-3">
        <input v-model.trim="query" class="flex-1 min-w-0" placeholder="搜索问题、其他问法、回答或来源" />
        <select v-model="filter" class="border p-2 rounded-lg" aria-label="发布状态">
          <option value="">全部状态</option>
          <option v-for="(name,key) in labels" :key="key" :value="key">{{ name }}</option>
          <option value="EXPIRED">已过期</option>
        </select>
        <span class="text-slate-600">{{ shown.length }} / {{ entries.length }} 条</span>
      </div>
      <p v-if="!shown.length" class="text-center text-slate-500 py-8">暂无匹配的知识条目</p>
      <article v-for="f in shown" :key="f.id" class="border-t py-4 text-sm">
        <div class="flex gap-3 items-center">
          <b class="flex-1">{{ f.question }}</b>
          <span>{{ f.expired ? '已过期' : labels[f.status] }}</span>
          <button class="text-green-700" v-if="f.status==='DRAFT' && !f.expired" @click="review(f,'publish')">审核发布</button>
          <button v-if="f.status!=='WITHDRAWN'" @click="review(f,'withdraw')">撤回</button>
          <button @click="copy(f)">复制为新稿</button>
        </div>
        <p class="my-2 whitespace-pre-wrap break-all">{{ f.answer }}</p>
        <small class="text-slate-500">来源 {{ f.source }} · 版本 {{ f.version }} · {{ f.aliases || '未配置其他问法' }} · {{ f.validUntil || '长期有效' }}</small>
      </article>
    </section>
  </div>
</template>
<script setup lang="ts">
import { toast } from '@/utils/toast'
import { computed, ref, onMounted } from 'vue'
import { adminChatApi as api } from '@/api/modules/chat'
import type { Faq } from '@/api/types/chat'
defineEmits(['close'])
const labels:Record<string,string>={DRAFT:'待审核',PUBLISHED:'已发布',WITHDRAWN:'已撤回'}
const empty=()=>({question:'',answer:'',source:'',aliases:'',validUntil:''})
const draft=ref(empty())
const saving=ref(false)
const entries=ref<Faq[]>([])
const query=ref('')
const filter=ref('')
const shown=computed(()=>entries.value.filter(f=>{
  const status=f.expired?'EXPIRED':f.status
  return (!filter.value || status===filter.value) &&
    [f.question,f.aliases,f.answer,f.source].some(text=>text?.toLowerCase().includes(query.value.toLowerCase()))
}))
function copy(f:Faq) {
  draft.value={question:f.question,answer:f.answer,source:f.source,aliases:f.aliases,validUntil:f.validUntil||''}
}
async function refresh(){ entries.value=await api.faq() }
async function save(){
  saving.value=true
  try {
    await api.draft({...draft.value,validUntil:draft.value.validUntil||undefined})
    draft.value=empty()
    query.value=''
    filter.value='DRAFT'
    await refresh()
  } catch { toast.error('草稿保存失败，请检查内容后重试') }
  finally { saving.value=false }
}
async function review(f:Faq,action:'publish'|'withdraw'){
  try { await api.review(f,action) } catch { toast.error('请检查条目有效期和当前状态') } finally { await refresh() }
}
onMounted(refresh)
</script>
<style scoped>
input,textarea { border:1px solid #dfe5e1; border-radius:8px; padding:10px; }
textarea { min-height:90px; }
</style>
