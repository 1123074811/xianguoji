<template>
  <view class="chat-container">
    <!-- Header -->
    <view class="header-nav" :style="{ paddingTop: statusBarHeight + 'px' }">
      <view class="left" @tap="goBack">
        <svg-icon name="arrow-back" :size="40" color="#2E7D32" />
        <text class="title">{{ session.manualOnly && !manual ? '人工咨询' : titles[session.state] }}</text>
      </view>
      <text class="identity" @tap="openTickets">服务工单</text>
      <text v-if="!manual && !session.manualOnly && session.state==='AI_ACTIVE'" class="identity">AI 助手</text>
    </view>
    <view v-if="manual" class="queue-note" role="status">
      {{ session.state==='QUEUED' ? (session.offline ? '暂无店员在线，留言已保留。回复可在消息中心查看。' : '申请已收到，等待店员接待。可以继续补充文字或照片。') : '店员正在接待，智能助手已暂停回复。' }}
    </view>

    <!-- Message List -->
    <scroll-view
      scroll-y
      class="message-list"
      :scroll-top="scrollTop"
      :scroll-into-view="scrollIntoView"
      @scroll="scheduleRead"
    >
      <view v-if="more" class="earlier" @tap="sync(true)">查看更早消息</view>
      <!-- Welcome -->
      <view class="welcome-tip" v-if="messages.length === 0 && !loading">
        <image class="welcome-avatar" src="/static/images/logo.png" mode="aspectFill" />
        <view class="welcome-info">
          <text class="welcome-name">{{ session.manualOnly?'鲜果记客服':'鲜果记智能助手' }}</text>
          <text v-if="session.manualOnly" class="welcome-desc">发送消息后将进入人工接待队列，您也可以先留言。</text>
          <text v-else class="welcome-desc">可以一次问几件事。开票、改约和部分退款都要你确认后才会提交。需要店员时，发「转人工」即可申请。</text>
        </view>
      </view>

      <view v-if="!messages.length && !loading && !manual && !session.manualOnly" class="agent-examples">
        <button v-for="q in examples" :key="q" @tap="sendText(q)">{{ q }} ›</button>
      </view>
      <view
        v-for="msg in messages"
        :key="msg.id"
        class="msg-row"
        :class="{ 'is-merchant': msg.senderType === 1 }"
        :id="`msg-${msg.id}`"
      >
        <!-- Avatar -->
        <image
          class="avatar"
          :src="resolveImageUrl(msg.senderAvatar) || (msg.senderType === 1 ? '/static/images/logo.png' : userAvatar)"
          mode="aspectFill"
        />

        <!-- Bubble -->
        <view class="bubble-wrapper">
          <text v-if="msg.senderType === 1" class="actor">{{ msg.actorKind==='ASSISTANT' ? '智能助手' : msg.actorKind==='SYSTEM' ? '服务通知' : '人工客服' }}</text>
          <!-- Text -->
          <view v-if="msg.msgType === 'text'" class="bubble text-bubble">
            <text class="bubble-text">{{ msg.content }}</text>
          </view>

          <!-- Product Card -->
          <view
            v-else-if="msg.msgType === 'product' && msg.productCard"
            class="bubble product-bubble"
            @tap="goToProduct(msg.productCard.productId)"
          >
            <image class="product-img" :src="resolveImageUrl(msg.productCard.mainImage)" mode="aspectFill" />
            <view class="product-info">
              <text class="product-name">{{ msg.productCard.name }}</text>
              <view class="product-bottom">
                <text class="product-price">¥{{ msg.productCard.price }}</text>
                <text class="product-spec" v-if="msg.productCard.specName">{{ msg.productCard.specName }}</text>
              </view>
            </view>
          </view>

          <!-- Image -->
          <view v-else-if="msg.msgType === 'image'" class="bubble image-bubble">
            <image
              v-for="(img, idx) in msg.images"
              :key="idx"
              class="chat-image"
              @load="photoLoaded(msg.id)"
              :src="attachment(img)"
              mode="widthFix"
              @tap="previewImage(img, msg.images || [])"
            />
          </view>

          <template v-for="(card, i) in msg.cards" :key="i">
            <view v-if="card.kind==='requestStaff' && msg.id===latestOffer && card.request" class="staff-offer">
              <button class="apply-staff" :disabled="sending" @tap="replyTo(msg.id,card.request)">申请人工客服</button>
              <button class="keep-chat" :disabled="sending" @tap="replyTo(msg.id,'暂时不用人工客服')">暂时不用</button>
            </view>
            <view v-else-if="card.kind==='order'" class="choice" @tap="chooseOrder(card)">
              <text class="choice-title">{{ card.title }}</text>
              <text>{{ card.time }} · {{ card.fulfilment }}</text>
              <text class="choice-action">{{ card.state }}　{{ card.select ? '咨询此单' : '查看订单详情' }} ›</text>
            </view>
            <view v-else-if="card.kind==='faq'" class="source-note">知识库 · {{ card.title }} · v{{ card.version }}</view>
            <view v-else-if="card.kind==='alerts'" class="choice choice-action" @tap="openBuyer('alerts')">降价与到货提醒 ›</view>
            <view v-else-if="card.kind==='tickets'" class="choice choice-action" @tap="openTickets">服务工单与评价 ›</view>
            <view v-else-if="card.kind==='points'" class="choice choice-action" @tap="openBuyer('points')">查看积分商城 ›</view>
            <view v-else-if="card.kind==='bills'" class="choice choice-action" @tap="openBuyer('bills')">账单与发票 ›</view>
            <view v-else-if="card.kind==='detail'" class="choice choice-action" @tap="chooseOrder(card)">{{ card.title }} ›</view>
            <view v-else-if="card.kind==='action' && card.action" class="choice agent-action">
              <text class="choice-title">{{ card.title }} · 尾号 {{ card.orderNo?.slice(-4) }}</text>
              <text v-if="card.label" class="refund-line">{{ card.label }}</text>
              <template v-if="msg.id===lastAnswer?.id">
                <input :placeholder="prompts[card.action]" :maxlength="card.action==='INVOICE'?80:150"
                  :value="drafts[actionKey(msg.id,card)] || ''" @input="drafts[actionKey(msg.id,card)]=$event.detail.value" />
                <button :disabled="sending" @tap="confirmAction(msg.id,card)">核对并提交</button>
              </template>
              <text v-else>历史申请卡片，已关闭</text>
            </view>
            <view v-else-if="card.kind==='coupons'" class="choice choice-action" @tap="myCoupons">我的优惠券 ›</view>
            <view v-else-if="card.kind==='orders'" class="choice choice-action" @tap="myOrders">我的订单 ›</view>
            <view v-else-if="card.kind==='sku'" class="choice sku" @tap="goToProduct(card.productId!,card.skuId)">
              <image class="thumb" :src="resolveImageUrl(card.image || '')" mode="aspectFill" />
              <view>
                <text class="choice-title">{{ card.title }}</text>
                <text>{{ card.spec }} · ¥{{ card.price }} × {{ card.quantity }}</text>
                <text class="choice-action">小计 ¥{{ card.subtotal }}　查看 ›</text>
              </view>
            </view>
          </template>
          <view v-if="msg.id===feedbackFor" class="feedback">
            <button :disabled="sending" @tap="replyTo(msg.id,'有帮助')">有帮助</button>
            <button :disabled="sending" @tap="replyTo(msg.id,'没解决')">没解决</button>
          </view>
          <!-- Time -->
          <view class="meta-row">
            <text class="msg-time">{{ formatTime(msg.createdAt) }}</text>
            <text v-if="msg.senderType === 0 && manual" class="read-status">{{ msg.isRead === 1 ? '已读' : '未读' }}</text>
          </view>
        </view>
      </view>

      <!-- Loading -->
      <view v-if="loading" class="loading-tip">
        <text>加载中...</text>
      </view>
    </scroll-view>

    <view v-if="!manual && !session.manualOnly" class="shortcuts">
      <text v-for="q in shortcuts" :key="q" @tap="sendText(q)">{{ q }}</text>
      <text v-if="!latestOffer" class="ask-staff" @tap="sendText(staffQuestion)">找店员</text>
    </view>
    <view v-if="orderNo" class="queue-note" @tap="orderNo=''">正在咨询订单尾号 {{ orderNo.slice(-4) }}　×</view>
    <!-- Product Card Preview (when sharing a product) -->
    <view v-if="shareProduct" class="share-preview">
      <image class="share-img" :src="resolveImageUrl(shareProduct.mainImage)" mode="aspectFill" />
      <view class="share-info">
        <text class="share-name">{{ shareProduct.name }}</text>
        <text class="share-price">¥{{ shareProduct.price }}</text>
      </view>
      <view class="share-cancel" @tap="shareProduct = null">
        <svg-icon name="close" :size="32" color="#757575" />
      </view>
    </view>

    <!-- Input Bar -->
    <view class="input-bar">
      <view class="input-wrapper">
        <input
          class="msg-input"
          v-model="inputText"
          :placeholder="session.state==='QUEUED' ? '补充问题或留言…' : manual || session.manualOnly ? '给店员发消息…' : '描述问题，或输入「转人工」'" maxlength="2000"
          confirm-type="send"
          @confirm="handleSend"
          :adjust-position="true"
        />
        <view class="tool-btns">
          <view class="tool-btn" @tap="handleChooseImage">
            <svg-icon name="photo" :size="44" color="#757575" />
          </view>
        </view>
      </view>
      <button class="send-btn" :class="{ active: canSend }" @tap="handleSend">发送</button>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, computed, nextTick, onUnmounted } from 'vue';
import { onLoad, onShow, onHide } from '@dcloudio/uni-app';
import { openBuyer } from '@/api/modules/buyer';
import { catalogApi } from '@/api/modules/catalog';
import { chatApi } from './api';
import type { ChatMessageVO, ProductCardVO, ChatSendDto, ChatState, SupportCard } from '@/api/types/chat';
import { resolveImageUrl } from '@/utils/image';
import { uploadImage } from '@/api/modules/upload';
import { useUserStore } from '@/stores/user';
import SvgIcon from '@/components/svg-icon.vue';

const userStore = useUserStore();
const userAvatar = computed(() =>
  userStore.userInfo?.avatar || '/static/images/default-avatar.png'
);

const messages = ref<ChatMessageVO[]>([]);
const inputText = ref('');
const loading = ref(false);
const scrollTop = ref(0);
const scrollIntoView = ref('');
const shareProduct = ref<ProductCardVO | null>(null);
const statusBarHeight = ref(0);

const canSend = computed(() => inputText.value.trim().length > 0 || shareProduct.value !== null);

const titles = { AI_ACTIVE:'智能客服', QUEUED:'等待人工接待', HUMAN_ACTIVE:'人工客服', CLOSED:'本次服务已结束' };
const session = ref<{state:ChatState;version:number;offline?:boolean;manualOnly?:boolean}>({state:'AI_ACTIVE',version:0});
const manual = computed(() => ['QUEUED','HUMAN_ACTIVE'].includes(session.value.state));
const staffQuestion = '怎么联系人工客服？';
const lastAnswer = computed(() => {
  const last=messages.value.at(-1);
  return !session.value.manualOnly && session.value.state==='AI_ACTIVE'
    && last?.actorKind==='ASSISTANT' ? last : undefined;
});
const latestOffer = computed(() => lastAnswer.value?.cards?.some(c=>c.kind==='requestStaff')
  ? lastAnswer.value.id : undefined);
const feedbackFor = computed(() => {
  const answer=lastAnswer.value;
  return !latestOffer.value && answer?.cards?.some(c=>['sku','faq','coupons'].includes(c.kind) || (c.kind==='order' && !c.select))
    ? answer.id : undefined;
});
const examples=['查订单和优惠券','积分能换什么','收到坏果怎么办','如何申请补发','我要开发票','我想改约自提','只退一件'];
function actionKey(id:number,card:SupportCard) {
  return [id,card.action,card.item].join('-');
}
const drafts=ref<Record<string,string>>({});
const prompts={INVOICE:'请填写发票抬头',PICKUP_CHANGE:'希望自提的日期与时间',PARTIAL:'请填写退款原因'};
function confirmAction(id:number,card:SupportCard) {
  const action=card.action;
  if (!action || lastAnswer.value?.id!==id || sending.value) return;
  const key=actionKey(id,card);
  const input=drafts.value[key]?.trim();
  if (!input) return uni.showToast({title:prompts[action],icon:'none'});
  const version=session.value.version;
  uni.showModal({
    title:card.title,
    content:[`订单尾号 ${card.orderNo?.slice(-4)}`,card.label,input,'提交后由商家处理。'].filter(Boolean).join('\n'),
    confirmText:'提交申请',cancelText:'再检查',
    success:async res=>{
      if (!res.confirm || lastAnswer.value?.id!==id || sending.value) return;
      await send({msgType:'text',content:'确认提交申请',confirmAction:action,actionInput:input,actionItemId:card.item,version,replyToId:id});
      if (lastAnswer.value?.id!==id) delete drafts.value[key];
    }
  });
}
const shortcuts = ['查订单','申请售后','推荐水果','配送与自提'];
const orderNo = ref('');
const more = ref(false);
const sending = ref(false);
let visible = false;
let polling = false;
let again = false;
let reading = false;
let fastUntil=0;
let followupTimer: ReturnType<typeof setTimeout> | undefined;
let pollTimer: ReturnType<typeof setInterval> | undefined;
let readTimer: ReturnType<typeof setTimeout> | undefined;
let retry: { key:string; id:string } | undefined;

onShow(() => {
  visible = true;
  statusBarHeight.value = uni.getSystemInfoSync().statusBarHeight || 0;
  void sync();
  clearTimeout(followupTimer);
  clearInterval(pollTimer);
  pollTimer = setInterval(() => sync(), 5000);
});
function pause() {
  visible = false;
  clearTimeout(followupTimer);
  clearInterval(pollTimer);
  clearTimeout(readTimer);
}
onHide(pause);
onUnmounted(pause);
function goBack() {
  if(getCurrentPages().length > 1) uni.navigateBack();
  else uni.switchTab({url:'/pages/profile/profile'});
}
function myCoupons() { uni.navigateTo({url:'/pagesC/coupons/index'}); }
function myOrders() { uni.switchTab({url:'/pages/order/order'}); }
function chooseOrder(card:SupportCard) {
  if (!card.orderNo) return;
  if (card.select) {
    orderNo.value = card.orderNo;
    void sendText(card.afterSale?'查询此订单售后':'查询此订单');
  } else uni.navigateTo({url:'/pagesB/order-detail/index?orderNo='+encodeURIComponent(card.orderNo)});
}
function replyTo(replyToId:number,content:string) {
  if (replyToId!==lastAnswer.value?.id || sending.value) return;
  void send({msgType:'text',content,replyToId,version:session.value.version});
}

function foreground() {
  return visible && (typeof document==='undefined' || !document.hidden);
}

const loadedPhotos = new Set<number>();
async function photoLoaded(id:number) {
  loadedPhotos.add(id);
  if (id===messages.value[messages.value.length-1]?.id) {
    scrollIntoView.value='';
    await nextTick();
    scrollIntoView.value='msg-'+id;
  }
  scheduleRead();
}
function scheduleRead() {
  clearTimeout(readTimer);
  readTimer=setTimeout(() => {
    if (!foreground() || reading) return;
    const unread = messages.value.filter(m=>m.senderType===1 && !m.isRead && (m.msgType!=='image' || loadedPhotos.has(m.id)));
    if (!unread.length) return;
    const query=uni.createSelectorQuery();
    query.select('.message-list').boundingClientRect();
    query.selectAll('.msg-row').boundingClientRect();
    query.exec(async ([box,rows]) => {
      if (!box || !rows || reading || !foreground()) return;
      const ids = rows.filter((r:any)=> r.top < box.bottom && r.bottom > box.top)
        .map((r:any)=> Number(r.id?.slice(4))).filter((id:number)=>unread.some(m=>m.id===id));
      if (!ids.length) return;
      reading=true;
      try {
        await chatApi.read(ids);
        unread.forEach(m=>{ if(ids.includes(m.id)) m.isRead=1; });
      } catch { /* retry on next foreground poll */ }
      finally { reading=false; }
    });
  },180);
}

async function sync(older=false) {
  if (!foreground()) return;
  if (polling) { again=true; return; }
  polling=true;
  loading.value=!messages.value.length;
  try {
    const first = messages.value[0]?.id;
    let last=messages.value[messages.value.length-1]?.id;
    const previous=last;
    if (!older) session.value = await chatApi.session();
    do {
      const data = await chatApi.messages({size:40, beforeId:older?first:undefined, afterId:older?undefined:last});
      if (!last || older) more.value=data.total>data.list.length;
      const existing=new Set(messages.value.map(m=>m.id));
      const fresh=data.list.filter(m=>!existing.has(m.id));
      fresh.forEach(m=>m.images?.forEach(loadPhoto));
      if (older) messages.value.unshift(...fresh);
      else messages.value.push(...fresh);
      if (older || !last || !fresh.length || data.total<=data.list.length) break;
      last=fresh[fresh.length-1].id;
    } while (foreground());
    await nextTick();
    const end=messages.value[messages.value.length-1]?.id;
    if (older && first) scrollIntoView.value='msg-'+first;
    else if (end && previous!==end) scrollIntoView.value='msg-'+end;
    if (previous!==end) {
      drafts.value={};
      fastUntil=Date.now()+6000;
    }
    if (Date.now()<fastUntil && !older && !manual.value && messages.value.at(-1)?.actorKind==='BUYER') {
      clearTimeout(followupTimer);
      followupTimer=setTimeout(()=>sync(),450);
    }
    scheduleRead();
    if (manual.value && !older) {
      const pending=messages.value.filter(m=>!m.senderType && !m.isRead).slice(-80);
      if (pending.length) {
        const seen=await chatApi.receipts(pending.map(m=>m.id));
        pending.forEach(m=>{if(seen.includes(m.id)) m.isRead=1;});
      }
    }
  } catch (e) { console.warn('客服同步失败',e); }
  finally {
    loading.value=false;
    polling=false;
    if (again) { again=false; void sync(); }
  }
}

async function send(data:ChatSendDto) {
  if (sending.value) return;
  sending.value=true;
  const key=JSON.stringify(data);
  if (!retry || retry.key!==key) retry={key,id:Date.now()+'-'+Math.random().toString(36).slice(2)};
  try {
    await chatApi.send({...data,clientMessageId:retry.id});
    retry=undefined;
    if (!data.replyToId && inputText.value.trim()===data.content) inputText.value='';
    if (data.productId) shareProduct.value=null;
    if (data.orderNo || shortcuts.includes(data.content||'')) orderNo.value='';
    await sync();
  } catch { await sync(); }
  finally { sending.value=false; }
}
function sendText(text:string) {
  const product=shareProduct.value;
  const quick=shortcuts.includes(text) || text==='暂时不用人工客服';
  const question=text || (product ? '这个规格还有货吗？' : '');
  return send({msgType:'text',content:question,
    productId:quick?undefined:product?.productId,skuId:quick?undefined:product?.skuId,
    orderNo:!quick || text==='申请售后' || text==='查订单' ? orderNo.value||undefined : undefined});
}
function handleSend() {
  if (canSend.value) void sendText(inputText.value.trim());
}

function handleChooseImage() {
  uni.chooseImage({
    count: 1,
    sizeType: ['compressed'],
    success: async (res) => {
      const path = res.tempFilePaths[0];
      if (!path) return;
      // 上传图片
      uni.showLoading({ title: '发送中...' });
      try {
        const url = await uploadImage(path,true);
        await send({msgType:'image',images:[url],orderNo:orderNo.value||undefined});
      } catch (e) {
        uni.showToast({ title: '图片发送失败', icon: 'none' });
      } finally {
        uni.hideLoading();
      }
    },
  });
}

function goToProduct(productId: number, skuId?:number) {
  uni.navigateTo({ url: `/pagesA/goods-detail/index?id=${productId}&skuId=${skuId||0}` });
}

const previews=ref<Record<string,string>>({});
function attachment(ref:string) {
  return ref.startsWith('chat:') ? previews.value[ref] : resolveImageUrl(ref);
}
async function loadPhoto(ref:string) {
  if (!ref.startsWith('chat:') || ref in previews.value) return;
  previews.value[ref]='';
  try { previews.value[ref]=await chatApi.attachment(ref.slice(5)); }
  catch { delete previews.value[ref]; }
}
function previewImage(current: string, urls: string[]) {
  uni.previewImage({
    current: attachment(current),
    urls: urls.map(attachment).filter(Boolean),
  });
}

function formatTime(value?: string) {
  if (!value) return '';
  const d = new Date(value.replace(' ', 'T'));
  if (isNaN(d.getTime())) return '';
  const now = new Date();
  const isToday = d.toDateString() === now.toDateString();
  const h = String(d.getHours()).padStart(2, '0');
  const m = String(d.getMinutes()).padStart(2, '0');
  if (isToday) return `${h}:${m}`;
  const month = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${month}-${day} ${h}:${m}`;
}

/** 接收商品分享参数（从商品详情页跳转时传入） */
onLoad(async (options) => {
  orderNo.value=String(options?.orderNo||'');
  const id=Number(options?.productId);
  if (!Number.isSafeInteger(id) || id<=0) return;
  try {
    const item=await catalogApi.productDetail(id);
    const sku=item.skuList.find(s=>s.id===Number(options?.skuId)) || item.skuList.find(s=>s.isDefault) || item.skuList[0];
    if (sku) shareProduct.value={productId:id,skuId:sku.id,name:item.name,mainImage:item.mainImage,price:sku.price,specName:sku.specName};
  } catch { uni.showToast({title:'商品信息已变更，请重新选择',icon:'none'}); }
});
function openTickets(){uni.navigateTo({url:'/pagesC/buyer/index?tab=tickets'})}
</script>

<style lang="scss" scoped>
.chat-container {
  height: 100vh;
  display: flex;
  flex-direction: column;
  background-color: $color-bg-page;
}

.header-nav {
  background-color: #ffffff;
  padding: $space-3 $space-4;
  min-height:104rpx;
  display: flex;
  justify-content: space-between;
  align-items: center;
  z-index: 100;
  border-bottom: 2rpx solid rgba($color-divider, 0.5);

  .left {
    display: flex;
    align-items: center;
    gap: $space-2;
  }

  .title {
    font-size: $font-lg;
    font-weight: $weight-semibold;
    color: $color-primary;
  }
}

.identity { font-size:24rpx; color:#53735e; }
@media screen and (max-width:360px) {
  .chat-container .shortcuts text { padding-left:6rpx; padding-right:6rpx; }
}
.feedback { display:flex; gap:14rpx; margin-top:10rpx; }
.feedback button {
  margin:0;
  padding:0 26rpx;
  color:#396046;
  background:#fff;
  font-size:25rpx;
  line-height:70rpx;
  border:1px solid #d6e5d8;
  border-radius:40rpx;
}
.feedback button::after { border:none; }
.staff-offer { display:flex; align-items:center; gap:12rpx; margin:12rpx 0 4rpx; }
.staff-offer button { margin:0; padding:0 22rpx; font-size:26rpx; border-radius:40rpx; line-height:76rpx; white-space:nowrap; }
.staff-offer button::after { border:none; }
.apply-staff { color:white; background:#287638; font-weight:600; }
.keep-chat { color:#365d40; background:#e9f2eb; }
.shortcuts { display:flex; gap:8rpx; justify-content:space-between; padding:12rpx 16rpx; background:white; }
.shortcuts text, .earlier { color:$color-primary; font-weight:600; }
.shortcuts text { font-size:24rpx; white-space:nowrap; padding:17rpx 12rpx; border-radius:40rpx; background:#edf6ed; }
.shortcuts .ask-staff { color:#38533f; background:#fff; box-shadow:inset 0 0 0 1px #d6e5d8; }
.queue-note,.earlier { text-align:center; padding:18rpx; font-size:24rpx; background:#edf6ed; color:#275b38; }
.actor { font-size:22rpx; color:#477054; }
.choice { background:white; border:1px solid #dbebdd; border-radius:20rpx; padding:20rpx; color:#637069; font-size:23rpx; margin-top:8rpx; }
.choice text { display:block; line-height:1.7; }
.agent-examples { display:flex; flex-wrap:wrap; gap:16rpx; margin:20rpx 0; }
.agent-examples button { margin:0; color:#155037; background:white; border-radius:36rpx; font-size:26rpx; }
.refund-line { display:block; color:#174737; line-height:1.5; margin:10rpx 0; overflow-wrap:anywhere; }
.agent-action input { margin:12rpx 0; padding:14rpx; background:white; border-radius:12rpx; border:1px solid #dae7de; color:#173323; }
.agent-action button { color:white; background:#086245; border-radius:36rpx; font-size:26rpx; }
.source-note { font-size:22rpx; color:#52695c; margin-top:12rpx; }
.choice-title { font-weight:600; color:#183723; font-size:26rpx; }
.choice-action { color:$color-primary; font-weight:600; }
.sku { display:flex; align-items:center; gap:14rpx; }
.thumb { width:90rpx; height:90rpx; border-radius:14rpx; flex-shrink:0; }
.message-list {
  min-height:0;
  box-sizing:border-box;
  flex: 1;
  overflow: hidden;
  padding: $space-3 $space-4;
}

.welcome-tip {
  display: flex;
  gap: $space-3;
  padding: $space-4;
  background-color: #ffffff;
  border-radius: $radius-md;
  margin-bottom: $space-4;

  .welcome-avatar {
    width: 80rpx;
    height: 80rpx;
    border-radius: 50%;
    flex-shrink: 0;
  }

  .welcome-info {
    display: flex;
    flex-direction: column;
    gap: $space-1;

    .welcome-name {
      font-size: $font-base;
      font-weight: $weight-semibold;
      color: $color-text-primary;
    }

    .welcome-desc {
      font-size: $font-sm;
      color: $color-text-secondary;
      line-height: 1.5;
    }
  }
}

.msg-row {
  display: flex;
  gap: $space-2;
  margin-bottom: $space-4;

  &.is-merchant {
    flex-direction: row;

    .bubble {
      background-color: #ffffff;
      border-radius: 0 $radius-md $radius-md $radius-md;
    }

    .msg-time {
      text-align: left;
    }
  }

  &:not(.is-merchant) {
    flex-direction: row-reverse;

    .bubble {
      background-color: $color-primary-bg;
      border-radius: $radius-md 0 $radius-md $radius-md;
    }

    .bubble-wrapper {
      align-items: flex-end;
    }

    .msg-time {
      text-align: right;
    }
  }

  .avatar {
    width: 72rpx;
    height: 72rpx;
    border-radius: 50%;
    flex-shrink: 0;
  }

  .bubble-wrapper {
    max-width: 70%;
    display: flex;
    flex-direction: column;
    gap: 4rpx;
  }
}

.bubble {
  padding: $space-3 $space-4;
  box-shadow: $shadow-card;

  .bubble-text {
    font-size: $font-base;
    color: $color-text-primary;
    line-height: 1.6;
    white-space:pre-line;
    word-break: normal;
    overflow-wrap: anywhere;
  }
}

.product-bubble {
  width: 480rpx;
  padding: 0;
  overflow: hidden;

  .product-img {
    width: 100%;
    height: 320rpx;
  }

  .product-info {
    padding: $space-3;

    .product-name {
      font-size: $font-sm;
      color: $color-text-primary;
      @include text-ellipsis-2;
      display: block;
      margin-bottom: $space-1;
    }

    .product-bottom {
      display: flex;
      align-items: center;
      gap: $space-2;

      .product-price {
        font-size: $font-md;
        color: $color-price;
        font-weight: $weight-semibold;
      }

      .product-spec {
        font-size: $font-xs;
        color: $color-text-secondary;
      }
    }
  }
}

.image-bubble {
  padding: $space-2;
  background-color: transparent !important;
  box-shadow: none;

  .chat-image {
    width: 360rpx;
    border-radius: $radius-md;
  }
}

.msg-time {
  font-size: $font-xs;
  color: $color-text-placeholder;
}

.meta-row {
  display: flex;
  align-items: center;
  gap: $space-2;
  padding: 0 $space-2;
}

.read-status {
  font-size: $font-xs;
  color: $color-text-placeholder;
}

.loading-tip {
  text-align: center;
  padding: $space-3;
  font-size: $font-sm;
  color: $color-text-placeholder;
}

.share-preview {
  display: flex;
  align-items: center;
  gap: $space-2;
  padding: $space-2 $space-4;
  background-color: #ffffff;
  border-top: 2rpx solid $color-divider;

  .share-img {
    width: 80rpx;
    height: 80rpx;
    border-radius: $radius-sm;
    flex-shrink: 0;
  }

  .share-info {
    flex: 1;
    min-width: 0;
    display: flex;
    flex-direction: column;
    gap: 4rpx;

    .share-name {
      font-size: $font-sm;
      color: $color-text-primary;
      @include text-ellipsis;
    }

    .share-price {
      font-size: $font-xs;
      color: $color-price;
      font-weight: $weight-semibold;
    }
  }

  .share-cancel {
    width: 48rpx;
    height: 48rpx;
    @include flex-center;
    flex-shrink: 0;
  }
}

.input-bar {
  display: flex;
  align-items: center;
  gap: $space-2;
  padding: $space-2 $space-4;
  background-color: #ffffff;
  border-top: 2rpx solid $color-divider;
  @include safe-area-bottom;

  .input-wrapper {
    flex: 1;
    display: flex;
    align-items: center;
    background-color: $color-bg-page;
    border-radius: $radius-pill;
    padding: 0 $space-2 0 $space-4;
    height: 64rpx;

    .msg-input {
      flex: 1;
      font-size: $font-base;
      height: 64rpx;
      line-height: 64rpx;
    }

    .tool-btns {
      display: flex;
      gap: $space-2;

      .tool-btn {
        width: 56rpx;
        height: 56rpx;
        @include flex-center;
      }
    }
  }

  .send-btn {
    width: 120rpx;
    height: 64rpx;
    line-height: 64rpx;
    border-radius: $radius-pill;
    background-color: $color-divider;
    color: $color-text-placeholder;
    font-size: $font-base;
    font-weight: $weight-semibold;
    display: flex;
    align-items: center;
    justify-content: center;
    border: none;
    &::after { border: none; }

    &.active {
      background-color: $color-primary;
      color: #ffffff;
    }
  }
}
</style>
