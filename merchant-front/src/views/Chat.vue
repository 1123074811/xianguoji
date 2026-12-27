<template>
  <div>
    <!-- Page Header -->
    <div class="mb-stack-lg flex items-center justify-between">
      <div>
      <h1 class="font-h1 text-h1 text-on-surface mb-1">在线客服</h1>
      <p class="font-body-md text-body-md text-slate-500">管理人工接待，查看智能助手的咨询记录。</p>
      </div>
      <div class="flex gap-5 items-center text-sm">
      <label class="flex gap-2 items-center"><input type="checkbox" v-model="available" @change="heartbeat" />在线值班</label>
      <button class="rounded-lg border px-4 py-2 text-sm text-green-800" @click="showFaq=true">消费者知识库</button>
      <button class="rounded-lg border px-4 py-2 text-sm text-green-800" @click="showRollout=true">模型与灰度</button>
      </div>
      <ChatRollout v-if="showRollout" @close="showRollout=false" />
      <SupportFaq v-if="showFaq" @close="showFaq=false" />
    </div>

    <div class="flex gap-6 h-[calc(100vh-12rem)]">
      <!-- User List -->
      <div class="w-80 shrink-0 bg-white border border-outline-variant rounded-xl flex flex-col overflow-hidden">
        <div class="p-4 border-b border-outline-variant">
          <select class="w-full text-sm bg-white pb-3" v-model="filter" aria-label="接待状态">
            <option value="all">全部会话</option><option value="QUEUED">待接待</option>
            <option value="mine">我接待的</option><option value="HUMAN_ACTIVE">人工接待中</option>
            <option value="AI_ACTIVE">智能接待中</option><option value="CLOSED">已结束</option>
          </select>
          <div class="relative">
            <span class="material-symbols-outlined absolute left-3 top-1/2 -translate-y-1/2 text-slate-400 text-sm">search</span>
            <input v-model="searchKey" class="w-full pl-9 pr-4 py-2 bg-slate-50 rounded-lg text-sm focus:ring-1 focus:ring-primary outline-none" maxlength="80" placeholder="搜索用户..." />
          </div>
        </div>
        <div class="flex-1 overflow-y-auto">
          <div v-for="user in users" :key="user.userId"
            class="flex items-center gap-5 px-4 py-3 cursor-pointer hover:bg-slate-50 transition-colors border-b border-slate-100"
            :class="activeUserId === user.userId ? 'bg-green-50 border-l-4 border-l-green-700' : ''"
            @click="selectUser(user)">
            <el-badge :value="user.unreadCount" :max="99" :hidden="user.unreadCount <= 0">
              <img :src="resolveImageUrl(user.avatar) || fallback" class="w-10 h-10 rounded-full object-cover border border-slate-200" />
            </el-badge>
            <div class="flex-1 min-w-0">
              <div class="flex items-center justify-between">
                <span class="text-sm font-semibold text-slate-800 truncate">{{ user.nickname || `用户${user.userId}` }}</span>
                <span class="text-[10px] text-slate-400 shrink-0">{{ formatTime(user.lastTime) }}</span>
              </div>
              <span class="text-xs text-green-700">{{ user.mine ? '我接待的' : labels[user.state] }} {{ user.queuedAt ? '· '+formatTime(user.queuedAt)+' 入队' : '' }}</span>
              <p v-if="user.state==='QUEUED' && user.reason" class="text-xs text-slate-600 truncate mt-1">{{ user.reason }}{{ user.orderNo ? ' · 订单尾号 '+user.orderNo.slice(-4) : '' }}</p>
              <p class="text-xs text-slate-500 truncate mt-0.5">{{ user.lastMessage || '暂无消息' }}</p>
            </div>
          </div>
          <div v-if="!userLoading && users.length === 0" class="text-center py-16">
            <span class="material-symbols-outlined text-slate-200 text-5xl">forum</span>
            <p class="text-slate-400 mt-3 text-sm">暂无用户咨询</p>
          </div>
        </div>
        <div v-if="total>30" class="flex justify-between p-3 text-sm">
          <button :disabled="page===1" @click="page--">上一页</button>{{ page }} / {{ Math.ceil(total/30) }}
          <button :disabled="page*30>=total" @click="page++">下一页</button>
        </div>
      </div>

      <!-- Chat Area -->
      <div class="flex-1 bg-white border border-outline-variant rounded-xl flex flex-col overflow-hidden">
        <!-- No user selected -->
        <div v-if="!activeUserId" class="flex-1 flex items-center justify-center">
          <div class="text-center">
            <span class="material-symbols-outlined text-slate-200 text-7xl">chat</span>
            <p class="text-slate-400 mt-4">选择左侧用户开始聊天</p>
          </div>
        </div>

        <template v-else>
          <!-- Chat Header -->
          <div class="px-6 py-4 border-b border-outline-variant flex items-center justify-between">
            <div class="flex items-center gap-3">
              <img :src="resolveImageUrl(activeUser?.avatar || '') || fallback" class="w-9 h-9 rounded-full object-cover border border-slate-200" />
              <div>
                <span class="font-semibold text-slate-800">{{ activeUser?.nickname || `用户${activeUserId}` }}</span>
                <div class="text-xs text-slate-500">{{ activeUser?.reason }} {{ activeUser?.orderNo ? '· 关联订单 '+activeUser.orderNo : '' }}</div>
              </div>
            </div>
            <div v-if="activeUser" class="flex items-center gap-3 text-sm text-green-800">
              <button v-if="activeUser.state==='QUEUED'" class="bg-green-700 px-4 py-2 text-white rounded-lg" @click="change('claim')">接待咨询</button>
              <template v-if="activeUser.state==='HUMAN_ACTIVE' && (activeUser.mine || owner)">
                <select v-if="agents.length" v-model="target" aria-label="转交客服"><option :value="0">选择店员</option><option v-for="a in agents" :key="a.id" :value="a.id">{{ a.name }}</option></select>
                <button v-if="target" @click="change('transfer')">转交</button>
                <button @click="change('requeue')">退回队列</button>
                <button @click="change('close')">结束接待</button>
              </template>
            </div>
          </div>

          <div v-if="activeUser?.state==='QUEUED'" class="px-6 py-3 text-sm text-green-900 bg-green-50">
            买家正在等待接待。接待后可直接回复，智能助手已暂停。
          </div>
          <!-- Messages -->
          <div ref="msgListRef" @scroll="scheduleRead" class="flex-1 overflow-y-auto px-6 py-4 space-y-4">
            <button v-if="more" class="block mx-auto text-green-700 text-sm" @click="loadMessages(true)">查看更早消息</button>
            <div :data-mid="msg.id" v-for="msg in messages" :key="msg.id" class="flex gap-3" :class="msg.senderType === 1 ? 'flex-row-reverse' : ''">
              <!-- Avatar -->
              <img v-if="msg.senderAvatar" :src="resolveImageUrl(msg.senderAvatar)"
                class="w-8 h-8 rounded-full shrink-0 object-cover border border-slate-200" />
              <div v-else class="w-8 h-8 rounded-full shrink-0 flex items-center justify-center"
                :class="msg.senderType === 1 ? 'bg-green-100' : 'bg-slate-100'">
                <span class="material-symbols-outlined text-sm" :class="msg.senderType === 1 ? 'text-green-700' : 'text-slate-500'"
                  style="font-variation-settings: 'FILL' 1;">{{ msg.senderType === 1 ? 'store' : 'person' }}</span>
              </div>
              <!-- Bubble -->
              <div class="max-w-[70%]" :class="msg.senderType === 1 ? 'items-end' : 'items-start'">
                <p class="text-xs text-slate-500 mb-1">{{ actors[msg.actorKind] }}</p>
                <!-- Text -->
                <div v-if="msg.msgType === 'text'" class="px-4 py-2.5 rounded-2xl text-sm leading-relaxed"
                  :class="msg.senderType === 1 ? 'bg-green-700 text-white rounded-tr-sm' : 'bg-slate-100 text-slate-800 rounded-tl-sm'">
                  {{ msg.content }}
                </div>
                <!-- Product Card -->
                <div v-else-if="msg.msgType === 'product' && msg.productCard" class="bg-white border border-slate-200 rounded-xl overflow-hidden shadow-sm max-w-xs cursor-pointer hover:shadow-md transition-shadow" @click="goToProduct(msg.productCard.productId)">
                  <img :src="resolveImageUrl(msg.productCard.mainImage)" class="w-full h-32 object-cover" />
                  <div class="p-3">
                    <p class="text-sm font-medium text-slate-800 line-clamp-2">{{ msg.productCard.name }}</p>
                    <div class="flex items-center justify-between mt-1">
                      <span class="text-red-600 font-bold">¥{{ msg.productCard.price }}</span>
                      <span v-if="msg.productCard.specName" class="text-xs text-slate-400">{{ msg.productCard.specName }}</span>
                    </div>
                  </div>
                </div>
                <!-- Image -->
                <div v-else-if="msg.msgType === 'image'" class="space-y-1">
                  <img v-for="(img, idx) in msg.images" :key="idx" :src="attachment(img)" alt="咨询图片" @load="photoLoaded(msg.id)" class="max-w-[240px] max-h-48 object-contain rounded-xl cursor-pointer hover:opacity-90 transition-opacity" @click="previewImage(img)" />
                </div>
                <p v-if="msg.msgType==='text' && msg.productCard" class="text-xs text-green-800 mt-1">咨询商品 · {{ msg.productCard.name }}</p>
                <template v-for="(card,i) in msg.cards" :key="i">
                  <div v-if="card.kind==='order' || card.kind==='sku'" class="border border-slate-200 bg-slate-50 rounded-lg p-2 mt-1 text-xs">
                    {{ card.title }} · {{ card.kind==='sku' ? card.spec+' × '+card.quantity+' · ¥'+card.subtotal : card.fulfilment+' · '+card.state }}
                  </div>
                </template>
                <!-- Time -->
                <div class="mt-1 flex items-center gap-2" :class="msg.senderType === 1 ? 'justify-end text-right' : ''">
                  <span class="text-[10px] text-slate-400">{{ formatTime(msg.createdAt) }}</span>
                  <span v-if="msg.senderType === 1" class="text-[10px] text-slate-400">{{ msg.isRead === 1 ? '已读' : '未读' }}</span>
                </div>
              </div>
            </div>
            <div v-if="msgLoading" class="text-center py-4 text-slate-400 text-sm">加载中...</div>
          </div>

          <!-- Input -->
          <div v-if="!activeUser?.mine" class="py-4 text-center text-sm text-slate-500 border-t">{{ activeUser?.state==='QUEUED' ? '接待后即可回复' : '当前会话仅供查看' }}</div>
          <div v-else class="px-6 py-4 border-t border-outline-variant">
            <div class="flex items-center gap-3 h-10">
              <div class="flex-1 relative">
                <input v-model="inputText" @keydown.enter.exact.prevent="handleSend"
                  class="w-full h-10 px-4 bg-slate-50 rounded-xl text-sm outline-none focus:ring-1 focus:ring-primary"
                  placeholder="输入回复内容，Enter 发送..." />
              </div>
              <div class="flex items-center gap-2 shrink-0">
                <label class="h-10 flex items-center px-3 rounded-xl text-sm font-bold transition-all cursor-pointer bg-slate-100 text-slate-500 hover:bg-slate-200">
                  <span class="material-symbols-outlined text-base align-middle">image</span>
                  <input type="file" accept="image/*" class="hidden" @change="handleImageUpload" />
                </label>
                <button @click="handleSend" :disabled="sending || (!inputText.trim() && !pendingImage)"
                  class="h-10 px-6 rounded-xl text-sm font-bold transition-all"
                  :class="(inputText.trim() || pendingImage) ? 'bg-green-700 text-white hover:bg-green-800' : 'bg-slate-200 text-slate-400 cursor-not-allowed'">
                  发送
                </button>
              </div>
            </div>
            <!-- Image preview before send -->
            <div v-if="pendingImage" class="mt-2 flex items-center gap-2 bg-slate-50 rounded-lg p-2">
              <img :src="attachment(pendingImage)" class="w-16 h-16 object-cover rounded-lg" />
              <span class="text-xs text-slate-400">待发送图片</span>
              <button class="ml-auto text-slate-400 hover:text-red-500" @click="pendingImage = ''">
                <span class="material-symbols-outlined text-base">close</span>
              </button>
            </div>
          </div>
        </template>
      </div>
    </div>

    <!-- Image Preview -->
    <el-image-viewer
      v-if="showPreview"
      :url-list="[previewSrc]"
      @close="showPreview = false"
    />
  </div>
</template>

<script setup lang="ts">
import { ref, computed, nextTick, onMounted, onUnmounted, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElBadge, ElImageViewer } from 'element-plus'
import 'element-plus/es/components/badge/style/css'
import 'element-plus/es/components/image-viewer/style/css'
import { toast } from '@/utils/toast'
import { adminChatApi } from '@/api/modules/chat'
import type { ChatUserVO, ChatMessageVO } from '@/api/types/chat'
import ChatRollout from './ChatRollout.vue'
import SupportFaq from './SupportFaq.vue'
import { useAdminStore } from '@/stores/admin'

import { API_BASE_URL } from '@/config/env'
import { resolveImageUrl } from '@/utils/image'

const BASE_URL = API_BASE_URL

// User list
const available=ref(false)
let presenceTimer:ReturnType<typeof setInterval>
async function heartbeat() {
  try { await adminChatApi.presence(available.value) }
  catch { available.value=false; toast.error('值班状态更新失败，请重试') }
}
const users = ref<ChatUserVO[]>([])
const userLoading = ref(false)
const searchKey = ref('')
const showRollout=ref(false)
const showFaq=ref(false)
const owner=useAdminStore().staffRole==='owner'
const agents=ref<{id:number;name:string}[]>([])
const target=ref(0)
const labels={AI_ACTIVE:'智能接待',QUEUED:'待接待',HUMAN_ACTIVE:'人工接待',CLOSED:'已结束'}
const actors={BUYER:'买家',STAFF:'人工客服',ASSISTANT:'智能助手',SYSTEM:'服务通知'}
const fallback="data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 40 40'%3E%3Crect width='40' height='40' fill='%23e3efe5'/%3E%3Ccircle cx='20' cy='15' r='7' fill='%23588367'/%3E%3Ccircle cx='20' cy='38' r='14' fill='%23588367'/%3E%3C/svg%3E"
const filter=ref('all')
const page=ref(1)
const total=ref(0)
const activeUserId = ref<number | null>(null)
const activeUser = computed(() => users.value.find(u => u.userId === activeUserId.value))
const messages = ref<ChatMessageVO[]>([])
const msgLoading = ref(false)
const inputText = ref('')
const router = useRouter()
const msgListRef = ref<HTMLElement | null>(null)
const more=ref(false)
const sending=ref(false)
let listVersion=0
let readTimer:ReturnType<typeof setTimeout>
let searchTimer:ReturnType<typeof setTimeout>
let reading=false
let retry:{key:string;id:string}|undefined

async function loadUsers() {
  const version=++listVersion
  userLoading.value=true
  try {
    const data = await adminChatApi.users({page:page.value,size:30,filter:filter.value,keyword:searchKey.value})
    if (version!==listVersion) return
    users.value=data.list
    total.value=data.total
    if (!activeUser.value) activeUserId.value=null
  } catch (e) { console.warn('加载列表失败',e) }
  finally { if(version===listVersion) userLoading.value=false }
}
watch([filter,searchKey],()=>{
  clearTimeout(searchTimer)
  page.value=1
  searchTimer=setTimeout(loadUsers,250)
})
watch(page,()=>loadUsers())
function selectUser(user:ChatUserVO) { activeUserId.value=user.userId }

async function change(action:string) {
  const current=activeUser.value
  if (!current) return
  try {
    await adminChatApi.change(current.userId,action,current.version,target.value||undefined)
    if (action==='claim' && filter.value==='QUEUED') filter.value='mine'
    target.value=0
  } catch { toast.error('接待状态已改变，请刷新后重试') }
  finally { await loadUsers(); await loadMessages() }
}

function scheduleRead() {
  clearTimeout(readTimer)
  readTimer=setTimeout(async ()=>{
    const uid=activeUserId.value
    const box=msgListRef.value
    if (!uid || !box || !activeUser.value?.mine || document.hidden || reading) return
    const rect=box.getBoundingClientRect()
    const ids=Array.from(box.querySelectorAll<HTMLElement>('[data-mid]')).filter(el=>{
      const photo=el.querySelector<HTMLImageElement>('img[alt="咨询图片"]')
      if (photo && !photo.naturalWidth) return false
      const r=el.getBoundingClientRect()
      return r.top<rect.bottom && r.bottom>rect.top
    }).map(el=>Number(el.dataset.mid)).filter(id=>messages.value.some(m=>m.id===id && !m.senderType && !m.isRead))
    if (!ids.length) return
    reading=true
    try {
      await adminChatApi.read(uid,ids)
      if(uid===activeUserId.value) messages.value.forEach(m=>{if(ids.includes(m.id))m.isRead=1})
      await loadUsers()
    } catch { /* retry on next poll */ }
    finally { reading=false }
  },180)
}

let thread=0
async function loadMessages(older=false) {
  const uid=activeUserId.value
  if(!uid || document.hidden) return
  const ticket=++thread
  const previous=messages.value[messages.value.length-1]?.id
  const first=messages.value[0]?.id
  const height=msgListRef.value?.scrollHeight||0
  msgLoading.value=!first
  try {
    let after=previous
    do {
      const data=await adminChatApi.messages(uid,{size:40,beforeId:older?first:undefined,afterId:older?undefined:after})
      if(ticket!==thread || uid!==activeUserId.value) return
      if(older || !after) more.value=data.total>data.list.length
      const existing=new Set(messages.value.map(m=>m.id))
      const fresh=data.list.filter(m=>!existing.has(m.id))
      fresh.forEach(m=>m.images?.forEach(img=>loadPhoto(uid,img)))
      if(older) messages.value.unshift(...fresh)
      else messages.value.push(...fresh)
      if(older || !after || !fresh.length || data.total<=data.list.length) break
      after=fresh[fresh.length-1].id
    } while(!document.hidden)
    await nextTick()
    if(msgListRef.value && older) msgListRef.value.scrollTop=msgListRef.value.scrollHeight-height
    else if(previous!==messages.value[messages.value.length-1]?.id) scrollToBottom()
    scheduleRead()
    const pending=messages.value.filter(m=>m.senderType===1 && !m.isRead).slice(-80)
    if (pending.length && !older) {
      const seen=await adminChatApi.receipts(uid,pending.map(m=>m.id))
      pending.forEach(m=>{if(seen.includes(m.id)) m.isRead=1})
    }
  } catch(e){ console.warn('加载消息失败',e) }
  finally { if(ticket===thread) msgLoading.value=false }
}
watch(activeUserId,()=>{
  messages.value=[]
  inputText.value=''
  pendingImage.value=''
  previews.value={}
  target.value=0
  more.value=false
  void loadMessages()
})

async function handleSend() {
  const current=activeUser.value
  if(!current?.mine || sending.value) return
  const img=pendingImage.value
  const text=inputText.value.trim()
  sending.value=true
  try {
    for(const data of [
      ...(img?[{msgType:'image' as const,images:[img]}]:[]),
      ...(text?[{msgType:'text' as const,content:text}]:[])
    ]){
      if(activeUserId.value!==current.userId) break
      const key=JSON.stringify([current.userId,current.version,data])
      if(retry?.key!==key) retry={key,id:Date.now()+'-'+Math.random().toString(36).slice(2)}
      await adminChatApi.reply(current.userId,{...data,version:current.version,clientMessageId:retry.id})
      retry=undefined
      if(activeUserId.value!==current.userId) break
      if(data.msgType==='image') pendingImage.value=''
      else if(inputText.value.trim()===text) inputText.value=''
    }
  } catch { toast.error('发送失败，请确认接待状态并重试') }
  finally { sending.value=false; await loadUsers(); await loadMessages() }
}

function photoLoaded(id:number) {
  if (messages.value[messages.value.length-1]?.id===id) scrollToBottom()
  scheduleRead()
}

function scrollToBottom() {
  if (msgListRef.value) {
    msgListRef.value.scrollTop = msgListRef.value.scrollHeight
  }
}

const previews=ref<Record<string,string>>({})
function attachment(img:string) {
  return img.startsWith('chat:') ? previews.value[img] : resolveImageUrl(img)
}
async function loadPhoto(uid:number,img:string) {
  if (!img.startsWith('chat:') || img in previews.value) return
  previews.value[img]=''
  try {
    const url=await adminChatApi.attachment(uid,img.slice(5))
    if(activeUserId.value===uid) previews.value[img]=url
  } catch { delete previews.value[img]; toast.error('图片加载失败') }
}
function previewImage(img: string) {
  previewSrc.value = attachment(img)
  showPreview.value = true
}

function goToProduct(productId: number) {
  router.push(`/goods/edit/${productId}`)
}

// Image upload
const pendingImage = ref('')
const uploading = ref(false)

async function handleImageUpload(e: Event) {
  const file = (e.target as HTMLInputElement).files?.[0]
  if (!file) return
  const recipient=activeUserId.value
  uploading.value = true
  try {
    const formData = new FormData()
    formData.append('file', file)
    const res = await fetch(`${BASE_URL}/api/admin/chat/attachment?userId=${recipient}`, {
      method: 'POST',
      headers: { Authorization: `Bearer ${useAdminStore().token}` },
      body: formData,
    })
    const data = await res.json()
    if (data.code === 0 && data.data) {
      if (recipient && recipient===activeUserId.value) {
        pendingImage.value = data.data
        await loadPhoto(recipient,data.data)
      }
    } else {
      toast.error(data.msg || '上传失败')
    }
  } catch (e) {
    toast.error('上传失败，请重试')
  } finally {
    uploading.value = false
    ;(e.target as HTMLInputElement).value = ''
  }
}

// Image preview overlay
const showPreview = ref(false)
const previewSrc = ref('')

function formatTime(s?: string) {
  if (!s) return ''
  const d = new Date(s.replace(' ', 'T'))
  if (isNaN(d.getTime())) return s
  const diff = Date.now() - d.getTime()
  const min = Math.floor(diff / 60000)
  if (min < 1) return '刚刚'
  if (min < 60) return `${min}分钟前`
  const h = Math.floor(min / 60)
  if (h < 24) return `${h}小时前`
  const day = Math.floor(h / 24)
  if (day < 30) return `${day}天前`
  return s.slice(0, 10)
}

// Polling
let pollTimer: ReturnType<typeof setInterval> | null = null

onMounted(() => {
  loadUsers()
  presenceTimer=setInterval(()=>{ if(available.value && !document.hidden) void heartbeat() },15000)
  void adminChatApi.agents().then(list=>{agents.value=list})
  pollTimer = setInterval(() => {
    if(document.hidden) return
    loadUsers()
    if (activeUserId.value) loadMessages()
  }, 5000)
})

onUnmounted(() => {
  clearInterval(presenceTimer)
  if(available.value) void adminChatApi.presence(false).catch(()=>{})
  clearTimeout(readTimer)
  clearTimeout(searchTimer)
  if (pollTimer) clearInterval(pollTimer)
})
</script>
